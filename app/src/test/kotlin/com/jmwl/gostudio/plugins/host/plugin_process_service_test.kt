package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.toolchain.runtime.guest_process_runner
import com.jmwl.gostudio.toolchain.runtime.toolchain_environment_snapshot
import com.jmwl.gostudio.toolchain.runtime.toolchain_runtime_paths
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_process_service_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var gostudio_dir: File
    private lateinit var home_dir: File

    @Before
    fun setUp() {
        gostudio_dir = tmp.newFolder("gostudio")
        home_dir = tmp.newFolder("home")
        plugin_process_registry.scope.cancel()
        plugin_process_registry.scope =
            kotlinx.coroutines.CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    private class fake_process(
        private val exit_code: Int,
        stdout: String = "",
        stderr: String = "",
        exit_immediately: Boolean = true
    ) : java.lang.Process() {

        private val stdout_stream: InputStream = ByteArrayInputStream(stdout.toByteArray())
        private val stderr_stream: InputStream = ByteArrayInputStream(stderr.toByteArray())
        private val output_stream: OutputStream = ByteArrayOutputStream()
        private val exit_latch = CountDownLatch(if (exit_immediately) 0 else 1)

        @Volatile
        var destroy_requested = false
            private set

        override fun getOutputStream(): OutputStream = output_stream

        override fun getInputStream(): InputStream = stdout_stream

        override fun getErrorStream(): InputStream = stderr_stream

        override fun waitFor(): Int {
            exit_latch.await()
            return exit_code
        }

        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean =
            exit_latch.await(timeout, unit)

        override fun exitValue(): Int {
            if (exit_latch.count != 0L) throw IllegalThreadStateException()
            return exit_code
        }

        override fun destroy() {
            destroy_requested = true
            exit_latch.countDown()
        }

        override fun destroyForcibly(): java.lang.Process {
            destroy_requested = true
            exit_latch.countDown()
            return this
        }
    }

    private val snapshot = toolchain_environment_snapshot(
        path = "/usr/local/bin:/usr/bin",
        env = mapOf("PATH" to "/usr/local/bin:/usr/bin", "GOOS" to "linux", "HOME" to "/home")
    )

    private fun runner_of(
        process: fake_process,
        captured_command: MutableList<List<String>>? = null,
        captured_environment: MutableList<Map<String, String>>? = null
    ): guest_process_runner {
        val paths = toolchain_runtime_paths(
            gostudio_dir = gostudio_dir,
            home_dir = home_dir,
            rootfs_dir = tmp.newFolder("rootfs"),
            proot_tmp_dir = tmp.newFolder("proot-tmp"),
            external_storage_dir = null,
            native_library_dir = tmp.root
        )
        return guest_process_runner(
            paths = paths,
            environment = { snapshot },
            process_factory = { command, host_environment ->
                captured_command?.add(command)
                captured_environment?.add(host_environment)
                process
            }
        )
    }

    @Test
    fun `run 返回完整结果`() = runBlocking<Unit> {
        val service = plugin_process_service("pid", runner_of(fake_process(3, stdout = "输出\n", stderr = "错误\n")))
        val result = service.run(ProcessSpec(command = "go version"))
        assertThat(result.exitCode).isEqualTo(3)
        assertThat(result.stdout).isEqualTo("输出")
        assertThat(result.stderr).isEqualTo("错误")
        assertThat(result.timedOut).isFalse()
    }

    @Test
    fun `run 的环境是快照环境加 spec 覆盖`() = runBlocking<Unit> {
        val environments = mutableListOf<Map<String, String>>()
        val service = plugin_process_service(
            "pid",
            runner_of(fake_process(0), captured_environment = environments)
        )
        service.run(
            ProcessSpec(
                command = "go env",
                env = mapOf("GOOS" to "windows", "EXTRA" to "1")
            )
        )
        val host_environment = environments.single()
        assertThat(host_environment["GOOS"]).isEqualTo("windows")
        assertThat(host_environment["EXTRA"]).isEqualTo("1")
        assertThat(host_environment["HOME"]).isEqualTo("/home")
        assertThat(host_environment["PATH"]).isEqualTo("/usr/local/bin:/usr/bin")
        assertThat(host_environment).containsKey("GOSTUDIO_SESSION_ID")
    }

    @Test
    fun `run 的 workingDir 原样传给命令规格`() = runBlocking<Unit> {
        val commands = mutableListOf<List<String>>()
        val service = plugin_process_service(
            "pid",
            runner_of(fake_process(0), captured_command = commands)
        )
        service.run(ProcessSpec(command = "go build", workingDir = "/home/gostudio/projects/demo"))
        assertThat(commands.single().joinToString(" ")).contains("/home/gostudio/projects/demo")
    }

    @Test
    fun `容器没准备好时 run 变成失败结果`() = runBlocking<Unit> {
        val paths = toolchain_runtime_paths(
            gostudio_dir = gostudio_dir,
            home_dir = home_dir,
            rootfs_dir = tmp.newFolder("rootfs"),
            proot_tmp_dir = tmp.newFolder("proot-tmp"),
            external_storage_dir = null,
            native_library_dir = tmp.root
        )
        val runner = guest_process_runner(
            paths = paths,
            environment = { snapshot },
            process_factory = { _, _ -> throw IllegalArgumentException("容器环境没有准备好") }
        )
        val service = plugin_process_service("pid", runner)
        val result = service.run(ProcessSpec(command = "go version"))
        assertThat(result.exitCode).isEqualTo(-1)
        assertThat(result.stderr).isEqualTo("容器环境没有准备好")
        assertThat(result.timedOut).isFalse()
    }

    @Test
    fun `启动抛出 IO 异常时 run 与 start 都返回失败而不是异常`() = runBlocking<Unit> {
        val paths = toolchain_runtime_paths(
            gostudio_dir = gostudio_dir,
            home_dir = home_dir,
            rootfs_dir = tmp.newFolder("rootfs"),
            proot_tmp_dir = tmp.newFolder("proot-tmp"),
            external_storage_dir = null,
            native_library_dir = tmp.root
        )
        val runner = guest_process_runner(
            paths = paths,
            environment = { snapshot },
            process_factory = { _, _ -> throw java.io.IOException("fd 耗尽") }
        )
        val service = plugin_process_service("pid-io", runner)

        val result = service.run(ProcessSpec(command = "go version"))
        val handle = service.start(ProcessSpec(command = "go version"))

        assertThat(result.exitCode).isEqualTo(-1)
        assertThat(result.stderr).isEqualTo("fd 耗尽")
        assertThat(handle.awaitExit()).isEqualTo(-1)
        assertThat(handle.stderr.receiveCatching().getOrNull()).isEqualTo("fd 耗尽")
        assertThat(plugin_process_registry.sessions_of("pid-io")).isEmpty()
    }

    @Test
    fun `run 超时终止进程并标记 timedOut`() = runBlocking<Unit> {
        val process = fake_process(2, exit_immediately = false)
        val service = plugin_process_service("pid", runner_of(process))
        val start = System.nanoTime()
        val result = service.run(ProcessSpec(command = "长任务", timeoutMillis = 300))
        val elapsed = (System.nanoTime() - start) / 1_000_000
        assertThat(result.timedOut).isTrue()
        assertThat(elapsed).isAtLeast(300)
        assertThat(process.destroy_requested).isTrue()
    }

    @Test
    fun `start 返回句柄并在退出后从注册表移除`() = runBlocking<Unit> {
        val service = plugin_process_service("pid-exit", runner_of(fake_process(7)))
        val handle = service.start(ProcessSpec(command = "一次性"))
        assertThat(handle).isInstanceOf(plugin_process_handle::class.java)
        withTimeout(5000) {
            while (plugin_process_registry.sessions_of("pid-exit").isNotEmpty()) delay(10)
        }
        assertThat(handle.awaitExit()).isEqualTo(7)
        assertThat(handle.exitCode.value).isEqualTo(7)
    }

    @Test
    fun `start 的 stdout stderr stdin 指向会话`() = runBlocking<Unit> {
        val service = plugin_process_service(
            "pid-streams",
            runner_of(fake_process(0, stdout = "第一行\n第二行\n"))
        )
        val handle = service.start(ProcessSpec(command = "echo", stdin = true))
        val lines = mutableListOf<String>()
        repeat(2) { lines.add(handle.stdout.receive()) }
        assertThat(lines).containsExactly("第一行", "第二行")
        assertThat(handle.stdin).isNotNull()
        handle.awaitExit()
    }

    @Test
    fun `容器没准备好时 start 返回已失败的句柄`() = runBlocking<Unit> {
        val paths = toolchain_runtime_paths(
            gostudio_dir = gostudio_dir,
            home_dir = home_dir,
            rootfs_dir = tmp.newFolder("rootfs"),
            proot_tmp_dir = tmp.newFolder("proot-tmp"),
            external_storage_dir = null,
            native_library_dir = tmp.root
        )
        val runner = guest_process_runner(
            paths = paths,
            environment = { snapshot },
            process_factory = { _, _ -> throw IllegalArgumentException("proot 不存在") }
        )
        val service = plugin_process_service("pid-broken", runner)
        val handle = service.start(ProcessSpec(command = "go version"))
        assertThat(handle.awaitExit()).isEqualTo(-1)
        assertThat(handle.exitCode.value).isEqualTo(-1)
        assertThat(handle.stdin).isNull()
        assertThat(handle.stderr.receiveCatching().getOrNull()).isEqualTo("proot 不存在")
        assertThat(plugin_process_registry.sessions_of("pid-broken")).isEmpty()
    }

    @Test
    fun `stop_all_of 停掉该插件的全部会话并从注册表移除`() = runBlocking<Unit> {
        val never_exit = fake_process(9, exit_immediately = false)
        val service = plugin_process_service("pid-stop", runner_of(never_exit))
        val handle = service.start(ProcessSpec(command = "常驻"))
        withTimeout(5000) {
            while (plugin_process_registry.sessions_of("pid-stop").isEmpty()) delay(10)
        }
        plugin_process_registry.stop_all_of("pid-stop")
        assertThat(handle.awaitExit()).isEqualTo(9)
        assertThat(never_exit.destroy_requested).isTrue()
        withTimeout(5000) {
            while (plugin_process_registry.sessions_of("pid-stop").isNotEmpty()) delay(10)
        }
    }

    @Test
    fun `guestPath 按三个根目录换算`() {
        assertThat(guest_path_of("$gostudio_dir/projects/demo", gostudio_dir, home_dir))
            .isEqualTo("/home/gostudio/projects/demo")
        assertThat(guest_path_of("$gostudio_dir", gostudio_dir, home_dir))
            .isEqualTo("/home/gostudio")
        assertThat(guest_path_of("$home_dir/x.txt", gostudio_dir, home_dir))
            .isEqualTo("/home/x.txt")
        assertThat(guest_path_of("/home/gostudio/已经在容器内", gostudio_dir, home_dir))
            .isEqualTo("/home/gostudio/已经在容器内")
        assertThat(guest_path_of("/data/local/tmp/其他", gostudio_dir, home_dir))
            .isNull()
        assertThat(guest_path_of("relative/path", gostudio_dir, home_dir))
            .isNull()
    }
}
