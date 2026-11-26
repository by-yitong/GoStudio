package com.jmwl.gostudio.toolchain.runtime

import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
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

internal fun child_pids_of_self(): Set<Int> = runCatching {
    File("/proc/self/task").listFiles()
        ?.flatMap { task ->
            File(task, "children").takeIf { it.isFile }
                ?.readText()?.split(' ')?.mapNotNull { it.trim().toIntOrNull() }
                ?: emptyList()
        }?.toSet()
        ?: emptySet()
}.getOrDefault(emptySet())

internal fun guest_session_pid_of(
    process: Process,
    spawn_candidates: Set<Int> = emptySet(),
    session_id: String = ""
): Int? {
    val via_pid_method = runCatching {
        val method = Process::class.java.getMethod("pid")
        (method.invoke(process) as Number).toInt()
    }.getOrNull()
    if (via_pid_method != null) return via_pid_method
    return spawn_candidates.firstOrNull { pid ->
        val environ = runCatching { File("/proc/$pid/environ").readBytes() }.getOrNull()
        environ != null && environ_contains_marker(environ, session_id)
    }
}

internal fun kill_marked_processes(session_id: String) {
    val marker = "$guest_session_id_key=$session_id"
    val self_pid = runCatching { File("/proc/self").canonicalFile.name.toIntOrNull() }.getOrNull()
    val entries = File("/proc").listFiles() ?: return
    for (entry in entries) {
        val pid = entry.name.toIntOrNull() ?: continue
        if (pid == self_pid) continue
        val environ = runCatching { File(entry, "environ").readBytes() }.getOrNull() ?: continue
        if (!environ_contains_marker(environ, session_id)) continue
        runCatching { Os.kill(pid, OsConstants.SIGKILL) }
    }
}

internal fun stop_guest_session(
    process: Process,
    session_id: String,
    stdin_stream: OutputStream?,
    spawn_candidates: Set<Int> = emptySet()
) {
    runCatching { stdin_stream?.close() }
    val pid = guest_session_pid_of(process, spawn_candidates, session_id)
    if (pid != null) runCatching { Os.kill(pid, OsConstants.SIGTERM) }
    if (process.waitFor(500, TimeUnit.MILLISECONDS)) {
        kill_marked_processes(session_id)
        return
    }
    runCatching { process.destroyForcibly() }
    kill_marked_processes(session_id)
}

class guest_process_session internal constructor(
    private val process: Process,
    private val session_id: String,
    private val spawn_candidates: Set<Int>,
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
        stop_guest_session(process, session_id, stdin, spawn_candidates)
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

    suspend fun run(spec: guest_command_spec): guest_command_result {
        val session = start(spec)
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        try {
            var timed_out = false
            coroutineScope {
                val stdout_job = launch {
                    for (line in session.stdout_lines) stdout.append(line).append('\n')
                }
                val stderr_job = launch {
                    for (line in session.stderr_lines) stderr.append(line).append('\n')
                }
                if (spec.timeout_millis > 0) {
                    val finished = withTimeoutOrNull(spec.timeout_millis) { session.await_exit() }
                    if (finished == null) {
                        timed_out = true
                        withContext(Dispatchers.IO) { session.stop() }
                    }
                }
                stdout_job.join()
                stderr_job.join()
            }
            return guest_command_result(
                exit_code = session.await_exit(),
                stdout = stdout.toString().removeSuffix("\n"),
                stderr = stderr.toString().removeSuffix("\n"),
                timed_out = timed_out
            )
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) { session.stop() }
                session.abandon_outputs()
            }
            throw e
        }
    }

    suspend fun start(spec: guest_command_spec): guest_process_session = withContext(Dispatchers.IO + NonCancellable) {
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
        val children_before = child_pids_of_self()
        val process = process_factory(command, host_environment)
        val spawn_candidates = child_pids_of_self() - children_before
        val stdin_stream: OutputStream? = if (spec.stdin) {
            process.outputStream
        } else {
            runCatching { process.outputStream.close() }
            null
        }
        guest_process_session(process, session_id, spawn_candidates, stdin_stream)
    }
}
