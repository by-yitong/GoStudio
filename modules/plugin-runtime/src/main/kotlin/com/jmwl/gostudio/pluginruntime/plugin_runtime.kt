package com.jmwl.gostudio.pluginruntime

import androidx.compose.runtime.Composable
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.PluginEvent
import com.jmwl.gostudio.pluginapi.UiScope
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

const val builtin_owner = "builtin"

data class plugin_dirs(val plugins_dir: File, val data_dir: File, val cache_dir: File)

interface plugin_context_factory {
    fun create(loaded: loaded_plugin, scope: CoroutineScope): PluginContext
}

interface plugin_events_sink {
    fun on_user_error(plugin_id: String, plugin_name: String, message: String)
    fun on_broken(plugin_id: String, plugin_name: String, reason: String)
}

data class plugin_source(val id: String, val name: String, val version: String, val dir: File, val manifest: String)

data class loaded_plugin(val id: String, val name: String, val version: String, val dir: File, val class_loader: ClassLoader)

enum class plugin_status { DISABLED, READY, ACTIVE, BROKEN, INCOMPATIBLE }

data class plugin_state(
    val id: String, val name: String, val version: String,
    val status: plugin_status, val error: String?, val error_at: Long?
)

private class plugin_entry(
    val id: String,
    val name: String,
    var version: String,
    var source: plugin_source,
    var manifest: plugin_manifest_v2,
) {
    var status: plugin_status = plugin_status.READY
    var error: String? = null
    var error_at: Long? = null
    var loaded: loaded_plugin? = null
    var instance: GostudioPlugin? = null
    var plugin_scope: CoroutineScope? = null
    var dispatcher: ExecutorCoroutineDispatcher? = null
    val command_impls = HashMap<String, suspend (CommandArgs) -> Unit>()
    val view_impls = HashMap<String, @Composable (UiScope) -> Unit>()
    val tool_impls = HashMap<String, suspend (String, Map<String, String>) -> String>()
    val event_subscriptions = HashMap<String, MutableList<suspend (PluginEvent) -> Unit>>()
}

class plugin_runtime(
    private val dirs: plugin_dirs,
    private val factory: plugin_context_factory,
    private val sink: plugin_events_sink,
    private val scope: CoroutineScope,
    private val code_loader: plugin_code_loader = dex_plugin_code_loader(),
) {
    val registry = extension_registry()

    private val lock = Any()
    private val activation_mutex = Mutex()
    private val entries = LinkedHashMap<String, plugin_entry>()
    private val _states = MutableStateFlow<List<plugin_state>>(emptyList())
    val states: StateFlow<List<plugin_state>> get() = _states

    fun sync(sources: List<plugin_source>) {
        val removed = mutableListOf<plugin_entry>()
        synchronized(lock) {
            val incoming_ids = sources.map { it.id }.toSet()
            for (entry in entries.values.toList()) {
                if (entry.id !in incoming_ids) {
                    removed += entry
                    entries.remove(entry.id)
                }
            }
            refresh_states_locked()
        }
        for (entry in removed) {
            registry.remove(entry.id)
            if (entry.loaded != null) {
                scope.launch { takedown(entry) }
            }
        }
        for (source in sources) {
            val manifest = try {
                plugin_manifest_parser.parse(source.manifest)
            } catch (error: Throwable) {
                sync_parse_failed(source, error)
                continue
            }
            val existing = synchronized(lock) { entries[source.id] }
            val incompatible = manifest.api != null && manifest.api > PluginApi.LEVEL
            when {
                incompatible -> sync_incompatible(source, manifest, existing)
                existing == null -> sync_new(source, manifest)
                existing.version != source.version || existing.source.manifest != source.manifest -> sync_changed(source, manifest, existing)
                else -> sync_unchanged(existing)
            }
        }
    }

    suspend fun activate(plugin_id: String): loaded_plugin {
        val entry = synchronized(lock) { entries[plugin_id] }
            ?: throw IllegalArgumentException("插件 $plugin_id 没有登记")
        activation_mutex.withLock {
            synchronized(lock) { entry.loaded }?.let { return it }
            when (entry.status) {
                plugin_status.DISABLED -> throw IllegalStateException("插件 ${entry.name} 已停用")
                plugin_status.BROKEN -> throw IllegalStateException("插件 ${entry.name} 已停用(${entry.error})")
                plugin_status.INCOMPATIBLE -> throw IllegalStateException("插件 ${entry.name} 需要更新 App")
                plugin_status.ACTIVE, plugin_status.READY -> {}
            }
            try {
                val loaded = load_plugin(entry)
                synchronized(lock) {
                    entry.loaded = loaded
                    entry.status = plugin_status.ACTIVE
                    refresh_states_locked()
                }
                return loaded
            } catch (error: Throwable) {
                mark_broken(entry, error_message(error), run_on_unload = false)
                throw error
            }
        }
    }

    suspend fun invoke(owner: String, id: String, args: CommandArgs): Result<Unit> {
        if (owner == builtin_owner) {
            val handler = registry.builtin_command_handler("$builtin_owner/$id")
                ?: return Result.failure(IllegalArgumentException("内置命令不存在:$id"))
            return guarded(owner) { handler(args) }
        }
        val entry = synchronized(lock) { entries[owner] }
            ?: return Result.failure(IllegalArgumentException("插件 $owner 没有登记"))
        try {
            activate(owner)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            return Result.failure(error)
        }
        val (handler, plugin_context) = synchronized(lock) {
            entry.command_impls[id] to entry.plugin_scope?.coroutineContext
        }
        if (handler == null) {
            if (entry.manifest.commands.any { it.id == id }) {
                mark_broken(entry, "命令「$id」在清单里声明了但没有实现", run_on_unload = true)
                return Result.failure(IllegalStateException("插件「${entry.name}」的命令「$id」没有实现"))
            }
            return Result.failure(IllegalArgumentException("命令不存在:$owner/$id"))
        }
        return guarded(owner) {
            withContext(plugin_context ?: EmptyCoroutineContext) { handler(args) }
        }
    }

    suspend fun invoke_tool(owner: String, id: String, input: String, options: Map<String, String>): Result<String> {
        if (owner == builtin_owner) {
            val handler = registry.builtin_tool_handler("$builtin_owner/$id")
                ?: return Result.failure(IllegalArgumentException("内置工具不存在:$id"))
            val timeout = registry.tools.value.firstOrNull { it.owner == builtin_owner && it.id == id }
                ?.timeout_millis ?: DEFAULT_TOOL_TIMEOUT_MILLIS
            return guarded(owner) { withTimeout(timeout) { handler(input, options) } }
        }
        val entry = synchronized(lock) { entries[owner] }
            ?: return Result.failure(IllegalArgumentException("插件 $owner 没有登记"))
        try {
            activate(owner)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            return Result.failure(error)
        }
        val (handler, plugin_context) = synchronized(lock) {
            entry.tool_impls[id] to entry.plugin_scope?.coroutineContext
        }
        if (handler == null) {
            if (entry.manifest.tools.any { it.id == id }) {
                mark_broken(entry, "工具「$id」在清单里声明了但没有实现", run_on_unload = true)
                return Result.failure(IllegalStateException("插件「${entry.name}」的工具「$id」没有实现"))
            }
            return Result.failure(IllegalArgumentException("工具不存在:$owner/$id"))
        }
        val timeout = registry.tools.value.firstOrNull { it.owner == owner && it.id == id }
            ?.timeout_millis ?: DEFAULT_TOOL_TIMEOUT_MILLIS
        return guarded(owner) {
            withTimeout(timeout) {
                withContext(plugin_context ?: EmptyCoroutineContext) { handler(input, options) }
            }
        }
    }

    suspend fun resolve_view(owner: String, id: String): (@Composable (UiScope) -> Unit)? {
        if (owner == builtin_owner) return registry.builtin_view_content("$builtin_owner/$id")
        val entry = synchronized(lock) { entries[owner] } ?: return null
        try {
            activate(owner)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            return null
        }
        val content = synchronized(lock) { entry.view_impls[id] }
        if (content == null && entry.manifest.views.any { it.id == id }) {
            mark_broken(entry, "视图「$id」在清单里声明了但没有实现", run_on_unload = true)
        }
        return content
    }

    suspend fun dispatch(event: PluginEvent) {
        val lazy_ids = synchronized(lock) {
            entries.values
                .filter { it.status == plugin_status.READY && it.loaded == null && event.name in it.manifest.activation_events }
                .map { it.id }
        }
        for (plugin_id in lazy_ids) {
            try {
                activate(plugin_id)
            } catch (cancellation: CancellationException) {
                if (!currentCoroutineContext().isActive) throw cancellation
            } catch (error: Throwable) {
            }
        }
        val deliveries = synchronized(lock) {
            entries.values.mapNotNull { entry ->
                val handlers = entry.event_subscriptions[event.name]?.toList()
                if (handlers.isNullOrEmpty()) null else Triple(entry.id, entry.plugin_scope?.coroutineContext, handlers)
            }
        }
        for ((plugin_id, plugin_context, handlers) in deliveries) {
            for (handler in handlers) {
                try {
                    withContext(plugin_context ?: EmptyCoroutineContext) { handler(event) }
                } catch (timeout: TimeoutCancellationException) {
                    report_user_error(plugin_id, "事件处理超时")
                } catch (cancellation: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw cancellation
                } catch (error: Throwable) {
                    report_user_error(plugin_id, error_message(error))
                }
            }
        }
    }

    suspend fun unload(plugin_id: String) {
        val entry = synchronized(lock) { entries[plugin_id] } ?: return
        takedown(entry)
        synchronized(lock) {
            entry.status = plugin_status.DISABLED
            entry.error = null
            entry.error_at = null
            refresh_states_locked()
        }
    }

    fun on_uncaught(error: Throwable): String? {
        val loaders = synchronized(lock) {
            entries.values.mapNotNull { entry -> entry.loaded?.class_loader?.let { it to entry.id } }
        }
        if (loaders.isEmpty()) return null
        var cause: Throwable? = error
        val visited = HashSet<Throwable>()
        while (cause != null && visited.add(cause)) {
            for (frame in cause.stackTrace) {
                for ((loader, plugin_id) in loaders) {
                    val resolved = try {
                        Class.forName(frame.className, false, loader)
                    } catch (not_found: Throwable) {
                        null
                    } ?: continue
                    if (resolved.classLoader === loader) {
                        val entry = synchronized(lock) { entries[plugin_id] }
                        if (entry != null) mark_broken(entry, "未捕获异常:${error_message(error)}", run_on_unload = true)
                        return plugin_id
                    }
                }
            }
            cause = cause.cause
        }
        return null
    }

    fun is_loaded(plugin_id: String): Boolean = synchronized(lock) { entries[plugin_id]?.loaded != null }

    fun register_command_impl(owner: String, id: String, handler: suspend (CommandArgs) -> Unit) {
        synchronized(lock) {
            val entry = entries[owner] ?: throw IllegalStateException("插件 $owner 没有登记,无法注册命令")
            if (entry.manifest.commands.none { it.id == id }) {
                throw IllegalStateException("命令「$id」没有在清单里声明")
            }
            entry.command_impls[id] = handler
        }
    }

    fun register_view_impl(owner: String, id: String, content: @Composable (UiScope) -> Unit) {
        synchronized(lock) {
            val entry = entries[owner] ?: throw IllegalStateException("插件 $owner 没有登记,无法注册视图")
            if (entry.manifest.views.none { it.id == id }) {
                throw IllegalStateException("视图「$id」没有在清单里声明")
            }
            entry.view_impls[id] = content
        }
    }

    fun register_tool_impl(owner: String, id: String, handler: suspend (String, Map<String, String>) -> String) {
        synchronized(lock) {
            val entry = entries[owner] ?: throw IllegalStateException("插件 $owner 没有登记,无法注册工具")
            if (entry.manifest.tools.none { it.id == id }) {
                throw IllegalStateException("工具「$id」没有在清单里声明")
            }
            entry.tool_impls[id] = handler
        }
    }

    fun register_event_subscription(owner: String, name: String, handler: suspend (PluginEvent) -> Unit) {
        synchronized(lock) {
            val entry = entries[owner] ?: throw IllegalStateException("插件 $owner 没有登记,无法订阅事件")
            entry.event_subscriptions.getOrPut(name) { mutableListOf() }.add(handler)
        }
    }

    private fun sync_new(source: plugin_source, manifest: plugin_manifest_v2) {
        val entry = plugin_entry(source.id, source.name, source.version, source, manifest)
        synchronized(lock) {
            entries[source.id] = entry
            refresh_states_locked()
        }
        registry.publish(registry_publication_of(source, manifest))
        if (manifest.load_at_startup) launch_activation(source.id)
    }

    private fun sync_changed(source: plugin_source, manifest: plugin_manifest_v2, entry: plugin_entry) {
        if (entry.loaded == null) {
            apply_new_manifest(source, manifest, entry)
            registry.publish(registry_publication_of(source, manifest))
            if (manifest.load_at_startup) launch_activation(source.id)
        } else {
            scope.launch {
                takedown(entry)
                apply_new_manifest(source, manifest, entry)
                registry.publish(registry_publication_of(source, manifest))
                if (manifest.load_at_startup) launch_activation(source.id)
            }
        }
    }

    private fun sync_unchanged(entry: plugin_entry) {
        if (entry.status != plugin_status.BROKEN) return
        synchronized(lock) {
            entry.status = plugin_status.READY
            entry.error = null
            entry.error_at = null
            refresh_states_locked()
        }
        registry.publish(registry_publication_of(entry.source, entry.manifest))
        if (entry.manifest.load_at_startup) launch_activation(entry.id)
    }

    private fun sync_incompatible(source: plugin_source, manifest: plugin_manifest_v2, existing: plugin_entry?) {
        val entry = existing ?: plugin_entry(source.id, source.name, source.version, source, manifest)
        synchronized(lock) {
            entries[source.id] = entry
            entry.version = source.version
            entry.source = source
            entry.manifest = manifest
            entry.status = plugin_status.INCOMPATIBLE
            entry.error = null
            entry.error_at = null
            refresh_states_locked()
        }
        registry.remove(source.id)
        if (existing?.loaded != null) {
            scope.launch { takedown(entry) }
        }
    }

    private fun sync_parse_failed(source: plugin_source, error: Throwable) {
        val manifest = plugin_manifest_v2(
            id = source.id, name = source.name, version = source.version,
            description = null, author = null, category = null, min_app_version = 0,
            api = null, entry = null, load_at_startup = false,
            activation_events = emptyList(), permissions = emptyList(),
            commands = emptyList(), menus = emptyList(), views = emptyList(), tools = emptyList(),
            project_templates = emptyList(), project_kinds = emptyList(), languages = emptyList(),
            toolchains = emptyList(), configurations = emptyList(), settings_pages = emptyList(),
        )
        val entry = synchronized(lock) {
            entries.getOrPut(source.id) { plugin_entry(source.id, source.name, source.version, source, manifest) }
        }
        mark_broken(entry, "清单解析失败:${error_message(error)}", run_on_unload = true)
    }

    private fun apply_new_manifest(source: plugin_source, manifest: plugin_manifest_v2, entry: plugin_entry) {
        synchronized(lock) {
            entry.version = source.version
            entry.source = source
            entry.manifest = manifest
            entry.status = plugin_status.READY
            entry.error = null
            entry.error_at = null
            refresh_states_locked()
        }
    }

    private fun launch_activation(plugin_id: String) {
        scope.launch {
            try {
                activate(plugin_id)
            } catch (cancellation: CancellationException) {
                if (!currentCoroutineContext().isActive) throw cancellation
            } catch (error: Throwable) {
            }
        }
    }

    private suspend fun load_plugin(entry: plugin_entry): loaded_plugin {
        val entry_class = entry.manifest.entry
            ?: throw IllegalStateException("插件 ${entry.id} 缺少 entry")
        val code_file = File(entry.source.dir, "code.jar")
        val loader = try {
            code_loader.load(code_file, File(dirs.cache_dir, entry.id))
        } catch (error: Throwable) {
            throw IllegalStateException("加载 code.jar 失败:${error_message(error)}", error)
        }
        val instance = try {
            val clazz = Class.forName(entry_class, true, loader)
            clazz.getDeclaredConstructor().newInstance() as GostudioPlugin
        } catch (error: Throwable) {
            throw IllegalStateException("入口类加载失败:$entry_class(${error_message(error)})", error)
        }
        val dispatcher = Executors.newSingleThreadExecutor { task -> Thread(task, "plugin-${entry.id}") }
            .asCoroutineDispatcher()
        val plugin_scope = CoroutineScope(SupervisorJob() + dispatcher)
        val loaded = loaded_plugin(entry.id, entry.name, entry.version, entry.source.dir, loader)
        synchronized(lock) {
            entry.instance = instance
            entry.plugin_scope = plugin_scope
            entry.dispatcher = dispatcher
        }
        val context = factory.create(loaded, plugin_scope)
        var failure: Throwable? = null
        val job = plugin_scope.launch {
            try {
                instance.onLoad(context)
            } catch (cancellation: CancellationException) {
                if (!currentCoroutineContext().isActive) failure = cancellation else throw cancellation
            } catch (error: Throwable) {
                failure = error
            }
        }
        job.join()
        failure?.let { error -> throw IllegalStateException("onLoad:${error_message(error)}", error) }
        return loaded
    }

    private suspend fun takedown(entry: plugin_entry) {
        val (instance, dispatcher) = synchronized(lock) {
            val instance = entry.instance
            val dispatcher = entry.dispatcher
            entry.instance = null
            entry.loaded = null
            entry.plugin_scope?.cancel()
            entry.plugin_scope = null
            entry.dispatcher = null
            entry.command_impls.clear()
            entry.view_impls.clear()
            entry.tool_impls.clear()
            entry.event_subscriptions.clear()
            instance to dispatcher
        }
        registry.remove(entry.id)
        if (instance != null) {
            try {
                withTimeoutOrNull(UNLOAD_TIMEOUT_MILLIS) { instance.onUnload() }
            } catch (cancellation: CancellationException) {
                if (!currentCoroutineContext().isActive) throw cancellation
            }
        }
        dispatcher?.close()
    }

    private fun mark_broken(entry: plugin_entry, reason: String, run_on_unload: Boolean) {
        val (instance, dispatcher) = synchronized(lock) {
            val instance = entry.instance
            val dispatcher = entry.dispatcher
            entry.instance = null
            entry.loaded = null
            entry.plugin_scope?.cancel()
            entry.plugin_scope = null
            entry.dispatcher = null
            entry.command_impls.clear()
            entry.view_impls.clear()
            entry.tool_impls.clear()
            entry.event_subscriptions.clear()
            entry.status = plugin_status.BROKEN
            entry.error = reason
            entry.error_at = System.currentTimeMillis()
            refresh_states_locked()
            instance to dispatcher
        }
        registry.remove(entry.id)
        sink.on_broken(entry.id, entry.name, reason)
        if (instance != null && run_on_unload) {
            scope.launch {
                try {
                    withTimeoutOrNull(UNLOAD_TIMEOUT_MILLIS) { instance.onUnload() }
                } catch (cancellation: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw cancellation
                }
                dispatcher?.close()
            }
        } else {
            dispatcher?.close()
        }
    }

    private suspend fun <T> guarded(owner: String, block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (timeout: TimeoutCancellationException) {
        report_user_error(owner, "处理超时")
        Result.failure(timeout)
    } catch (cancellation: CancellationException) {
        if (currentCoroutineContext().isActive) {
            report_user_error(owner, "插件作用域已取消")
            Result.failure(cancellation)
        } else {
            throw cancellation
        }
    } catch (error: Throwable) {
        report_user_error(owner, error_message(error))
        Result.failure(error)
    }

    private fun report_user_error(plugin_id: String, message: String) {
        sink.on_user_error(plugin_id, display_name(plugin_id), message)
    }

    private fun display_name(plugin_id: String): String =
        synchronized(lock) { entries[plugin_id]?.name } ?: plugin_id

    private fun refresh_states_locked() {
        _states.value = entries.values.map { entry ->
            plugin_state(entry.id, entry.name, entry.version, entry.status, entry.error, entry.error_at)
        }
    }

    private companion object {
        const val DEFAULT_TOOL_TIMEOUT_MILLIS = 60000L
        const val UNLOAD_TIMEOUT_MILLIS = 5000L
    }
}

private fun error_message(error: Throwable): String = error.message ?: error::class.java.simpleName
