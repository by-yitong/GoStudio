package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.pluginapi.OutputSink
import com.jmwl.gostudio.pluginapi.TaskHandle
import com.jmwl.gostudio.pluginapi.TaskSpec
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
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
    internal val caller_context: CoroutineContext,
    internal val stop_block: suspend () -> Unit,
    private val sink: OutputSink,
    private val on_finished: (plugin_task_handle) -> Unit
) : TaskHandle {

    internal var internal_id: Long = 0
    internal val stop_started = java.util.concurrent.atomic.AtomicBoolean(false)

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

    internal var stop_timeout_millis: Long = 10_000L

    internal val default_stop_launcher: (caller_context: CoroutineContext, handle: plugin_task_handle) -> Job? =
        { caller_context, handle ->
            fun log_safely(message: String) {
                runCatching { logger_manager.e("plugin/${handle.plugin_id}", message) }
            }
            val job = runCatching {
                CoroutineScope(SupervisorJob() + caller_context).launch {
                    try {
                        handle.stop_block()
                    } catch (error: Throwable) {
                        if (error !is CancellationException) {
                            log_safely("任务停止回调出错: ${error.message ?: error::class.java.simpleName}")
                        }
                    }
                }
            }.getOrElse { error ->
                log_safely("任务停止回调无法启动: ${error.message ?: error::class.java.simpleName}")
                null
            }
            if (job != null && job.isCancelled) {
                log_safely("任务停止回调无法启动: 插件调度器已拒绝任务")
                null
            } else {
                job
            }
        }

    internal var stop_launcher: (caller_context: CoroutineContext, handle: plugin_task_handle) -> Job? = default_stop_launcher

    private val lock = Any()
    private val tasks = LinkedHashMap<Long, plugin_task_handle>()
    private val _active = MutableStateFlow<List<editor_task>>(emptyList())
    val active: StateFlow<List<editor_task>> = _active
    private val _started = MutableSharedFlow<editor_task>(extraBufferCapacity = 32)
    val started: SharedFlow<editor_task> = _started

    private var next_id: Long = 1

    suspend fun register(spec: TaskSpec, plugin_id: String, plugin_name: String): plugin_task_handle {
        val handle = plugin_task_handle(
            plugin_id = plugin_id,
            plugin_name = plugin_name,
            title = spec.title,
            project_root = spec.project?.root?.absolutePath,
            caller_context = coroutineContext.minusKey(Job),
            stop_block = spec.stop,
            sink = plugin_output_channels.task_sink(plugin_id, plugin_name),
            on_finished = { finished -> remove(finished) }
        )
        val snapshot = synchronized(lock) {
            handle.internal_id = next_id
            next_id += 1
            tasks[handle.internal_id] = handle
            publish_locked()
            snapshot_of(handle)
        }
        _started.tryEmit(snapshot)
        coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                remove(handle)
                handle.force_finish()
            }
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
        val pending = targets
            .filter { !it.completion.isCompleted && it.stop_started.compareAndSet(false, true) }
        if (pending.isEmpty()) return@withContext
        val jobs = pending.associateWith { handle -> stop_launcher(handle.caller_context, handle) }
        for ((handle, job) in jobs) {
            if (job == null) {
                logger_manager.w(
                    "plugin/${handle.plugin_id}",
                    "任务「${handle.title}」的插件作用域已不可用,直接强制结束"
                )
                remove(handle)
                handle.force_finish()
            }
        }
        val startable = jobs.filterValues { it != null }
        if (startable.isEmpty()) return@withContext
        val finished_in_time = withTimeoutOrNull(stop_timeout_millis) {
            for ((handle, _) in startable) {
                handle.await_finished()
            }
            true
        }
        if (finished_in_time == true) return@withContext
        for ((handle, job) in startable) {
            if (job != null) {
                job.cancel()
                withTimeoutOrNull(1_000) { job.join() }
            }
            if (!handle.completion.isCompleted) {
                logger_manager.w("plugin/${handle.plugin_id}", "任务「${handle.title}」停止超时,强制结束")
                remove(handle)
                handle.force_finish()
            }
        }
    }

    private fun publish_locked() {
        _active.value = tasks.values.map { handle -> snapshot_of(handle) }
    }

    /** 把任务句柄转成对外的运行中任务快照。 */
    private fun snapshot_of(handle: plugin_task_handle) = editor_task(
        id = handle.internal_id,
        plugin_id = handle.plugin_id,
        plugin_name = handle.plugin_name,
        title = handle.title,
        project_root = handle.project_root,
        running = true
    )
}

class plugin_tasks_service(
    private val plugin_id: String,
    private val plugin_name: String
) : com.jmwl.gostudio.pluginapi.Tasks {

    override suspend fun start(spec: TaskSpec): TaskHandle {
        return editor_task_store.register(spec, plugin_id, plugin_name)
    }
}
