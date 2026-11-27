package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.ProcessHandle
import com.jmwl.gostudio.pluginapi.ProcessResult
import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.Processes
import com.jmwl.gostudio.toolchain.runtime.guest_command_spec
import com.jmwl.gostudio.toolchain.runtime.guest_process_runner
import com.jmwl.gostudio.toolchain.runtime.guest_process_session
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun guest_path_of(
    host_path: String,
    gostudio_root: File,
    home_root: File
): String? {
    val normalized = host_path.trimEnd('/')
    val gostudio_prefix = gostudio_root.absolutePath.trimEnd('/')
    val home_prefix = home_root.absolutePath.trimEnd('/')
    return when {
        normalized == gostudio_prefix -> "/home/gostudio"
        normalized.startsWith("$gostudio_prefix/") -> "/home/gostudio" + normalized.removePrefix(gostudio_prefix)
        normalized == home_prefix -> "/home"
        normalized.startsWith("$home_prefix/") -> "/home" + normalized.removePrefix(home_prefix)
        normalized.startsWith("/home/") -> host_path
        normalized == "/home" -> "/home"
        else -> null
    }
}

private fun ProcessSpec.to_guest_spec(): guest_command_spec = guest_command_spec(
    command = command,
    working_dir = workingDir,
    env = env,
    stdin = stdin,
    timeout_millis = timeoutMillis
)

internal class plugin_process_handle(private val session: guest_process_session) : ProcessHandle {

    override val stdin: OutputStream? get() = session.stdin
    override val stdout: ReceiveChannel<String> get() = session.stdout_lines
    override val stderr: ReceiveChannel<String> get() = session.stderr_lines
    override val exitCode: StateFlow<Int?> get() = session.exit_code

    override suspend fun awaitExit(): Int = session.await_exit()

    override fun stop() {
        session.stop()
    }
}

internal class failed_process_handle(reason: String) : ProcessHandle {

    private val exit = MutableStateFlow<Int?>(-1)
    private val stderr_channel = Channel<String>(1).apply {
        trySend(reason)
        close()
    }
    private val stdout_channel = Channel<String>(1).apply { close() }

    override val stdin: OutputStream? = null
    override val stdout: ReceiveChannel<String> = stdout_channel
    override val stderr: ReceiveChannel<String> = stderr_channel
    override val exitCode: StateFlow<Int?> = exit

    override suspend fun awaitExit(): Int = -1

    override fun stop() {}
}

object plugin_process_registry {

    private val lock = Any()
    private val sessions = LinkedHashMap<String, MutableList<guest_process_session>>()
    internal var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun register(plugin_id: String, session: guest_process_session) {
        synchronized(lock) { sessions.getOrPut(plugin_id) { mutableListOf() }.add(session) }
        scope.launch {
            session.await_exit()
            unregister(plugin_id, session)
        }
    }

    fun unregister(plugin_id: String, session: guest_process_session) {
        synchronized(lock) {
            val list = sessions[plugin_id] ?: return
            list.remove(session)
            if (list.isEmpty()) sessions.remove(plugin_id)
        }
    }

    suspend fun stop_all_of(plugin_id: String) = withContext(Dispatchers.IO) {
        val targets = synchronized(lock) { sessions[plugin_id].orEmpty().toList() }
        for (session in targets) {
            session.stop()
        }
    }

    internal fun sessions_of(plugin_id: String): List<guest_process_session> =
        synchronized(lock) { sessions[plugin_id].orEmpty().toList() }
}

class plugin_process_service(
    private val plugin_id: String,
    private val runner: guest_process_runner
) : Processes {

    override fun guestPath(hostPath: String): String? {
        val paths = com.jmwl.gostudio.toolchain.toolchain_runtime_provider.paths()
        return guest_path_of(hostPath, paths.gostudio_dir, paths.home_dir)
    }

    override suspend fun run(spec: ProcessSpec): ProcessResult {
        return try {
            val result = runner.run(spec.to_guest_spec())
            ProcessResult(result.exit_code, result.stdout, result.stderr, result.timed_out)
        } catch (error: IllegalArgumentException) {
            ProcessResult(-1, "", error.message ?: error.javaClass.simpleName, false)
        } catch (error: IOException) {
            ProcessResult(-1, "", error.message ?: error.javaClass.simpleName, false)
        }
    }

    override suspend fun start(spec: ProcessSpec): ProcessHandle {
        return try {
            val session = runner.start(spec.to_guest_spec())
            plugin_process_registry.register(plugin_id, session)
            plugin_process_handle(session)
        } catch (error: IllegalArgumentException) {
            failed_process_handle(error.message ?: error.javaClass.simpleName)
        } catch (error: IOException) {
            failed_process_handle(error.message ?: error.javaClass.simpleName)
        }
    }
}
