package com.jmwl.gostudio.toolchain.runtime

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class proot_shell_runner_test {

    private fun paths_with_fake_proot(proot_script: String): toolchain_runtime_paths {
        val root = Files.createTempDirectory("proot-shell-test").toFile()
        val native = File(root, "native").apply { mkdirs() }
        File(native, "libproot_exec.so")
            .apply { writeText(proot_script); setExecutable(true) }
        File(native, "libproot_loader.so").writeText("loader")
        val rootfs = File(root, "rootfs").apply { mkdirs() }
        return toolchain_runtime_paths(
            gostudio_dir = root,
            home_dir = root,
            rootfs_dir = rootfs,
            proot_tmp_dir = root,
            external_storage_dir = null,
            native_library_dir = native
        )
    }

    @Test
    fun `正常执行完毕不调用会话停止`() = runBlocking {
        var stop_calls = 0
        val runner = proot_shell_runner(
            paths = paths_with_fake_proot("#!/bin/sh\nexit 0\n"),
            path = "/usr/bin",
            stop_session = { _, _ -> stop_calls++ }
        )

        val ok = runner.execute(command = "echo hello", on_log = {})

        assertThat(ok).isTrue()
        assertThat(stop_calls).isEqualTo(0)
    }

    @Test
    fun `超时走会话停止并返回失败`() = runBlocking {
        var stop_calls = 0
        val runner = proot_shell_runner(
            paths = paths_with_fake_proot("#!/bin/sh\nsleep 5\n"),
            path = "/usr/bin",
            stop_session = { process, session_id ->
                stop_calls++
                stop_guest_session(process, session_id, null)
            }
        )

        val ok = runner.execute(command = "apk update", timeout_millis = 300, on_log = {})

        assertThat(ok).isFalse()
        assertThat(stop_calls).isEqualTo(1)
    }

    @Test
    fun `取消路径恰好停止一次会话`() = runBlocking {
        val marker = Files.createTempFile("proot-cancel", ".marker").toFile()
        marker.delete()
        val stop_calls = java.util.concurrent.atomic.AtomicInteger(0)
        val runner = proot_shell_runner(
            paths = paths_with_fake_proot("#!/bin/sh\ntouch '${marker.absolutePath}'\nsleep 30\n"),
            path = "/usr/bin",
            stop_session = { process, session_id ->
                stop_calls.incrementAndGet()
                stop_guest_session(process, session_id, null)
            }
        )
        val job = launch(Dispatchers.IO) {
            runner.execute(command = "sleep", on_log = {})
        }
        withTimeout(5_000) {
            while (!marker.exists()) delay(10)
        }
        job.cancelAndJoin()

        assertThat(stop_calls.get()).isEqualTo(1)
    }

    @Test
    fun `stdin 关闭后读 stdin 的命令立即收到 EOF`() = runBlocking {
        val runner = proot_shell_runner(
            paths = paths_with_fake_proot("#!/bin/sh\nread line || true\necho done\n"),
            path = "/usr/bin"
        )

        val started_at = System.currentTimeMillis()
        val ok = withTimeout(3_000) { runner.execute(command = "read-stdin", on_log = {}) }
        val elapsed = System.currentTimeMillis() - started_at

        assertThat(ok).isTrue()
        assertThat(elapsed).isAtMost(2_500)
    }
}
