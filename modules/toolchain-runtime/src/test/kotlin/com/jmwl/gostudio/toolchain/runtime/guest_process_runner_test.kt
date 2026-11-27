package com.jmwl.gostudio.toolchain.runtime

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class guest_process_runner_test {

    private fun temp_paths(): toolchain_runtime_paths {
        val root = Files.createTempDirectory("guest-runner-test").toFile()
        root.deleteOnExit()
        return toolchain_runtime_paths(
            gostudio_dir = root,
            home_dir = root,
            rootfs_dir = root,
            proot_tmp_dir = root,
            external_storage_dir = null,
            native_library_dir = root
        )
    }

    private fun runner_with_command(command: String, timeout_millis: Long = 0L): Pair<guest_process_runner, guest_command_spec> {
        val spec = guest_command_spec(command = command, timeout_millis = timeout_millis)
        val runner = guest_process_runner(
            paths = temp_paths(),
            environment = { toolchain_environment_snapshot("/usr/bin", linkedMapOf("PATH" to "/usr/bin")) },
            process_factory = { _, _ -> ProcessBuilder("sh", "-c", command).start() }
        )
        return runner to spec
    }

    @Test
    fun `run 输出很大且带超时时仍能收齐全部输出且不误判超时`() = runBlocking {
        val (runner, spec) = runner_with_command("seq 1 2000", timeout_millis = 5_000)

        val started_at = System.currentTimeMillis()
        val result = withTimeout(10_000) { runner.run(spec) }
        val elapsed = System.currentTimeMillis() - started_at

        assertThat(result.timed_out).isFalse()
        assertThat(result.exit_code).isEqualTo(0)
        val lines = result.stdout.split('\n')
        assertThat(lines).hasSize(2000)
        assertThat(lines.first()).isEqualTo("1")
        assertThat(lines.last()).isEqualTo("2000")
        assertThat(elapsed).isAtMost(2_000)
    }

    @Test
    fun `run 分离两路输出并带回退出码`() = runBlocking {
        val (runner, spec) = runner_with_command("echo out-line; echo err-line >&2; exit 3")

        val result = runner.run(spec)

        assertThat(result.timed_out).isFalse()
        assertThat(result.exit_code).isEqualTo(3)
        assertThat(result.stdout).isEqualTo("out-line")
        assertThat(result.stderr).isEqualTo("err-line")
    }

    @Test
    fun `stdin 未暴露时读 stdin 的命令立即收到 EOF`() = runBlocking {
        val (runner, spec) = runner_with_command("read line; echo got:\$line", timeout_millis = 5_000)

        val result = withTimeout(10_000) { runner.run(spec) }

        assertThat(result.timed_out).isFalse()
        assertThat(result.exit_code).isEqualTo(0)
        assertThat(result.stdout).isEqualTo("got:")
    }

    @Test
    fun `environ 按精确条目匹配会话标记`() {
        val session_id = new_guest_session_id()
        val environ = "HOME=/home\u0000GOSTUDIO_SESSION_ID=$session_id\u0000PATH=/bin".toByteArray()

        assertThat(environ_contains_marker(environ, session_id)).isTrue()
        assertThat(environ_contains_marker(environ, "another-session")).isFalse()
        assertThat(environ_contains_marker(byteArrayOf(), session_id)).isFalse()
    }

    @Test
    fun `environ 匹配不会被相似变量名或更长取值欺骗`() {
        val session_id = "abc"
        val environ = "XGOSTUDIO_SESSION_ID=abc\u0000GOSTUDIO_SESSION_ID=abcdef".toByteArray()

        assertThat(environ_contains_marker(environ, session_id)).isFalse()
    }

    @Test
    fun `发信号目标只包含带本会话标记的他人进程`() {
        val session_id = new_guest_session_id()
        val entries = listOf(
            100 to "HOME=/home\u0000GOSTUDIO_SESSION_ID=$session_id".toByteArray(),
            101 to "HOME=/home".toByteArray(),
            102 to null,
            103 to "GOSTUDIO_SESSION_ID=another-session".toByteArray(),
            104 to "XGOSTUDIO_SESSION_ID=$session_id".toByteArray(),
            999 to "GOSTUDIO_SESSION_ID=$session_id".toByteArray()
        )

        val targets = marked_process_pids(entries, session_id, self_pid = 999)

        assertThat(targets).containsExactly(100)
    }

    @Test
    fun `没有匹配条目时发信号目标为空`() {
        val session_id = new_guest_session_id()
        val entries = listOf(
            100 to "HOME=/home".toByteArray(),
            101 to null,
            102 to "GOSTUDIO_SESSION_ID=stale".toByteArray()
        )

        assertThat(marked_process_pids(entries, session_id, self_pid = 7)).isEmpty()
    }

    @Test
    fun `每次生成的会话标记不同`() {
        assertThat(new_guest_session_id()).isNotEqualTo(new_guest_session_id())
    }

    @Test
    fun `启动途中取消调用方时已拉起的进程被停掉`() = runBlocking<Unit> {
        val process_ref = AtomicReference<Process?>(null)
        val spec = guest_command_spec(command = "sleep 30")
        val runner = guest_process_runner(
            paths = temp_paths(),
            environment = { toolchain_environment_snapshot("/usr/bin", linkedMapOf("PATH" to "/usr/bin")) },
            process_factory = { _, host_environment ->
                Thread.sleep(300)
                ProcessBuilder("sh", "-c", "sleep 30")
                    .apply { environment().putAll(host_environment) }
                    .start()
                    .also { process_ref.set(it) }
            }
        )

        val job = launch { runner.start(spec) }
        delay(50)
        val cancelled_at = System.currentTimeMillis()
        job.cancelAndJoin()

        var stopped = false
        while (System.currentTimeMillis() - cancelled_at < 1_000) {
            val process = process_ref.get()
            if (process != null && !process.isAlive) {
                stopped = true
                break
            }
            delay(25)
        }

        assertThat(process_ref.get()).isNotNull()
        assertThat(stopped).isTrue()
    }

    @Test
    fun `超时后仍有进程握住输出管道时 run 也有上限地返回`() = runBlocking {
        val spec = guest_command_spec(command = "orphan", timeout_millis = 300)
        val runner = guest_process_runner(
            paths = temp_paths(),
            environment = { toolchain_environment_snapshot("/usr/bin", linkedMapOf("PATH" to "/usr/bin")) },
            process_factory = { _, host_environment ->
                ProcessBuilder("sh", "-c", "env -i sleep 8 & echo bg-started")
                    .apply { environment().putAll(host_environment) }
                    .start()
            }
        )

        val started_at = System.currentTimeMillis()
        val result = withTimeout(5_000) { runner.run(spec) }
        val elapsed = System.currentTimeMillis() - started_at

        assertThat(result.timed_out).isTrue()
        assertThat(result.exit_code).isEqualTo(-1)
        assertThat(result.stdout).contains("bg-started")
        assertThat(elapsed).isAtMost(4_500)
    }

    @Test
    fun `run 的输出超过上限时截断并标记 truncated`() = runBlocking {
        val (runner, spec) = runner_with_command("seq 1 10000", timeout_millis = 10_000)
        runner.run_output_limit_chars = 4 * 6

        val result = withTimeout(10_000) { runner.run(spec) }

        assertThat(result.timed_out).isFalse()
        assertThat(result.truncated).isTrue()
        assertThat(result.stdout.length).isAtMost(4 * 6 + output_truncated_notice.length + 4)
        assertThat(result.stdout).endsWith(output_truncated_notice)
    }

    @Test
    fun `输出在上限内时不标记 truncated`() = runBlocking {
        val (runner, spec) = runner_with_command("echo hello", timeout_millis = 5_000)
        runner.run_output_limit_chars = 100

        val result = runner.run(spec)

        assertThat(result.stdout).isEqualTo("hello")
        assertThat(result.truncated).isFalse()
        assertThat(result.stdout).doesNotContain(output_truncated_notice)
    }

    @Test
    fun `截断提示只出现在被截断的那一路输出`() = runBlocking {
        val (runner, spec) = runner_with_command("printf err-line >&2; seq 1 10000", timeout_millis = 10_000)
        runner.run_output_limit_chars = 4 * 6

        val result = withTimeout(10_000) { runner.run(spec) }

        assertThat(result.stdout).endsWith(output_truncated_notice)
        assertThat(result.stderr).isEqualTo("err-line")
    }
}
