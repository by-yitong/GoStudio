package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.Secrets
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private class shell_git_executor(
    private val environment: (String) -> Pair<Int, List<String>>
) : git_executor {
    val commands = mutableListOf<String>()
    val shell_output = mutableListOf<List<String>>()

    override suspend fun execute(
        command: String,
        working_dir: String?,
        env: Map<String, String>,
        timeout_ms: Long
    ): git_execution {
        commands.add(command)
        val (code, lines) = environment(command)
        shell_output += lines
        return git_execution(ok = code == 0, output = lines.joinToString("\n"))
    }
}

private class plain_secrets : Secrets {
    private val values = linkedMapOf<String, String>()
    override fun get(key: String): String? = values[key]
    override fun set(key: String, value: String) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
    override fun keys(): Set<String> = values.keys.toSet()
}

private fun manager_of(executor: git_executor): git_manager {
    val files = git_credential_files(
        auth_root = File(System.getProperty("java.io.tmpdir"), "git-syntax-auth-${System.nanoTime()}").apply { mkdirs() },
        guest_path_of = { null },
        run_in_container = { true }
    )
    return git_manager(executor, git_auth_manager(git_secret_store(plain_secrets()), files, OkHttpClient()))
}

private fun shell_available(): Boolean = runCatching {
    ProcessBuilder("sh", "-c", "exit 0").start().waitFor() == 0
}.getOrDefault(false)

class git_command_shell_syntax_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val sep = 31.toChar().toString()
    private val hash = "5103a36748fb9af0bf20a69f90308f20cb8e9e67"

    private fun fake_git_bin(): File {
        val bin = tmp.newFolder("bin")
        File(bin, "git").apply {
            writeText("#!/bin/sh\nprintf '%s\\n' \"$@\"\n")
            setExecutable(true)
        }
        return bin
    }

    private fun run_in_shell(bin: File, command: String): Pair<Int, List<String>> {
        val process = ProcessBuilder("sh", "-c", command).apply {
            environment()["PATH"] = bin.absolutePath + File.pathSeparator + environment()["PATH"]
        }.start()
        val lines = process.inputStream.bufferedReader().readLines()
        val errors = process.errorStream.bufferedReader().readLines()
        return process.waitFor() to (lines + errors)
    }

    private fun real_shell_manager(): Triple<git_manager, shell_git_executor, List<List<String>>> {
        assumeTrue("this machine has no sh", shell_available())
        val bin = fake_git_bin()
        val executor = shell_git_executor { command -> run_in_shell(bin, command) }
        return Triple(manager_of(executor), executor, executor.shell_output)
    }

    @Test
    fun `ref list format reaches git as one argument instead of breaking the shell`() = runBlocking<Unit> {
        val (manager, executor, outputs) = real_shell_manager()

        git_ref_manager(manager).all_refs("/p")

        val arguments = outputs.single()
        assertThat(executor.commands.single()).contains("--format=")
        assertThat(REF_LIST_FORMAT).contains(sep)
        assertThat(REF_LIST_FORMAT).doesNotContain("%x1f")
        assertThat(arguments).contains("--format=$REF_LIST_FORMAT")
        assertThat(arguments).containsAtLeast("refs/heads", "refs/remotes", "refs/tags")
        assertThat(arguments.none { it.contains("syntax error") }).isTrue()
    }

    @Test
    fun `commit log format reaches git as one argument`() = runBlocking<Unit> {
        val (manager, _, outputs) = real_shell_manager()

        git_history_manager(manager).log("/p", skip = 20, limit = 50)

        val arguments = outputs.single()
        assertThat(arguments).contains("--pretty=format:%H%x1f%h%x1f%an%x1f%at%x1f%s%x1f%P%x1f%b")
        assertThat(arguments).containsAtLeast("--skip", "20", "-n", "50")
    }

    @Test
    fun `every command the panel sends parses in a real shell`() = runBlocking<Unit> {
        val (manager, executor, outputs) = real_shell_manager()
        val history = git_history_manager(manager)

        manager.is_git_available()
        manager.is_repository("/p")
        manager.status("/p")
        manager.remotes("/p")
        manager.add_remote("/p", "origin", "https://example.com/a(b)?x=1&y=2;rm.git")
        manager.set_remote_url("/p", "origin", "git@example.com:a.git")
        manager.push_to("/p", "origin", "feature (x)", set_upstream = true)
        manager.stop_tracking("/p", "secrets.yaml")
        manager.resolve_conflict("/p", take_remote = false, paths = listOf("a b.go", "c.go"))
        manager.abort_merge("/p")
        manager.complete_merge("/p", "合并 remote 的改动 (x) & 2")
        manager.diff_against_head("/p", "a.go")
        git_ref_manager(manager).all_refs("/p")
        history.log("/p")
        history.stash_list("/p")
        history.stash_push("/p", "wip: test (1) & 2")

        val failures = outputs.flatten().filter { it.contains("syntax error") || it.contains("unexpected") }
        assertThat(executor.commands).hasSize(17)
        assertThat(failures).isEmpty()
    }

    @Test
    fun `root commit survives having its empty parent and body fields trimmed away`() {
        val raw = "$hash${sep}5103a36${sep}GoStudio${sep}1796125979${sep}first${sep}${sep}\n"

        val entries = parse_log_lines(normalize_output(raw))

        assertThat(entries).hasSize(1)
        assertThat(entries.single().full_hash).isEqualTo(hash)
        assertThat(entries.single().short_hash).isEqualTo("5103a36")
        assertThat(entries.single().subject).isEqualTo("first")
        assertThat(entries.single().parents).isEmpty()
        assertThat(entries.single().body).isEmpty()
    }

    @Test
    fun `a branch without upstream and a stash without message are still listed`() {
        val refs = parse_for_each_ref("master${sep}$hash${sep}*${sep}refs/heads/master\n")
        assertThat(refs).hasSize(1)
        assertThat(refs.single().kind).isEqualTo(git_ref_kind.LOCAL)
        assertThat(refs.single().is_head).isTrue()
        assertThat(refs.single().upstream).isEmpty()
        assertThat(refs.single().ahead).isEqualTo(0)
        assertThat(refs.single().behind).isEqualTo(0)

        val stashes = parse_stash_list("stash@{0}${sep}abc1234${sep}5 minutes ago")
        assertThat(stashes).hasSize(1)
        assertThat(stashes.single().index).isEqualTo(0)
        assertThat(stashes.single().message).isEmpty()
    }
}
