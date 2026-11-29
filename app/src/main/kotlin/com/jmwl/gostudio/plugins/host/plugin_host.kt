package com.jmwl.gostudio.plugins.host

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.PluginEvent
import com.jmwl.gostudio.pluginapi.PluginEvents
import com.jmwl.gostudio.pluginapi.UiScope
import androidx.compose.runtime.Composable
import com.jmwl.gostudio.pluginruntime.configuration_def
import com.jmwl.gostudio.pluginruntime.dex_plugin_code_loader
import com.jmwl.gostudio.pluginruntime.plugin_code_loader
import com.jmwl.gostudio.pluginruntime.plugin_dirs
import com.jmwl.gostudio.pluginruntime.plugin_events_sink
import com.jmwl.gostudio.pluginruntime.plugin_runtime
import com.jmwl.gostudio.pluginruntime.plugin_status
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.toolchain.toolchain_contributions
import com.jmwl.gostudio.toolchain.toolchain_environment
import com.jmwl.gostudio.ui.toast.app_toast
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object plugin_host {

    private const val LOG_TAG = "plugin_host"

    @Volatile
    private var runtime_ref: plugin_runtime? = null

    @Volatile
    private var scope_ref: CoroutineScope? = null

    @Volatile
    private var data_root: File? = null

    @Volatile
    private var app_context_ref: Context? = null

    private val teardown_jobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()
    private val logged_toolchain_conflicts: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val sync_mutex = kotlinx.coroutines.sync.Mutex()

    internal var teardown_join_timeout_millis: Long = 20_000L

    internal var code_loader_factory: () -> plugin_code_loader = { dex_plugin_code_loader() }
    internal var release_dispatcher: CoroutineDispatcher = Dispatchers.IO
    internal var init_tail_probe: () -> Unit = {}

    val runtime: plugin_runtime
        get() = runtime_ref ?: throw IllegalStateException("plugin_host 未初始化")

    val scope: CoroutineScope
        get() = scope_ref ?: CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun init(context: Context) {
        if (runtime_ref != null) return
        val app = context.applicationContext
        install_runtime(
            plugins_dir = File(app.filesDir, "home/gostudio/plugins"),
            data_dir = File(app.filesDir, "home/gostudio/plugin-data"),
            cache_dir = File(app.cacheDir, "plugins"),
            app_context = app
        )
        language_registry_host.install_all()
    }

    internal fun install_runtime(plugins_dir: File, data_dir: File, cache_dir: File, app_context: Context) {
        if (runtime_ref != null) return
        val host_scope = scope_ref ?: CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scope_ref = it }
        data_root = data_dir
        app_context_ref = app_context
        toolchain_contributions.set_provider { toolchain_defs() }
        val created = plugin_runtime(
            dirs = plugin_dirs(plugins_dir, data_dir, cache_dir),
            factory = plugin_context_factory_impl(app_context, data_dir),
            sink = host_events_sink(),
            scope = host_scope,
            code_loader = code_loader_factory()
        )
        runtime_ref = created
        builtin_toolchain_contributions.register()
        plugin_event_bus.dispatcher = { event -> created.dispatch(event) }
        (app_context as? Application)?.let { foreground_activity_tracker.register(it) }
        host_scope.launch(release_dispatcher) {
            init_tail_probe()
            join_teardowns()
            sync_now()
            runCatching { builtin_code_plugins.release(app_context) }
                .onFailure { logger_manager.e(LOG_TAG, "内置代码插件释放失败: ${it.message}", it) }
            runCatching { legacy_data_migrator.run(app_context) }
                .onFailure { logger_manager.e(LOG_TAG, "旧插件数据迁移失败: ${it.message}", it) }
            join_teardowns()
            sync_now()
            refresh_toolchains()
            toolchain_status_store.publish_cached()
            plugin_toolchains_state.refresh()
            publish_app_started()
        }
    }

    private suspend fun refresh_toolchains() {
        try {
            toolchain_environment.refresh()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            logger_manager.e(LOG_TAG, "刷新工具链状态失败: ${error.message}", error)
        }
    }

    private suspend fun publish_app_started() {
        try {
            plugin_event_bus.publish(PluginEvent(PluginEvents.APP_STARTED, null, emptyMap()))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            logger_manager.e(LOG_TAG, "派发 app.started 失败: ${error.message}", error)
        }
    }

    fun sync() {
        if (runtime_ref == null) return
        scope.launch {
            join_teardowns()
            sync_now()
        }
    }

    suspend fun reload(plugin_id: String) {
        val target = runtime_ref ?: return
        join_teardowns()
        takedown(target, plugin_id, delete_data = false)
        sync()
    }

    suspend fun reload_all() {
        val target = runtime_ref ?: return
        join_teardowns()
        for (source in plugin_manager.enabled_code_plugins()) {
            takedown(target, source.id, delete_data = false)
        }
        sync()
    }

    fun withdraw(plugin_id: String) {
        runCatching { runtime_ref?.withdraw(plugin_id) }
            .onFailure { logger_manager.e(LOG_TAG, "撤下插件 $plugin_id 贡献失败: ${it.message}", it) }
    }

    fun clear_broken(plugin_id: String) {
        runCatching { runtime_ref?.clear_broken(plugin_id) }
            .onFailure { logger_manager.e(LOG_TAG, "清除插件 $plugin_id 出错标记失败: ${it.message}", it) }
    }

    fun status_of(plugin_id: String): plugin_status? =
        runtime_ref?.states?.value?.firstOrNull { it.id == plugin_id }?.status

    fun registered_template_ids(): Set<String> =
        runtime_ref?.registry?.project_templates?.value?.map { it.id }?.toSet() ?: emptySet()

    fun configuration_defs_of(plugin_id: String): List<configuration_def> =
        runtime_ref?.registry?.configurations?.value?.filter { it.owner == plugin_id } ?: emptyList()

    fun register_command_impl(owner: String, id: String, handler: suspend (CommandArgs) -> Unit) {
        runtime.register_command_impl(owner, id, handler)
    }

    fun register_view_impl(owner: String, id: String, content: @Composable (UiScope) -> Unit) {
        runtime.register_view_impl(owner, id, content)
    }

    fun register_tool_impl(owner: String, id: String, handler: suspend (String, Map<String, String>) -> String) {
        runtime.register_tool_impl(owner, id, handler)
    }

    fun register_event_subscription(owner: String, name: String, handler: suspend (PluginEvent) -> Unit) {
        runtime.register_event_subscription(owner, name, handler)
    }

    internal fun disable_async(plugin_id: String, delete_data: Boolean = false): Job? {
        val target = runtime_ref ?: return null
        val job = scope.launch {
            takedown(target, plugin_id, delete_data)
            sync()
        }
        teardown_jobs.add(job)
        job.invokeOnCompletion { teardown_jobs.remove(job) }
        return job
    }

    internal suspend fun join_teardowns() {
        val deadline = System.currentTimeMillis() + teardown_join_timeout_millis
        while (true) {
            val pending = teardown_jobs.toList()
            if (pending.isEmpty()) return
            for (job in pending) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) {
                    logger_manager.w(LOG_TAG, "等待插件收尾超过 ${teardown_join_timeout_millis}ms,不再等待剩余收尾")
                    return
                }
                val joined = withTimeoutOrNull(remaining) { job.join(); true }
                if (joined != true) {
                    logger_manager.w(LOG_TAG, "等待插件收尾超过 ${teardown_join_timeout_millis}ms,不再等待剩余收尾")
                    return
                }
            }
        }
    }

    private suspend fun takedown(target: plugin_runtime, plugin_id: String, delete_data: Boolean) {
        try {
            plugin_process_registry.stop_all_of(plugin_id)
            editor_task_store.stop_all_of(plugin_id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            logger_manager.e(LOG_TAG, "停止插件 $plugin_id 的进程与任务失败: ${error.message}", error)
        }
        unload_quietly(target, plugin_id)
        if (delete_data) {
            data_root?.let { root ->
                withContext(Dispatchers.IO) {
                    runCatching { File(root, plugin_id).deleteRecursively() }
                }
            }
            app_context_ref?.let { app ->
                withContext(Dispatchers.IO) { runCatching { plugin_secrets_store.delete(app, plugin_id) } }
            }
        }
    }

    private suspend fun sync_now() {
        val target = runtime_ref ?: return
        sync_mutex.withLock {
            try {
                target.sync(plugin_manager.enabled_code_plugins())
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                logger_manager.e(LOG_TAG, "同步插件失败: ${error.message}", error)
            }
        }
    }

    private suspend fun unload_quietly(target: plugin_runtime, plugin_id: String) {
        try {
            target.unload(plugin_id)
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            logger_manager.e(LOG_TAG, "卸载插件 $plugin_id 失败: ${error.message}", error)
        }
    }

    fun toolchain_defs(): List<toolchain_def> {
        val declared = runtime_ref?.registry?.toolchains?.value ?: return emptyList()
        val deduped = LinkedHashMap<String, toolchain_def>()
        for (def in declared) {
            val first = deduped[def.id]
            if (first == null) {
                deduped[def.id] = def
            } else if (logged_toolchain_conflicts.add(def.id)) {
                logger_manager.w(LOG_TAG, "工具链 ${def.id} 以先登记的 ${first.owner} 为准,忽略 ${def.owner} 的声明")
            }
        }
        return deduped.values.toList()
    }

    private fun host_events_sink() = object : plugin_events_sink {

        override fun on_user_error(plugin_id: String, plugin_name: String, message: String) {
            runCatching {
                logger_manager.e("plugin/$plugin_id", "插件「$plugin_name」出错: $message")
                plugin_toast("插件「$plugin_name」出错:$message")
            }
        }

        override fun on_broken(plugin_id: String, plugin_name: String, reason: String) {
            runCatching {
                logger_manager.e("plugin/$plugin_id", "插件「$plugin_name」已自动停用: $reason")
                plugin_manager.record_broken(plugin_id, reason)
                plugin_manager.set_enabled(plugin_id, false)
                plugin_toast("插件「$plugin_name」出错,已停用")
            }
        }
    }

    private fun plugin_toast(message: String) {
        Handler(Looper.getMainLooper()).post {
            val activity = foreground_activity_tracker.current_activity()
            if (activity != null) {
                app_toast.show(activity, message)
            } else {
                logger_manager.i(LOG_TAG, "toast(无前台界面): $message")
            }
        }
    }

    internal fun reset() {
        synchronized(this) {
            runtime_ref = null
            scope_ref?.cancel()
            scope_ref = null
            data_root = null
            app_context_ref = null
            teardown_jobs.clear()
            logged_toolchain_conflicts.clear()
            code_loader_factory = { dex_plugin_code_loader() }
            release_dispatcher = Dispatchers.IO
            init_tail_probe = {}
            plugin_event_bus.dispatcher = {}
            toolchain_contributions.reset()
            toolchain_status_store.reset_probed()
            reset_builtin_web_view_registration()
        }
    }
}
