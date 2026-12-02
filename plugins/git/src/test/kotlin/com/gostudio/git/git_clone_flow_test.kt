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
        assertThat(progress.last()).isEqualTo(92)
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

    @Test
    fun `remote heads asks the repository for branches without cloning`() = runBlocking {
        val runner = fake_stream_runner {
            git_execution(
                true,
                "ref: refs/heads/main\tHEAD\n" +
                    "111111\tHEAD\n" +
                    "222222\trefs/heads/HEAD\n" +
                    "333333\trefs/heads/main\n" +
                    "444444\trefs/heads/dev\n" +
                    "555555\trefs/pull/7/head\n" +
                    "666666\trefs/tags/v1.0\r\n"
            )
        }
        val flow = git_clone_flow(runner, new_auth(), { true })

        val result = flow.remote_heads("https://github.com/o/repo", "/home/gostudio/projects")

        assertThat(runner.commands.single()).isEqualTo(
            "git -c core.quotepath=false ls-remote --symref https://github.com/o/repo HEAD 'refs/heads/*'"
        )
        assertThat(result.problem).isNull()
        assertThat(result.heads).isEqualTo(git_remote_heads("main", listOf("main", "dev")))
    }

    @Test
    fun `remote heads reports why it failed and skips invalid addresses`() = runBlocking {
        val runner = fake_stream_runner { git_execution(false, "fatal: Authentication failed for 'https://x'\n") }
        val flow = git_clone_flow(runner, new_auth(), { true })

        val failed = flow.remote_heads("https://github.com/o/repo", null)
        val skipped = flow.remote_heads("not a url", null)

        assertThat(failed.heads).isNull()
        assertThat(failed.problem).isEqualTo("fatal: Authentication failed for 'https://x'")
        assertThat(skipped).isEqualTo(git_remote_heads_result(null, null))
        assertThat(runner.commands).hasSize(1)
    }

    @Test
    fun `remote heads maps the shared timeout text`() = runBlocking {
        val runner = fake_stream_runner { git_execution(false, "克隆超时") }
        val flow = git_clone_flow(runner, new_auth(), { true })

        assertThat(flow.remote_heads("git@github.com:o/repo.git", null).problem).isEqualTo("连接超时")
        assertThat(runner.commands.single()).contains("ls-remote --symref git@github.com:o/repo.git")
    }

    @Test
    fun `typed clone command runs as written with host options first`() = runBlocking {
        val root = temp_root()
        val runner = fake_stream_runner {
            File(root, "repo").apply {
                mkdirs()
                File(this, "go.mod").writeText("module demo")
            }
            git_execution(true, "")
        }
        val flow = git_clone_flow(runner, new_auth(), { true })

        val ok = flow.clone_with_command(root, "git clone --recurse-submodules -b 'release 1' https://github.com/o/repo.git", {}, {})

        assertThat(ok).isEqualTo(File(root, "repo"))
        assertThat(runner.commands.single()).isEqualTo(
            "git -c core.quotepath=false -c color.ui=never clone --recurse-submodules -b 'release 1' " +
                "https://github.com/o/repo.git repo"
        )
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `typed clone command keeps the directory the user wrote and refuses one that is not empty`() = runBlocking {
        val root = temp_root()
        val runner = fake_stream_runner {
            File(root, "mine/go.mod").writeText("module demo")
            git_execution(true, "")
        }
        val flow = git_clone_flow(runner, new_auth(), { true })
        File(root, "mine").apply { mkdirs() }

        val ok = flow.clone_with_command(root, "git clone git@github.com:o/repo.git mine", {}, {})
        val refused_logs = mutableListOf<String>()
        val refused = flow.clone_with_command(root, "git clone https://github.com/o/repo.git mine", { refused_logs.add(it) }, {})

        assertThat(ok).isEqualTo(File(root, "mine"))
        assertThat(runner.commands.first()).isEqualTo(
            "git -c core.quotepath=false -c color.ui=never clone git@github.com:o/repo.git mine"
        )
        assertThat(refused).isNull()
        assertThat(refused_logs.single()).contains("mine 已经存在")
        assertThat(runner.commands).hasSize(1)
        assertThat(File(root, "mine/go.mod").isFile).isTrue()
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `clone progress follows the download and is capped until the repository is checked`() = runBlocking {
        val root = temp_root()
        val runner = object : git_stream_executor {
            override suspend fun execute(
                command: String,
                working_dir: String?,
                env: Map<String, String>,
                timeout_ms: Long,
                on_log: (String) -> Unit
            ): git_execution = error("the clone should ask for progress")

            override suspend fun execute_with_progress(
                command: String,
                working_dir: String?,
                env: Map<String, String>,
                timeout_ms: Long,
                on_log: (String) -> Unit,
                on_progress: (git_progress) -> Unit
            ): git_execution {
                on_progress(git_progress("receiving", 10))
                on_progress(git_progress("receiving", 80))
                on_progress(git_progress("receiving", 30))
                on_progress(git_progress("resolving", 100))
                File(root, "repo").apply {
                    mkdirs()
                    File(this, "go.mod").writeText("module demo")
                }
                return git_execution(true, "")
            }
        }
        val flow = git_clone_flow(runner, new_auth(), { true })
        val progress = mutableListOf<Int>()
        val stages = mutableListOf<String>()

        val ok = flow.clone_repository(root, "repo", "https://github.com/o/repo", "", {}, { progress.add(it) }, { stages.add(it) })

        assertThat(ok).isTrue()
        assertThat(progress).containsExactly(8, 20, 59, 88, 90, 92).inOrder()
        assertThat(stages).containsExactly("接收对象 10%", "接收对象 80%", "接收对象 30%", "解析增量 100%").inOrder()
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `typed command that is not a clone command is rejected before running anything`() = runBlocking {
        val root = temp_root()
        val runner = fake_stream_runner { git_execution(true, "") }
        val flow = git_clone_flow(runner, new_auth(), { true })
        val logs = mutableListOf<String>()

        val ok = flow.clone_with_command(root, "rm -rf /", { logs.add(it) }, {})

        assertThat(ok).isNull()
        assertThat(runner.commands).isEmpty()
        assertThat(logs.single()).contains("git clone")
    }

    @Test
    fun `typed command without a folder name takes whatever folder the command created`() = runBlocking {
        val root = temp_root()
        val runner = fake_stream_runner {
            File(root, "oddly-named").apply {
                mkdirs()
                File(this, "go.mod").writeText("module demo")
            }
            git_execution(true, "")
        }
        val flow = git_clone_flow(runner, new_auth(), { true })

        val created = flow.clone_with_command(root, "git clone https://github.com/o/repo.git", {}, {})

        assertThat(created).isEqualTo(File(root, "oddly-named"))
        assertThat(runner.commands.single()).endsWith(" https://github.com/o/repo.git repo")
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `typed command that produced no go project says so and removes what it created`() = runBlocking {
        val root = temp_root()
        val runner = fake_stream_runner {
            File(root, "repo").apply {
                mkdirs()
                File(this, "README.md").writeText("not go")
            }
            git_execution(true, "")
        }
        val flow = git_clone_flow(runner, new_auth(), { true })
        val logs = mutableListOf<String>()

        val created = flow.clone_with_command(root, "git clone https://github.com/o/repo.git", { logs.add(it) }, {})

        assertThat(created).isNull()
        assertThat(logs.single()).contains("没找到带 go.mod 的项目目录")
        assertThat(File(root, "repo").exists()).isFalse()
        assertThat(root.deleteRecursively()).isTrue()
    }

    @Test
    fun `typed command that fails removes the folder it half made and keeps older folders`() = runBlocking {
        val root = temp_root()
        val older = File(root, "older").apply { mkdirs() }
        val runner = fake_stream_runner {
            File(root, "repo").apply {
                mkdirs()
                File(this, "partial").writeText("x")
            }
            git_execution(false, "fatal: the remote end hung up unexpectedly")
        }
        val flow = git_clone_flow(runner, new_auth(), { true })
        val logs = mutableListOf<String>()

        val created = flow.clone_with_command(root, "git clone https://github.com/o/repo.git", { logs.add(it) }, {})

        assertThat(created).isNull()
        assertThat(logs.last()).contains("the remote end hung up")
        assertThat(File(root, "repo").exists()).isFalse()
        assertThat(older.isDirectory).isTrue()
        assertThat(root.deleteRecursively()).isTrue()
    }
}
