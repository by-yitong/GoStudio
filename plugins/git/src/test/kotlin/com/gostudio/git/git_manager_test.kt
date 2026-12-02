package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.Secrets
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import java.io.File
import java.nio.file.Files

private class fake_git_executor(
    private val handler: (command: String) -> Pair<Boolean, String>
) : git_executor {
    val commands = mutableListOf<String>()

    override suspend fun execute(
        command: String,
        working_dir: String?,
        env: Map<String, String>,
        timeout_ms: Long
    ): git_execution {
        commands.add(command)
        val (ok, output) = handler(command)
        return git_execution(ok, output)
    }
}

private class fake_git_auth(val client: OkHttpClient = OkHttpClient()) {
    val files = git_credential_files(
        auth_root = Files.createTempDirectory("git-auth").toFile(),
        guest_path_of = { null },
        run_in_container = { true }
    )
    val manager = git_auth_manager(git_secret_store(FakeSecrets()), files, client)
    private class FakeSecrets : Secrets {
        private val values = linkedMapOf<String, String>()
        override fun get(key: String): String? = values[key]
        override fun set(key: String, value: String) { values[key] = value }
        override fun remove(key: String) { values.remove(key) }
        override fun keys(): Set<String> = values.keys.toSet()
    }
}

private fun fake_github_client(
    code: Int,
    body: String,
    threads: MutableList<String>? = null
): OkHttpClient = OkHttpClient.Builder()
    .addInterceptor { chain ->
        threads?.add(Thread.currentThread().name)
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .body(body.toResponseBody(null))
            .build()
    }
    .build()

class git_manager_test {

    private fun new_manager(
        handler: (command: String) -> Pair<Boolean, String>
    ): Pair<git_manager, fake_git_executor> {
        val executor = fake_git_executor(handler)
        val manager = git_manager(executor, fake_git_auth().manager)
        return manager to executor
    }

    @Test
    fun `run git composes quotepath flags and normalizes output`() = runBlocking {
        val (manager, executor) = new_manager { true to "  \rline1 \n\nline2\n " }
        val (ok, output) = manager.run_git("/proj", "rev-parse --is-inside-work-tree")
        assertThat(ok).isTrue()
        assertThat(executor.commands.single())
            .isEqualTo("git -c core.quotepath=false -c color.ui=never rev-parse --is-inside-work-tree")
        assertThat(output).isEqualTo("line1 \nline2")
    }

    @Test
    fun `run git reports timeout and failure as not ok`() = runBlocking {
        val (manager, _) = new_manager { false to "" }
        assertThat(manager.run_git("/proj", "status").first).isFalse()
    }

    @Test
    fun `status parses branch ahead behind and entries`() = runBlocking {
        val porcelain = listOf(
            "## main...origin/main [ahead 1, behind 2]",
            " M changed.go",
            "M  staged.go",
            "A  added.go",
            "D  gone.txt",
            "?? fresh.txt"
        ).joinToString("\n")
        val (manager, _) = new_manager { command ->
            if (command.endsWith("status --porcelain=v1 -b")) true to porcelain else true to ""
        }
        val status = manager.status("/proj")
        assertThat(status.branch).isEqualTo("main")
        assertThat(status.ahead_count).isEqualTo(1)
        assertThat(status.behind_count).isEqualTo(2)
        assertThat(status.entries).hasSize(5)
        assertThat(status.entries[0].path).isEqualTo("changed.go")
        assertThat(status.entries[0].is_modified).isTrue()
        assertThat(status.entries[0].is_staged).isFalse()
        assertThat(status.entries[1].is_staged).isTrue()
        assertThat(status.entries[3].staged_status).isEqualTo('D')
        assertThat(status.entries[4].is_untracked).isTrue()
    }

    @Test
    fun `status returns empty result when command fails`() = runBlocking {
        val (manager, _) = new_manager { false to "fatal: not a git repository" }
        val status = manager.status("/proj")
        assertThat(status.branch).isEmpty()
        assertThat(status.entries).isEmpty()
    }

    @Test
    fun `is repository requires rev parse true`() = runBlocking {
        val (yes, _) = new_manager { true to "true" }
        assertThat(yes.is_repository("/proj")).isTrue()
        val (no, _) = new_manager { true to "false" }
        assertThat(no.is_repository("/proj")).isFalse()
        val (failed, _) = new_manager { false to "fatal" }
        assertThat(failed.is_repository("/proj")).isFalse()
    }

    @Test
    fun `unstage picks reset or rm cached based on head existence`() = runBlocking {
        val (with_head, head_executor) = new_manager { command ->
            if (command.endsWith("rev-parse --verify --quiet HEAD")) true to "" else true to ""
        }
        assertThat(with_head.unstage("/proj", listOf("a.go", "sub dir/b.go"))).isTrue()
        assertThat(head_executor.commands.any { it.endsWith("reset HEAD -- a.go 'sub dir/b.go'") }).isTrue()

        val (no_head, no_head_executor) = new_manager { command ->
            if (command.endsWith("rev-parse --verify --quiet HEAD")) false to "" else true to ""
        }
        assertThat(no_head.unstage("/proj", listOf("a.go"))).isTrue()
        assertThat(no_head_executor.commands.any { it.endsWith("rm --cached -- a.go") }).isTrue()
    }

    @Test
    fun `commit staged refuses blank message and empty staged set`() = runBlocking {
        val (manager, executor) = new_manager { command ->
            if (command.endsWith("diff --cached --name-only")) true to "" else true to ""
        }
        assertThat(manager.commit_staged("/proj", "")).isFalse()
        assertThat(manager.commit_staged("/proj", "   ")).isFalse()
        assertThat(manager.commit_staged("/proj", "msg")).isFalse()
        assertThat(executor.commands.none { it.contains("commit -m") }).isTrue()
    }

    @Test
    fun `commit staged commits when staged files exist`() = runBlocking {
        val (manager, executor) = new_manager { command ->
            if (command.endsWith("diff --cached --name-only")) true to "a.go" else true to ""
        }
        assertThat(manager.commit_staged("/proj", "msg")).isTrue()
        assertThat(executor.commands.any { it.contains("commit -m msg") }).isTrue()
    }

    @Test
    fun `commit all stages everything before committing`() = runBlocking {
        val (manager, executor) = new_manager { true to "" }
        assertThat(manager.commit_all("/proj", "msg")).isTrue()
        assertThat(executor.commands.any { it.endsWith("add -A") }).isTrue()
        assertThat(executor.commands.any { it.contains("commit -m msg") }).isTrue()
    }

    @Test
    fun `ensure local identity fills missing user config`() = runBlocking {
        val (manager, executor) = new_manager { command ->
            when {
                command.contains("config --default '' --get user.name") -> true to ""
                command.contains("config --default '' --get user.email") -> true to ""
                else -> true to ""
            }
        }
        assertThat(manager.ensure_local_identity("/proj")).isTrue()
        assertThat(executor.commands.any { it.endsWith("config user.name GoStudio") }).isTrue()
        assertThat(executor.commands.any { it.endsWith("config user.email gostudio@local") }).isTrue()
    }

    @Test
    fun `diff truncates oversized output`() = runBlocking {
        val big = "x".repeat(200_001)
        val (manager, _) = new_manager { true to big }
        val diff = manager.diff("/proj", "a.go")
        assertThat(diff.length).isAtMost(200_001 + 30)
        assertThat(diff).endsWith("... (diff 过长已截断)")
    }

    @Test
    fun `test authentication runs ls remote with url for anonymous method`() = runBlocking {
        val (manager, executor) = new_manager { command ->
            if (command.startsWith("git ls-remote")) true to "ref输出" else true to ""
        }
        val (ok, message) = manager.test_authentication(git_auth_config(), "https://github.com/o/r.git")
        assertThat(ok).isTrue()
        assertThat(message).isEqualTo("ref输出")
        assertThat(executor.commands.single()).contains("git ls-remote --heads -- https://github.com/o/r.git")
    }

    @Test
    fun `test authentication without url asks for repository`() = runBlocking {
        val (manager, executor) = new_manager { true to "" }
        val (ok, message) = manager.test_authentication(git_auth_config(), "")
        assertThat(ok).isFalse()
        assertThat(message).isEqualTo("请先填写测试仓库地址")
        assertThat(executor.commands).isEmpty()
    }

    @Test
    fun `is git available requires successful git version`() = runBlocking {
        val (yes, _) = new_manager { command ->
            if (command == "git --version") true to "git version 2.43" else true to ""
        }
        assertThat(yes.is_git_available()).isTrue()
        val (no, _) = new_manager { command ->
            if (command == "git --version") false to "not found" else true to ""
        }
        assertThat(no.is_git_available()).isFalse()
    }

    @Test
    fun `test authentication token branch queries github api off thread`() = runBlocking {
        val threads = mutableListOf<String>()
        val executor = fake_git_executor { true to "" }
        val manager = git_manager(
            executor,
            fake_git_auth(fake_github_client(200, """{"login":"octo"}""", threads)).manager
        )
        val (ok, message) = manager.test_authentication(
            git_auth_config(method = git_auth_method.HTTPS_TOKEN, username = "u", token = "t")
        )
        assertThat(ok).isTrue()
        assertThat(message).isEqualTo("GitHub 登录成功：octo")
        assertThat(executor.commands).isEmpty()
        assertThat(threads.single()).isNotEqualTo(Thread.currentThread().name)
    }

    @Test
    fun `test authentication token branch maps github failure`() = runBlocking {
        val executor = fake_git_executor { true to "" }
        val manager = git_manager(
            executor,
            fake_git_auth(fake_github_client(401, "bad credentials")).manager
        )
        val (ok, message) = manager.test_authentication(
            git_auth_config(method = git_auth_method.GITHUB_OAUTH, username = "u", token = "t")
        )
        assertThat(ok).isFalse()
        assertThat(message).contains("GitHub 返回 401")
        assertThat(executor.commands).isEmpty()
    }

    @Test
    fun `branch and tag entries reject leading dash`() = runBlocking {
        val (manager, executor) = new_manager { true to "" }
        val refs = git_ref_manager(manager)
        assertThat(manager.create_branch("/p", "-x")).isFalse()
        assertThat(manager.checkout("/p", "-x")).isFalse()
        assertThat(refs.delete_branch("/p", "-x")).isFalse()
        assertThat(refs.rename_branch("/p", "-a", "b")).isFalse()
        assertThat(refs.rename_branch("/p", "a", "-b")).isFalse()
        assertThat(refs.create_tag("/p", "-x")).isFalse()
        assertThat(refs.delete_tag("/p", "-x")).isFalse()
        assertThat(executor.commands).isEmpty()
    }

    @Test
    fun `branch and tag commands use double dash separator`() = runBlocking {
        val (manager, executor) = new_manager { true to "" }
        val refs = git_ref_manager(manager)
        assertThat(refs.delete_branch("/p", "x")).isTrue()
        assertThat(refs.create_tag("/p", "x")).isTrue()
        assertThat(refs.delete_tag("/p", "x")).isTrue()
        assertThat(refs.rename_branch("/p", "a", "b")).isTrue()
        val commands = executor.commands
        assertThat(commands).contains("git -c core.quotepath=false -c color.ui=never branch -d -- x")
        assertThat(commands).contains("git -c core.quotepath=false -c color.ui=never tag -- x")
        assertThat(commands).contains("git -c core.quotepath=false -c color.ui=never tag -d -- x")
        assertThat(commands).contains("git -c core.quotepath=false -c color.ui=never branch -m -- a b")
    }

    @Test
    fun `shell quote wraps unsafe values only`() {
        assertThat(shell_quote("simple-name")).isEqualTo("simple-name")
        assertThat(shell_quote("has space")).isEqualTo("'has space'")
        assertThat(shell_quote("it's")).isEqualTo("'it'\\''s'")
        assertThat(shell_quote("a\$b")).isEqualTo("'a\$b'")
        assertThat(shell_quote("x`y")).isEqualTo("'x`y'")
        assertThat(shell_quote("a;b")).isEqualTo("'a;b'")
        assertThat(shell_quote("line\nbreak")).isEqualTo("'line\nbreak'")
        assertThat(shell_quote("-x")).isEqualTo("-x")
        assertThat(quote_paths(listOf("a.go", " ", "b c.go"))).isEqualTo("a.go 'b c.go'")
    }

    @Test
    fun `relative display path strips project root`() {
        val manager = git_manager(fake_git_executor { true to "" }, fake_git_auth().manager)
        assertThat(manager.relative_display_path("/home/p", "/home/p/src/main.go")).isEqualTo("src/main.go")
    }

    @Test
    fun `unmerged entries are recognised as conflicts`() {
        val status = parse_status_output("## master\nUU both.go\nAA added.go\nDD gone.go\n M plain.go\nM  staged.go\n?? new.go")

        assertThat(status.entries.filter { it.is_conflicted }.map { it.path }).containsExactly("both.go", "added.go", "gone.go").inOrder()
        assertThat(status.entries.filter { !it.is_conflicted }.map { it.path }).containsExactly("plain.go", "staged.go", "new.go").inOrder()
        assertThat(status.merging).isFalse()
    }

    @Test
    fun `status says whether a merge is in progress`() = runBlocking {
        val porcelain = "## master\nUU both.go"
        val (manager, executor) = new_manager { command ->
            if (command.endsWith("MERGE_HEAD")) true to "abc1234" else true to porcelain
        }

        val status = manager.status("/proj")

        assertThat(status.merging).isTrue()
        assertThat(status.entries.single().is_conflicted).isTrue()
        assertThat(executor.commands.last()).isEqualTo("git -c core.quotepath=false -c color.ui=never rev-parse -q --verify MERGE_HEAD")
    }

    @Test
    fun `conflicts are resolved with ours or theirs and the merge can be finished or dropped`() = runBlocking {
        val (manager, executor) = new_manager { true to "" }

        val ours = manager.resolve_conflict("/proj", take_remote = false, paths = listOf("a b.go"))
        val theirs = manager.resolve_conflict("/proj", take_remote = true, paths = listOf("c.go"))
        val nothing = manager.resolve_conflict("/proj", take_remote = true, paths = emptyList())
        val aborted = manager.abort_merge("/proj")
        val completed = manager.complete_merge("/proj", "")
        val described = manager.complete_merge("/proj", "合并 remote 的改动")

        assertThat(listOf(ours, theirs, aborted, completed, described)).containsExactly(true, true, true, true, true)
        assertThat(nothing).isFalse()
        assertThat(executor.commands).containsExactly(
            "git -c core.quotepath=false -c color.ui=never checkout --ours -- 'a b.go'",
            "git -c core.quotepath=false -c color.ui=never checkout --theirs -- c.go",
            "git -c core.quotepath=false -c color.ui=never merge --abort",
            "git -c core.quotepath=false -c color.ui=never commit --no-edit",
            "git -c core.quotepath=false -c color.ui=never commit -m '合并 remote 的改动' --no-status"
        ).inOrder()
    }

    @Test
    fun `the reason of the last failed command is read once`() = runBlocking<Unit> {
        val executor = fake_git_executor { command ->
            if (command.contains("push")) false to "! [rejected] master -> master (fetch first)" else true to ""
        }
        val manager = git_manager(executor, fake_git_auth().manager)

        assertThat(manager.push_to("/p", "origin", "master", set_upstream = false)).isFalse()
        assertThat(manager.status("/p").branch).isEmpty()
        assertThat(manager.failure_detail()).isEqualTo("! [rejected] master -> master (fetch first)")
        assertThat(manager.failure_detail()).isEmpty()
        assertThat(manager.take_output()).isEmpty()

        assertThat(manager.remotes("/p")).isEmpty()
        assertThat(manager.failure_detail()).isEmpty()
        assertThat(manager.take_output()).isEqualTo("")
    }

    @Test
    fun `a command whose answer is no is not a failure`() = runBlocking<Unit> {
        val outcomes = mutableListOf<Boolean>()
        val executor = fake_git_executor { command -> !command.contains("rev-parse") to "" }
        val manager = git_manager(executor, fake_git_auth().manager, log = { ok, _ -> outcomes.add(ok) })

        assertThat(manager.merge_in_progress("/p")).isFalse()
        assertThat(manager.failure_detail()).isEmpty()
        assertThat(outcomes).doesNotContain(false)
    }
}
