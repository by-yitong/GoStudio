package com.jmwl.gostudio.toolchain.runtime

import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.EmptyCoroutineContext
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
import kotlinx.coroutines.suspendCancellableCoroutine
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
    val timed_out: Boolean,
    val truncated: Boolean = false
)

internal data class guest_launch_plan(
    val shell_command: String,
    val working_dir: String,
    val environment: Map<String, String>
)

const val guest_session_id_key = "GOSTUDIO_SESSION_ID"

fun new_guest_session_id(): String = UUID.randomUUID().toString()

internal fun guest_working_dir(working_dir: String?): String =
    working_dir?.takeIf { it.isNotBlank() } ?: "/home"

internal fun guest_shell_command(command: String, shell: String): String =
    "exec $shell -c ${proot_process_runner.shell_quote(command)}"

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

fun guest_shell_for(paths: toolchain_runtime_paths): String =
    if (File(paths.rootfs_dir, "bin/bash").isFile) "/bin/bash" else "/bin/sh"

internal fun environ_contains_marker(environ: ByteArray, session_id: String): Boolean {
    val marker = "$guest_session_id_key=$session_id"
    return String(environ, Charsets.UTF_8).split('\u0000').any { it == marker }
}

internal fun marked_process_pids(
    entries: List<Pair<Int, ByteArray?>>,
    session_id: String,
    self_pid: Int?
): List<Int> = entries.filter { (pid, environ) ->
    pid != self_pid && environ != null && environ_contains_marker(environ, session_id)
}.map { (pid, _) -> pid }

private fun self_pid_of(): Int? =
    runCatching { File("/proc/self").canonicalFile.name.toIntOrNull() }.getOrNull()

private fun sweep_marked_processes(session_id: String, signal: Int) {
    val self_pid = self_pid_of()
    val entries = File("/proc").listFiles()?.mapNotNull { entry ->
        val pid = entry.name.toIntOrNull() ?: return@mapNotNull null
        val environ = runCatching { File(entry, "environ").readBytes() }.getOrNull()
        pid to environ
    } ?: return
    for (pid in marked_process_pids(entries, session_id, self_pid)) {
        runCatching { Os.kill(pid, signal) }
    }
}

internal const val collect_grace_millis = 2_000L

fun stop_guest_session(process: Process, session_id: String, stdin_stream: OutputStream?) {
    runCatching { stdin_stream?.close() }
    runCatching {
        try {
            sweep_marked_processes(session_id, OsConstants.SIGTERM)
            if (!process.waitFor(500, TimeUnit.MILLISECONDS)) {
                runCatching { process.destroyForcibly() }
            }
        } finally {
            sweep_marked_processes(session_id, OsConstants.SIGKILL)
        }
    }
}

class guest_process_session internal constructor(
    private val process: Process,
    private val session_id: String,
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
        stop_guest_session(process, session_id, stdin)
    }

    internal fun abandon_outputs() {
        runCatching { stdout_channel.close() }
        runCatching { stderr_channel.close() }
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
    private val before_start: () -> Unit = {},
    private val process_factory: (command: List<String>, host_environment: Map<String, String>) -> Process = { command, host_environment ->
        start_proot_process(paths, command, host_environment)
    }
) {

    internal var run_output_limit_chars: Int = DEFAULT_RUN_OUTPUT_LIMIT_CHARS

    suspend fun run(spec: guest_command_spec): guest_command_result {
        val session = start(spec)
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        try {
            var timed_out = false
            var stdout_truncated = false
            var stderr_truncated = false
            coroutineScope {
                val stdout_job = launch {
                    for (line in session.stdout_lines) {
                        if (!append_within_limit(stdout, line, run_output_limit_chars)) stdout_truncated = true
                    }
                }
                val stderr_job = launch {
                    for (line in session.stderr_lines) {
                        if (!append_within_limit(stderr, line, run_output_limit_chars)) stderr_truncated = true
                    }
                }
                if (spec.timeout_millis > 0) {
                    val finished = withTimeoutOrNull(spec.timeout_millis) { session.await_exit() }
                    if (finished == null) {
                        timed_out = true
                        withContext(Dispatchers.IO) { session.stop() }
                        val drained = withTimeoutOrNull(collect_grace_millis) {
                            stdout_job.join()
                            stderr_job.join()
                        }
                        if (drained == null) session.abandon_outputs()
                        return@coroutineScope
                    }
                }
                stdout_job.join()
                stderr_job.join()
            }
            val exit_code = if (timed_out) {
                withTimeoutOrNull(exit_grace_millis) { session.await_exit() } ?: -1
            } else {
                session.await_exit()
            }
            return guest_command_result(
                exit_code = exit_code,
                stdout = output_text_of(stdout, stdout_truncated),
                stderr = output_text_of(stderr, stderr_truncated),
                timed_out = timed_out,
                truncated = stdout_truncated || stderr_truncated
            )
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) { session.stop() }
                session.abandon_outputs()
            }
            throw e
        }
    }

    suspend fun start(spec: guest_command_spec): guest_process_session = suspendCancellableCoroutine { cont ->
        Dispatchers.IO.dispatch(EmptyCoroutineContext) {
            val outcome = runCatching { start_session(spec) }
            outcome.fold(
                onSuccess = { session -> cont.resume(session) { session.stop() } },
                onFailure = { error -> cont.resumeWith(Result.failure(error)) }
            )
        }
    }

    private fun start_session(spec: guest_command_spec): guest_process_session {
        before_start()
        val snapshot = environment()
        val session_id = new_guest_session_id()
        val guest_environment = LinkedHashMap(guest_command_environment(snapshot, spec))
        guest_environment[guest_session_id_key] = session_id
        val plan = guest_launch_plan(snapshot, spec, guest_shell_for(paths))
        val command = proot_command_builder(paths).command(
            shell_command = plan.shell_command,
            working_dir = plan.working_dir,
            extra_environment = guest_environment
        )
        val host_environment = proot_environment(snapshot.path, guest_environment).as_map(paths)
        val process = process_factory(command, host_environment)
        val stdin_stream: OutputStream? = if (spec.stdin) {
            process.outputStream
        } else {
            runCatching { process.outputStream.close() }
            null
        }
        return guest_process_session(process, session_id, stdin_stream)
    }

    private companion object {
        const val DEFAULT_RUN_OUTPUT_LIMIT_CHARS = 8 * 1024 * 1024
    }
}

internal const val exit_grace_millis = 1_000L
internal const val output_truncated_notice = "[输出已截断]"

internal fun output_text_of(builder: StringBuilder, truncated: Boolean): String {
    val text = builder.toString().removeSuffix("\n")
    if (!truncated) return text
    return if (text.isEmpty()) output_truncated_notice else "$text\n$output_truncated_notice"
}

private fun append_within_limit(builder: StringBuilder, line: String, limit: Int): Boolean {
    if (builder.length >= limit) return false
    val keep = minOf(line.length, limit - builder.length)
    builder.append(line, 0, keep).append('\n')
    return keep == line.length
}
