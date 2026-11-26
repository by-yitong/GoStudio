package com.jmwl.gostudio.toolchain.runtime

import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class toolchain_environment_snapshot(
    val path: String,
    val env: Map<String, String>
)

data class guest_command_spec(
    val command: String,
    val working_dir: String? = null,
    val env: Map<String, String> = emptyMap(),
    val stdin: Boolean = false,
    val timeout_millis: Long = 0L
)

data class guest_command_result(
    val exit_code: Int,
    val stdout: String,
    val stderr: String,
    val timed_out: Boolean
)

internal data class guest_launch_plan(
    val shell_command: String,
    val working_dir: String,
    val environment: Map<String, String>
)

internal fun guest_working_dir(working_dir: String?): String =
    working_dir?.takeIf { it.isNotBlank() } ?: "/home"

internal fun guest_shell_command(command: String, shell: String): String =
    "exec $shell -c ${shell_quote(command)}"

internal fun guest_command_environment(
    snapshot: toolchain_environment_snapshot,
    spec: guest_command_spec
): Map<String, String> {
    val merged = LinkedHashMap(snapshot.env)
    merged.putAll(spec.env)
    if (!merged.containsKey("PATH")) merged["PATH"] = snapshot.path
    return merged
}

internal fun guest_launch_plan(
    snapshot: toolchain_environment_snapshot,
    spec: guest_command_spec,
    shell: String
): guest_launch_plan = guest_launch_plan(
    shell_command = guest_shell_command(spec.command, shell),
    working_dir = guest_working_dir(spec.working_dir),
    environment = guest_command_environment(snapshot, spec)
)

internal fun shell_quote(value: String): String =
    "'" + value.replace("'", "'\\''") + "'"

fun guest_shell_for(paths: toolchain_runtime_paths): String =
    if (java.io.File(paths.rootfs_dir, "bin/bash").isFile) "/bin/bash" else "/bin/sh"

/**
 * 插件专属的容器进程会话：stop() 只影响本会话自己的进程树，
 * 依靠 proot --kill-on-exit 与对主进程的 destroy/destroyForcibly 终止，
 * 绝不按进程名杀进程。
 */
class guest_process_session internal constructor(
    private val process: Process,
    stdin_stream: OutputStream?
) {
    val stdin: OutputStream? = stdin_stream
    private val stdout_channel = Channel<String>(256)
    private val stderr_channel = Channel<String>(256)
    val stdout_lines: ReceiveChannel<String> = stdout_channel
    val stderr_lines: ReceiveChannel<String> = stderr_channel

    private val exit_state = MutableStateFlow<Int?>(null)
    val exit_code: StateFlow<Int?> = exit_state

    private val stdout_reader = read_into(process.inputStream, stdout_channel)
    private val stderr_reader = read_into(process.errorStream, stderr_channel)

    init {
        stdout_reader.start()
        stderr_reader.start()
        Thread {
            val code = runCatching { process.waitFor() }.getOrDefault(-1)
            stdout_reader.join()
            stderr_reader.join()
            exit_state.value = code
        }.apply { isDaemon = true }.start()
    }

    fun stop() {
        runCatching { stdin?.close() }
        if (!process.isAlive) return
        process.destroy()
        runCatching {
            if (!process.waitFor(500, TimeUnit.MILLISECONDS) && process.isAlive) {
                process.destroyForcibly()
            }
        }.onFailure {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    suspend fun await_exit(): Int = exit_state.filterNotNull().first()

    private fun read_into(stream: InputStream, channel: Channel<String>): Thread = Thread {
        try {
            stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) channel.trySendBlocking(line)
            }
        } catch (_: Exception) {
        } finally {
            channel.close()
        }
    }.apply { isDaemon = true }
}

class guest_process_runner(
    private val paths: toolchain_runtime_paths,
    private val environment: () -> toolchain_environment_snapshot,
    private val before_start: () -> Unit = {}
) {

    suspend fun run(spec: guest_command_spec): guest_command_result {
        val session = start(spec)
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        try {
            var timed_out = false
            if (spec.timeout_millis > 0) {
                val finished = withTimeoutOrNull(spec.timeout_millis) {
                    session.await_exit()
                    true
                }
                if (finished != true) {
                    timed_out = true
                    session.stop()
                }
            }
            drain_to_end(session, stdout, stderr)
            val exit_code = session.await_exit()
            return guest_command_result(
                exit_code = exit_code,
                stdout = stdout.toString().removeSuffix("\n"),
                stderr = stderr.toString().removeSuffix("\n"),
                timed_out = timed_out
            )
        } catch (e: CancellationException) {
            session.stop()
            withContext(NonCancellable) { drain_to_end(session, stdout, stderr) }
            throw e
        }
    }

    suspend fun start(spec: guest_command_spec): guest_process_session = withContext(Dispatchers.IO) {
        before_start()
        val snapshot = environment()
        val plan = guest_launch_plan(snapshot, spec, guest_shell_for(paths))
        val process = proot_process_runner(paths, snapshot.path).start(
            command = plan.shell_command,
            working_dir = plan.working_dir,
            extra_environment = plan.environment
        )
        guest_process_session(process, process.outputStream.takeIf { spec.stdin })
    }

    private suspend fun drain_to_end(
        session: guest_process_session,
        stdout: StringBuilder,
        stderr: StringBuilder
    ) {
        coroutineScope {
            launch {
                for (line in session.stdout_lines) stdout.append(line).append('\n')
            }
            launch {
                for (line in session.stderr_lines) stderr.append(line).append('\n')
            }
        }
    }
}
