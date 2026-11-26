package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.OutputSink
import com.jmwl.gostudio.pluginapi.TaskHandle
import com.jmwl.gostudio.pluginapi.TaskSpec
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class editor_task(
    val id: Long,
    val plugin_id: String,
    val plugin_name: String,
    val title: String,
    val project_root: String?,
    val running: Boolean
)

class plugin_task_handle internal constructor(
    val plugin_id: String,
    val plugin_name: String,
    val title: String,
    val project_root: String?,
    internal val stop_block: suspend () -> Unit,
    private val sink: OutputSink,
    private val on_finished: (plugin_task_handle) -> Unit
) : TaskHandle {

    internal var internal_id: Long = 0

    private val finished = CompletableDeferred<Unit>()
    private val finished_flag = java.util.concurrent.atomic.AtomicBoolean(false)

    val completion: CompletableDeferred<Unit> get() = finished

    override fun log(line: String) {
        if (finished_flag.get()) return
        sink.log("[$plugin_name] $line")
    }

    override fun error(line: String) {
        if (finished_flag.get()) return
        sink.error("[$plugin_name] $line")
    }

    override fun finish(success: Boolean) {
        if (!finished_flag.compareAndSet(false, true)) return
        on_finished(this)
        finished.complete(Unit)
    }

    internal suspend fun await_finished() = finished.await()

    internal fun force_finish() {
        if (!finished_flag.compareAndSet(false, true)) return
        finished.complete(Unit)
    }
}

object editor_task_store {

    internal var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    internal var stop_timeout_millis: Long = 10_000L

    private val lock = Any()
    private val tasks = LinkedHashMap<Long, plugin_task_handle>()
    private val _active = MutableStateFlow<List<editor_task>>(emptyList())
    val active: StateFlow<List<editor_task>> = _active

    private var next_id: Long = 1

    suspend fun register(spec: TaskSpec, plugin_id: String, plugin_name: String): plugin_task_handle {
        val handle = plugin_task_handle(
            plugin_id = plugin_id,
            plugin_name = plugin_name,
            title = spec.title,
            project_root = spec.project?.root?.absolutePath,
            stop_block = spec.stop,
            sink = plugin_output_channels.task_sink(plugin_id, plugin_name),
            on_finished = { finished -> remove(finished) }
        )
        synchronized(lock) {
            handle.internal_id = next_id
            next_id += 1
            tasks[handle.internal_id] = handle
            publish_locked()
        }
        coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) remove(handle)
        }
        return handle
    }

    suspend fun stop_all_of(plugin_id: String) {
        val targets = synchronized(lock) { tasks.values.filter { it.plugin_id == plugin_id } }
        stop_handles(targets)
    }

    suspend fun stop_all_of_project(project_root: String) {
        val targets = synchronized(lock) { tasks.values.filter { it.project_root == project_root } }
        stop_handles(targets)
    }

    suspend fun stop_all() {
        val targets = synchronized(lock) { tasks.values.toList() }
        stop_handles(targets)
    }

    internal fun remove(handle: plugin_task_handle) {
        synchronized(lock) {
            if (tasks.remove(handle.internal_id) == null) return
            publish_locked()
        }
    }

    internal fun clear() {
        synchronized(lock) {
            tasks.clear()
            publish_locked()
        }
    }

    private suspend fun stop_handles(targets: List<plugin_task_handle>) = withContext(Dispatchers.IO) {
        for (handle in targets) {
            if (handle.completion.isCompleted) continue
            val stop_job = scope.launch { runCatching { handle.stop_block() } }
            val finished = withTimeoutOrNull(stop_timeout_millis) {
                handle.await_finished()
                true
            }
            if (finished != true) {
                stop_job.cancelAndJoin()
                remove(handle)
                handle.force_finish()
            }
        }
    }

    private fun publish_locked() {
        _active.value = tasks.values.map { handle ->
            editor_task(
                id = handle.internal_id,
                plugin_id = handle.plugin_id,
                plugin_name = handle.plugin_name,
                title = handle.title,
                project_root = handle.project_root,
                running = true
            )
        }
    }
}

class plugin_tasks_service(
    private val plugin_id: String,
    private val plugin_name: String
) : com.jmwl.gostudio.pluginapi.Tasks {

    override suspend fun start(spec: TaskSpec): TaskHandle {
        return editor_task_store.register(spec, plugin_id, plugin_name)
    }
}
