package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.Secrets
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Test

private class recording_git_executor(private val handler: (String) -> Pair<Boolean, String>) : git_executor {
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

private class memory_secrets : Secrets {
    private val values = linkedMapOf<String, String>()
    override fun get(key: String): String? = values[key]
    override fun set(key: String, value: String) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
    override fun keys(): Set<String> = values.keys.toSet()
}

private class git_fixture(handler: (String) -> Pair<Boolean, String>) {
    val executor = recording_git_executor(handler)
    private val files = git_credential_files(
        auth_root = java.nio.file.Files.createTempDirectory("git-auth").toFile(),
        guest_path_of = { null },
        run_in_container = { true }
    )
    val manager = git_manager(executor, git_auth_manager(git_secret_store(memory_secrets()), files, OkHttpClient()))
}

private fun entry(path: String, staged: Char = ' ', worktree: Char = ' ') = git_change_entry(path, staged, worktree)

private val git_prefix = "git -c core.quotepath=false -c color.ui=never "

class git_staging_queue_test {

    @Test
    fun `toggling marks what git still has to do and follows the wanted state right away`() {
        val queue = git_staging_queue()
        val entries = listOf(
            entry("a.go", worktree = 'M'),
            entry("b.go", staged = 'M'),
            entry("new.txt", worktree = '?')
        )

        assertThat(queue.plan(entries).is_empty).isTrue()
        queue.set("a.go", true)
        queue.set("b.go", false)
        queue.set("new.txt", true)

        assertThat(queue.plan(entries)).isEqualTo(
            git_staging_plan(to_stage = listOf("a.go", "new.txt"), to_unstage = listOf("b.go"))
        )
        assertThat(queue.is_staged(entries[0])).isTrue()
        assertThat(queue.is_staged(entries[1])).isFalse()
        assertThat(queue.is_staged(entries[2])).isTrue()
        assertThat(queue.pending_count).isEqualTo(3)

        queue.reconcile(entries)
        assertThat(queue.pending_count).isEqualTo(3)
    }

    @Test
    fun `a change made while git was running is applied in the next round`() {
        val queue = git_staging_queue()
        val before = listOf(entry("a.go", worktree = 'M'), entry("c.go", staged = 'M'))
        queue.set("a.go", true)
        assertThat(queue.plan(before).to_stage).containsExactly("a.go")

        val after_first_round = listOf(
            entry("a.go", staged = 'M'),
            entry("b.go", worktree = 'M'),
            entry("c.go", staged = 'M')
        )
        queue.set("b.go", true)
        queue.set("c.go", false)
        queue.reconcile(after_first_round)

        assertThat(queue.pending_count).isEqualTo(2)
        assertThat(queue.plan(after_first_round)).isEqualTo(
            git_staging_plan(to_stage = listOf("b.go"), to_unstage = listOf("c.go"))
        )

        queue.reconcile(listOf(entry("a.go", staged = 'M'), entry("b.go", staged = 'M'), entry("c.go")))
        assertThat(queue.pending_count).isEqualTo(0)
    }

    @Test
    fun `flipping a file back before git catches up leaves nothing to do and vanished files are forgotten`() {
        val queue = git_staging_queue()
        val entries = listOf(entry("a.go", worktree = 'M'), entry("gone.txt", worktree = 'M'))

        queue.set("a.go", true)
        queue.set("a.go", false)
        assertThat(queue.plan(entries).is_empty).isTrue()

        queue.set_all(entries, staged = true)
        assertThat(queue.plan(entries).to_stage).containsExactly("a.go", "gone.txt").inOrder()
        queue.reconcile(listOf(entry("a.go", staged = 'M')))
        assertThat(queue.pending_count).isEqualTo(0)

        queue.set("x", true)
        queue.clear()
        assertThat(queue.pending_count).isEqualTo(0)
    }

    @Test
    fun `remote list is read from git remote dash v and a default remote is picked`() {
        val remotes = parse_remotes(
            "origin\thttps://github.com/user/repo.git (fetch)\n" +
                "origin\thttps://github.com/user/repo.git (push)\n" +
                "upstream\tgit@github.com:other/repo.git (fetch)\n" +
                "upstream\tgit@github.com:other/repo-push.git (push)\n" +
                "\n" +
                "broken line without tab\n"
        )

        assertThat(remotes).hasSize(2)
        assertThat(remotes[0].name).isEqualTo("origin")
        assertThat(remotes[0].fetch_url).isEqualTo("https://github.com/user/repo.git")
        assertThat(remotes[1].fetch_url).isEqualTo("git@github.com:other/repo.git")
        assertThat(remotes[1].push_url).isEqualTo("git@github.com:other/repo-push.git")
        assertThat(parse_remotes("")).isEmpty()

        assertThat(default_remote_name(remotes)).isEqualTo("origin")
        assertThat(default_remote_name(remotes.drop(1))).isEqualTo("upstream")
        assertThat(default_remote_name(remotes.reversed())).isEqualTo("origin")
        assertThat(default_remote_name(emptyList())).isEmpty()
    }

    @Test
    fun `gitignore rules are anchored at the repository root and appended once`() {
        assertThat(gitignore_rule_for("local.properties")).isEqualTo("/local.properties")
        assertThat(gitignore_rule_for("build/")).isEqualTo("/build/")
        assertThat(gitignore_rule_for("nested dir/config.json")).isEqualTo("/nested dir/config.json")

        assertThat(merged_gitignore("", "/a.txt")).isEqualTo("/a.txt\n")
        assertThat(merged_gitignore("bin/\n\n\n", "/a.txt")).isEqualTo("bin/\n/a.txt\n")
        assertThat(merged_gitignore("/a.txt\nbin/", "/a.txt")).isEqualTo("/a.txt\nbin/")
        assertThat(merged_gitignore("# secrets\n.env\n", "/build/")).isEqualTo("# secrets\n.env\n/build/\n")
    }

    @Test
    fun `remote names are checked before they reach git`() {
        val existing = listOf("origin", "upstream")

        assertThat(git_remote_name_problem("origin", existing, editing = null)).isNotNull()
        assertThat(git_remote_name_problem("origin", existing, editing = "origin")).isNull()
        assertThat(git_remote_name_problem("  ", existing, editing = null)).isNotNull()
        assertThat(git_remote_name_problem("-x", existing, editing = null)).isNotNull()
        assertThat(git_remote_name_problem("a b", existing, editing = null)).isNotNull()
        assertThat(git_remote_name_problem("my_remote-2.git", existing, editing = null)).isNull()
    }

    @Test
    fun `remote and sync commands are quoted and refuse suspicious arguments`() = runBlocking {
        val fixture = git_fixture { true to "" }

        assertThat(fixture.manager.add_remote("/p", "origin", "https://example.com/a b.git")).isTrue()
        assertThat(fixture.manager.set_remote_url("/p", "origin", "git@example.com:a.git")).isTrue()
        assertThat(fixture.manager.remove_remote("/p", "upstream")).isTrue()
        assertThat(fixture.manager.push_to("/p", "origin", "feature x", set_upstream = true)).isTrue()
        assertThat(fixture.manager.push_to("/p", "origin", "main", set_upstream = false)).isTrue()
        assertThat(fixture.manager.stop_tracking("/p", "secrets.yaml")).isTrue()
        assertThat(fixture.manager.diff_against_head("/p", "a.go")).isEmpty()

        assertThat(fixture.manager.add_remote("/p", "", "https://x")).isFalse()
        assertThat(fixture.manager.add_remote("/p", "a", "")).isFalse()
        assertThat(fixture.manager.add_remote("/p", "--upload-pack=x", "https://x")).isFalse()
        assertThat(fixture.manager.set_remote_url("/p", "-f", "https://x")).isFalse()
        assertThat(fixture.manager.remove_remote("/p", "")).isFalse()
        assertThat(fixture.manager.push_to("/p", "", "main", set_upstream = true)).isFalse()
        assertThat(fixture.manager.push_to("/p", "origin", "--all", set_upstream = true)).isFalse()
        assertThat(fixture.manager.stop_tracking("/p", " -r")).isFalse()

        assertThat(fixture.executor.commands).containsExactly(
            "${git_prefix}remote add origin 'https://example.com/a b.git'",
            "${git_prefix}remote set-url origin git@example.com:a.git",
            "${git_prefix}remote remove upstream",
            "${git_prefix}push -u origin 'feature x'",
            "${git_prefix}push origin main",
            "${git_prefix}rm -r --cached -- secrets.yaml",
            "${git_prefix}diff --unified=3 HEAD -- a.go"
        ).inOrder()
    }

    @Test
    fun `remotes are listed from git remote dash v and an empty list when git fails`() = runBlocking {
        val listed = git_fixture { command ->
            if (command.endsWith("remote -v")) true to "origin\thttps://x/y.git (fetch)\norigin\thttps://x/y.git (push)" else true to ""
        }
        val remotes = listed.manager.remotes("/p")

        assertThat(remotes.single().name).isEqualTo("origin")
        assertThat(remotes.single().fetch_url).isEqualTo("https://x/y.git")
        assertThat(remotes.single().push_url).isEqualTo("https://x/y.git")
        assertThat(listed.executor.commands.single()).isEqualTo("${git_prefix}remote -v")

        val broken = git_fixture { false to "fatal: not a git repository" }
        assertThat(broken.manager.remotes("/p")).isEmpty()
    }

    @Test
    fun `status reports the upstream branch and stays quiet without one`() {
        val tracked = parse_status_output("## main...origin/main [ahead 2]\n M a.go")
        assertThat(tracked.upstream).isEqualTo("origin/main")
        assertThat(tracked.ahead_count).isEqualTo(2)

        val alone = parse_status_output("## main\n M a.go")
        assertThat(alone.upstream).isEmpty()
        assertThat(alone.branch).isEqualTo("main")

        val unborn = parse_status_output("## No commits yet on main\n?? a.go")
        assertThat(unborn.branch).isEqualTo("main")
        assertThat(unborn.upstream).isEmpty()
    }

    @Test
    fun `pull names the remote and branch only when a branch has no upstream yet`() = runBlocking {
        val fixture = git_fixture { true to "" }
        val history = git_history_manager(fixture.manager)

        assertThat(history.pull_merge("/p", remote = "origin", branch = "main").ok).isTrue()
        assertThat(history.pull_merge("/p").ok).isTrue()
        assertThat(history.pull_merge("/p", remote = "--rebase", branch = "main").ok).isTrue()

        assertThat(fixture.executor.commands.map { it.removePrefix("${git_prefix}pull --no-rebase") })
            .containsExactly(" origin main", "", "").inOrder()
    }
}
