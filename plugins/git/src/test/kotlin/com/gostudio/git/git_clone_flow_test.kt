package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.Secrets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.nio.file.Files

private class flow_fake_secrets : Secrets {
    private val values = linkedMapOf<String, String>()
    override fun get(key: String): String? = values[key]
    override fun set(key: String, value: String) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
    override fun keys(): Set<String> = values.keys.toSet()
}

private class fake_stream_runner(
    private val handler: suspend (String) -> git_execution
) : git_stream_executor {
    val commands = mutableListOf<String>()

    override suspend fun execute(
        command: String,
        working_dir: String?,
        env: Map<String, String>,
        timeout_ms: Long,
        on_log: (String) -> Unit
    ): git_execution {
        commands.add(command)
        return handler(command)
    }
}

class git_clone_flow_test {

    private fun temp_root(): File = Files.createTempDirectory("git-clone-flow").toFile()

    private fun new_auth(): git_auth_manager = git_auth_manager(
        git_secret_store(flow_fake_secrets()),
        git_credential_files(
            auth_root = Files.createTempDirectory("git-auth").toFile(),
            guest_path_of = { null },
            run_in_container = { true }
        )
    )

    @Test
    fun `failed clone deletes half done directory`() = runBlocking {
        val root = temp_root()
        val logs = mutableListOf<String>()
        val runner = fake_stream_runner { git_execution(false, "fatal: repository not found") }
        val flow = git_clone_flow(runner, new_auth(), { true })
        val target = File(root, "repo").apply { mkdirs() }
        val ok = flow.clone_repository(root, "repo", "https://github.com/o/repo", "", { logs.add(it) }, {})
        assertThat(ok).isFalse()
        assertThat(target.exists()).isFalse()
        assertThat(logs).contains("fatal: repository not found")
        assertThat(runner.commands.single())
            .contains("clone --depth=1 --single-branch https://github.com/o/repo repo")
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `missing go mod deletes directory with hint`() = runBlocking {
        val root = temp_root()
        val logs = mutableListOf<String>()
        val runner = fake_stream_runner { git_execution(true, "") }
        val flow = git_clone_flow(runner, new_auth(), { true })
        val target = File(root, "repo").apply { mkdirs() }
        val ok = flow.clone_repository(root, "repo", "https://github.com/o/repo", "", { logs.add(it) }, {})
        assertThat(ok).isFalse()
        assertThat(target.exists()).isFalse()
        assertThat(logs).contains("仓库根目录缺少 go.mod，不是可打开的 Go 项目")
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `go mod present succeeds and keeps directory`() = runBlocking {
        val root = temp_root()
        val logs = mutableListOf<String>()
        val progress = mutableListOf<Int>()
        val runner = fake_stream_runner { git_execution(true, "Cloning into 'repo'... done.") }
        val flow = git_clone_flow(runner, new_auth(), { true })
        val target = File(root, "repo").apply {
            mkdirs()
            File(this, "go.mod").writeText("module demo")
        }
        val ok = flow.clone_repository(root, "repo", "https://github.com/o/repo", "", { logs.add(it) }, {
            progress.add(it)
        })
        assertThat(ok).isTrue()
        assertThat(target.exists()).isTrue()
        assertThat(File(target, "go.mod").isFile).isTrue()
        assertThat(progress.last()).isEqualTo(88)
        assertThat(logs).contains("仓库：https://github.com/o/repo")
        assertThat(logs).contains("目标：repo")
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `cancellation deletes half done directory and rethrows`() = runBlocking {
        val root = temp_root()
        val runner = fake_stream_runner { awaitCancellation() }
        val flow = git_clone_flow(runner, new_auth(), { true })
        val target = File(root, "repo").apply { mkdirs() }
        val job = launch {
            flow.clone_repository(root, "repo", "https://github.com/o/repo", "", {}, {})
        }
        delay(200)
        job.cancel()
        job.join()
        assertThat(job.isCancelled).isTrue()
        assertThat(target.exists()).isFalse()
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `git missing logs hint and skips clone`() = runBlocking {
        val root = temp_root()
        val logs = mutableListOf<String>()
        val runner = fake_stream_runner { git_execution(true, "") }
        val flow = git_clone_flow(runner, new_auth(), { false })
        val ok = flow.clone_repository(root, "repo", "https://github.com/o/repo", "", { logs.add(it) }, {})
        assertThat(ok).isFalse()
        assertThat(logs).contains("Git 未安装，请先到「工具」页安装 Git")
        assertThat(runner.commands).isEmpty()
        assertThat(File(root, "repo").exists()).isFalse()
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `branch flag is quoted into clone command`() = runBlocking {
        val root = temp_root()
        val runner = fake_stream_runner { git_execution(true, "") }
        val flow = git_clone_flow(runner, new_auth(), { true })
        File(root, "repo").apply {
            mkdirs()
            File(this, "go.mod").writeText("module demo")
        }
        val ok = flow.clone_repository(root, "repo", "https://github.com/o/repo", "dev 1", {}, {})
        assertThat(ok).isTrue()
        assertThat(runner.commands.single()).contains("--branch 'dev 1' ")
        assertThat(root.deleteRecursively()).isTrue()
    }
}
