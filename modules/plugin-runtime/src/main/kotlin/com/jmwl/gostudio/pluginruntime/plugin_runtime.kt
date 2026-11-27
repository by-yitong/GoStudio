package com.jmwl.gostudio.pluginruntime

import androidx.compose.runtime.Composable
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.PluginEvent
import com.jmwl.gostudio.pluginapi.UiScope
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

private class captured_plugin(val instance: GostudioPlugin?, val dispatcher: ExecutorCoroutineDispatcher?, val plugin_thread: Thread?)

private class plugin_entry(
    val id: String,
    var name: String,
    var version: String,
    var source: plugin_source,
    var manifest: plugin_manifest_v2,
) {
    val activation_lock = Mutex()
    var status: plugin_status = plugin_status.READY
    var error: String? = null
    var error_at: Long? = null
    var loaded: loaded_plugin? = null
    var instance: GostudioPlugin? = null
    var plugin_scope: CoroutineScope? = null
    var dispatcher: ExecutorCoroutineDispatcher? = null
    var plugin_thread: Thread? = null
    var on_load_started = false
    var last_teardown: Job? = null
    val command_impls = HashMap<String, suspend (CommandArgs) -> Unit>()
    val view_impls = HashMap<String, @Composable (UiScope) -> Unit>()
    val tool_impls = HashMap<String, suspend (String, Map<String, String>) -> String>()
    val event_subscriptions = HashMap<String, MutableList<suspend (PluginEvent) -> Unit>>()
    val handler_mutex = Mutex()
}

class plugin_runtime(
    private val dirs: plugin_dirs,
    private val factory: plugin_context_factory,
    private val sink: plugin_events_sink,
    private val scope: CoroutineScope,
    private val code_loader: plugin_code_loader = dex_plugin_code_loader(),
) {
    val registry = extension_registry()

    internal var on_load_timeout_millis: Long = ON_LOAD_TIMEOUT_MILLIS
    internal var dispatch_timeout_millis: Long = EVENT_TIMEOUT_MILLIS
    internal var unload_timeout_millis: Long = UNLOAD_TIMEOUT_MILLIS
    internal var invoke_pause_hook: (() -> Unit)? = null

    private val lock = Any()
    private val sync_lock = Any()
    private val entries = LinkedHashMap<String, plugin_entry>()
    private val _states = MutableStateFlow<List<plugin_state>>(emptyList())
    val states: StateFlow<List<plugin_state>> get() = _states

    fun sync(sources: List<plugin_source>) {
        synchronized(sync_lock) {
            sync_locked(sources)
        }
    }

    private fun sync_locked(sources: List<plugin_source>) {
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
            unload_in_background(entry)
        }
        val parse_failures = mutableListOf<Pair<plugin_source, String>>()
        val parsed = LinkedHashMap<String, Pair<plugin_source, plugin_manifest_v2>>()
        val all_template_ids = registry.project_templates.value.map { it.id }.toMutableSet()
        for (source in sources) {
            val frozen = synchronized(lock) { entries[source.id]?.status == plugin_status.BROKEN }
            if (frozen) continue
            val manifest = try {
                plugin_manifest_parser.parse(source.manifest)
            } catch (error: Throwable) {
                parse_failures += source to "清单解析失败:${error_message(error)}"
                continue
            }
            if (manifest.id != source.id) {
                sync_invalid(source, placeholder_manifest(source), "清单 id「${manifest.id}」与插件 id「${source.id}」不一致")
                continue
            }
            parsed[source.id] = source to manifest
            all_template_ids += manifest.project_templates.map { it.id }
        }
        for ((source, reason) in parse_failures) {
            sync_invalid(source, placeholder_manifest(source), reason)
        }
        for ((source, manifest) in parsed.values) {
            if (manifest.api != null && manifest.api > PluginApi.LEVEL) {
                sync_incompatible(source, manifest, synchronized(lock) { entries[source.id] })
                continue
            }
            val reasons = plugin_manifest_validator.validate(manifest, all_template_ids)
            if (reasons.isNotEmpty()) {
                sync_invalid(source, placeholder_manifest(source), "清单校验失败:" + reasons.joinToString(";"))
                continue
            }
            val existing = synchronized(lock) { entries[source.id] }
            when {
                existing == null -> sync_new(source, manifest)
                existing.version != source.version || existing.source.manifest != source.manifest -> sync_changed(source, manifest, existing)
                existing.status == plugin_status.DISABLED -> sync_revived(source, manifest, existing)
                else -> {}
            }
        }
    }

    suspend fun activate(plugin_id: String): loaded_plugin {
        val entry = synchronized(lock) { entries[plugin_id] }
            ?: throw IllegalArgumentException("插件 $plugin_id 没有登记")
        entry.activation_lock.withLock {
            synchronized(lock) { entry.loaded }?.let { return it }
            val pending_teardown = synchronized(lock) { entry.last_teardown }
            if (pending_teardown != null) {
                withTimeoutOrNull(unload_timeout_millis) { pending_teardown.join() }
            }
            when (val status = synchronized(lock) { entry.status }) {
                plugin_status.DISABLED -> throw IllegalStateException("插件 ${entry.name} 已停用")
                plugin_status.BROKEN -> throw IllegalStateException("插件 ${entry.name} 已停用(${entry.error})")
                plugin_status.INCOMPATIBLE -> throw IllegalStateException("插件 ${entry.name} 需要更新 App")
                plugin_status.ACTIVE, plugin_status.READY -> {}
            }
            val source_snapshot = synchronized(lock) { entry.source }
            val loaded = try {
                load_plugin(entry, source_snapshot)
            } catch (cancellation: CancellationException) {
                discard_loaded(entry)
                throw cancellation
            } catch (error: Throwable) {
                if (activation_still_valid(entry, source_snapshot)) {
                    mark_broken(entry, error_message(error), run_on_unload = false)
                } else {
                    discard_loaded(entry)
                }
                throw error
            }
            var rejected = false
            synchronized(lock) {
                if (activation_still_valid_locked(entry, source_snapshot)) {
                    entry.loaded = loaded
                    entry.status = plugin_status.ACTIVE
                    refresh_states_locked()
                } else {
                    rejected = true
                }
            }
            if (rejected) {
                discard_loaded(entry)
                throw IllegalStateException("插件 ${entry.name} 在激活期间被移除、停用或更新")
            }
            return loaded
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
            if (!currentCoroutineContext().isActive) throw cancellation
            return Result.failure(cancellation)
        } catch (error: Throwable) {
            return Result.failure(error)
        }
        val handler_snapshot = synchronized(lock) {
            if (!entry_usable_locked(owner, entry)) null
            else Triple(entry.command_impls[id], entry.plugin_scope, entry.manifest.commands.any { it.id == id })
        }
        if (handler_snapshot == null) {
            return Result.failure(IllegalStateException("插件 ${entry.name} 不可用"))
        }
        val (handler, plugin_scope_snapshot, declared) = handler_snapshot
        invoke_pause_hook?.invoke()
        if (handler == null) {
            if (declared) {
                mark_broken(entry, "命令「$id」在清单里声明了但没有实现", run_on_unload = true)
                return Result.failure(IllegalStateException("插件「${entry.name}」的命令「$id」没有实现"))
            }
            return Result.failure(IllegalArgumentException("命令不存在:$owner/$id"))
        }
        val plugin_scope = plugin_scope_snapshot ?: return Result.failure(IllegalStateException("插件作用域不存在"))
        return guarded(owner) {
            run_handler_in_scope(entry, plugin_scope, null) { handler(args) }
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
            if (!currentCoroutineContext().isActive) throw cancellation
            return Result.failure(cancellation)
        } catch (error: Throwable) {
            return Result.failure(error)
        }
        val handler_snapshot = synchronized(lock) {
            if (!entry_usable_locked(owner, entry)) null
            else Triple(entry.tool_impls[id], entry.plugin_scope, entry.manifest.tools.any { it.id == id })
        }
        if (handler_snapshot == null) {
            return Result.failure(IllegalStateException("插件 ${entry.name} 不可用"))
        }
        val (handler, plugin_scope_snapshot, declared) = handler_snapshot
        if (handler == null) {
            if (declared) {
                mark_broken(entry, "工具「$id」在清单里声明了但没有实现", run_on_unload = true)
                return Result.failure(IllegalStateException("插件「${entry.name}」的工具「$id」没有实现"))
            }
            return Result.failure(IllegalArgumentException("工具不存在:$owner/$id"))
        }
        val plugin_scope = plugin_scope_snapshot ?: return Result.failure(IllegalStateException("插件作用域不存在"))
        val timeout = registry.tools.value.firstOrNull { it.owner == owner && it.id == id }
            ?.timeout_millis ?: DEFAULT_TOOL_TIMEOUT_MILLIS
        return guarded(owner) {
            run_handler_in_scope(entry, plugin_scope, timeout) { handler(input, options) }
        }
    }

    suspend fun resolve_view(owner: String, id: String): (@Composable (UiScope) -> Unit)? {
        if (owner == builtin_owner) return registry.builtin_view_content("$builtin_owner/$id")
        val entry = synchronized(lock) { entries[owner] } ?: return null
        try {
            activate(owner)
        } catch (cancellation: CancellationException) {
            if (!currentCoroutineContext().isActive) throw cancellation
            return null
        } catch (error: Throwable) {
            return null
        }
        val (content, declared) = synchronized(lock) {
            if (!entry_usable_locked(owner, entry)) null to false
            else entry.view_impls[id] to entry.manifest.views.any { it.id == id }
        }
        if (content == null) {
            if (declared) {
                mark_broken(entry, "视图「$id」在清单里声明了但没有实现", run_on_unload = true)
            }
            return null
        }
        return content
    }

    suspend fun dispatch(event: PluginEvent) {
        val targets = synchronized(lock) {
            entries.values.mapNotNull { entry ->
                val handlers = entry.event_subscriptions[event.name]?.toList().orEmpty()
                val lazy = entry.status == plugin_status.READY && entry.loaded == null &&
                    event.name in entry.manifest.activation_events
                if (!lazy && handlers.isEmpty()) null else Triple(entry, lazy, handlers)
            }
        }
        coroutineScope {
            for ((entry, needs_activation, handlers) in targets) {
                launch {
                    var plugin_scope = synchronized(lock) { entry.plugin_scope }
                    if (needs_activation) {
                        try {
                            activate(entry.id)
                        } catch (cancellation: CancellationException) {
                            if (!currentCoroutineContext().isActive) throw cancellation
                            return@launch
                        } catch (error: Throwable) {
                            return@launch
                        }
                        plugin_scope = synchronized(lock) { entry.plugin_scope } ?: return@launch
                    }
                    val current_handlers = if (needs_activation) {
                        synchronized(lock) { entry.event_subscriptions[event.name]?.toList().orEmpty() }
                    } else {
                        handlers
                    }
                    val scope = plugin_scope ?: return@launch
                    for (handler in current_handlers) {
                        try {
                            run_handler_in_scope(entry, scope, dispatch_timeout_millis) { handler(event) }
                        } catch (timeout: TimeoutCancellationException) {
                            report_user_error(entry.id, "事件处理超时")
                        } catch (cancellation: CancellationException) {
                            if (!currentCoroutineContext().isActive) throw cancellation
                        } catch (error: Throwable) {
                            report_user_error(entry.id, error_message(error))
                        }
                    }
                }
            }
        }
    }

    suspend fun unload(plugin_id: String) {
        val entry = synchronized(lock) { entries[plugin_id] } ?: return
        val captured = capture_and_clear(entry)
        synchronized(lock) {
            if (entry.status != plugin_status.BROKEN && entry.status != plugin_status.INCOMPATIBLE) {
                entry.status = plugin_status.DISABLED
                entry.error = null
                entry.error_at = null
            }
            refresh_states_locked()
        }
        registry.remove(entry.id)
        entry.last_teardown = takedown_captured(entry.id, entry.name, captured)
    }

    fun on_uncaught(error: Throwable): String? {
        val loaders = synchronized(lock) {
            entries.values.mapNotNull { entry -> entry.loaded?.class_loader?.let { it to entry.id } }
        }
        if (loaders.isEmpty()) return null
        val chain = linked_chain_of(error)
        for (require_unique_owner in booleanArrayOf(true, false)) {
            for (throwable in chain) {
                for (frame in throwable.stackTrace) {
                    val owners = frame_owners_of(frame, loaders)
                    if (owners.size == 1 || (owners.isNotEmpty() && !require_unique_owner)) {
                        val plugin_id = owners.first()
                        val entry = synchronized(lock) { entries[plugin_id] }
                        if (entry != null) mark_broken(entry, "未捕获异常:${error_message(error)}", run_on_unload = true)
                        return plugin_id
                    }
                }
            }
        }
        return null
    }

    private fun linked_chain_of(error: Throwable): List<Throwable> {
        val chain = mutableListOf<Throwable>()
        val visited = HashSet<Throwable>()
        val queue = ArrayDeque<Throwable>()
        queue.addLast(error)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            chain.add(current)
            current.cause?.let { queue.addLast(it) }
            for (suppressed in current.suppressed) queue.addLast(suppressed)
        }
        return chain
    }

    private fun frame_owners_of(frame: StackTraceElement, loaders: List<Pair<ClassLoader, String>>): List<String> =
        loaders.mapNotNull { (loader, plugin_id) ->
            val resolved = try {
                Class.forName(frame.className, false, loader)
            } catch (not_found: Throwable) {
                null
            } ?: return@mapNotNull null
            if (resolved.classLoader === loader) plugin_id else null
        }

    fun is_loaded(plugin_id: String): Boolean = synchronized(lock) { entries[plugin_id]?.loaded != null }

    fun withdraw(plugin_id: String) {
        val entry = synchronized(lock) { entries[plugin_id] } ?: return
        registry.remove(entry.id)
    }

    fun clear_broken(plugin_id: String) {
        val entry = synchronized(lock) { entries[plugin_id] } ?: return
        var restore = false
        synchronized(lock) {
            if (entry.status == plugin_status.BROKEN) {
                entry.status = plugin_status.READY
                entry.error = null
                entry.error_at = null
                refresh_states_locked()
                restore = true
            }
        }
        if (restore) {
            registry.publish(registry_publication_of(entry.source, entry.manifest))
            if (entry.manifest.load_at_startup) launch_activation(entry.id)
        }
    }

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
        val captured = capture_and_clear(entry)
        apply_new_manifest(source, manifest, entry)
        registry.publish(registry_publication_of(source, manifest))
        val teardown = unload_in_background(entry, captured)
        entry.last_teardown = teardown
        if (manifest.load_at_startup) launch_activation(source.id, teardown)
    }

    private fun sync_revived(source: plugin_source, manifest: plugin_manifest_v2, entry: plugin_entry) {
        apply_new_manifest(source, manifest, entry)
        registry.publish(registry_publication_of(source, manifest))
        if (manifest.load_at_startup) launch_activation(source.id)
    }

    private fun sync_incompatible(source: plugin_source, manifest: plugin_manifest_v2, existing: plugin_entry?) {
        val entry = existing ?: plugin_entry(source.id, source.name, source.version, source, manifest)
        if (existing == null) {
            synchronized(lock) {
                entries[entry.id] = entry
                refresh_states_locked()
            }
        }
        val captured = capture_and_clear(entry)
        synchronized(lock) {
            entry.name = source.name
            entry.version = source.version
            entry.source = source
            entry.manifest = manifest
            entry.status = plugin_status.INCOMPATIBLE
            entry.error = null
            entry.error_at = null
            refresh_states_locked()
        }
        registry.remove(source.id)
        entry.last_teardown = unload_in_background(entry, captured)
    }

    private fun sync_invalid(source: plugin_source, manifest: plugin_manifest_v2, reason: String) {
        val entry = synchronized(lock) {
            entries.getOrPut(source.id) { plugin_entry(source.id, source.name, source.version, source, manifest) }
        }
        synchronized(lock) {
            if (entry.status == plugin_status.BROKEN) return
            entry.name = source.name
            entry.version = source.version
            entry.source = source
            entry.manifest = manifest
            refresh_states_locked()
        }
        mark_broken(entry, reason, run_on_unload = true)
    }

    private fun placeholder_manifest(source: plugin_source): plugin_manifest_v2 = plugin_manifest_v2(
        id = source.id, name = source.name, version = source.version,
        description = null, author = null, category = null, min_app_version = 0,
        api = null, entry = null, load_at_startup = false,
        activation_events = emptyList(), permissions = emptyList(),
        commands = emptyList(), menus = emptyList(), views = emptyList(), tools = emptyList(),
        project_templates = emptyList(), project_kinds = emptyList(), languages = emptyList(),
        toolchains = emptyList(), configurations = emptyList(), settings_pages = emptyList(),
    )

    private fun apply_new_manifest(source: plugin_source, manifest: plugin_manifest_v2, entry: plugin_entry) {
        synchronized(lock) {
            entry.name = source.name
            entry.version = source.version
            entry.source = source
            entry.manifest = manifest
            entry.status = plugin_status.READY
            entry.error = null
            entry.error_at = null
            refresh_states_locked()
        }
    }

    private fun unload_in_background(entry: plugin_entry) {
        entry.last_teardown = unload_in_background(entry, capture_and_clear(entry))
    }

    private fun unload_in_background(entry: plugin_entry, captured: captured_plugin): Job? {
        if (captured.instance == null && captured.dispatcher == null) return null
        return scope.launch {
            try {
                takedown_captured(entry.id, entry.name, captured)
            } catch (cancellation: CancellationException) {
                if (!currentCoroutineContext().isActive) throw cancellation
            } catch (error: Throwable) {
            }
        }
    }

    private fun launch_activation(plugin_id: String, after: Job? = null) {
        scope.launch {
            try {
                after?.join()
                activate(plugin_id)
            } catch (cancellation: CancellationException) {
                if (!currentCoroutineContext().isActive) throw cancellation
            } catch (error: Throwable) {
            }
        }
    }

    private suspend fun load_plugin(entry: plugin_entry, source_snapshot: plugin_source): loaded_plugin {
        val entry_class = entry.manifest.entry
            ?: throw IllegalStateException("插件 ${entry.id} 缺少 entry")
        val code_file = File(entry.source.dir, "code.jar")
        val cache_dir = File(dirs.cache_dir, entry.id)
        val (loader, instance) = withContext(Dispatchers.IO) {
            val class_loader = try {
                code_loader.load(code_file, cache_dir)
            } catch (error: Throwable) {
                throw IllegalStateException("加载 code.jar 失败:${error_message(error)}", error)
            }
            val plugin_instance = try {
                val clazz = Class.forName(entry_class, true, class_loader)
                clazz.getDeclaredConstructor().newInstance() as GostudioPlugin
            } catch (error: Throwable) {
                throw IllegalStateException("入口类加载失败:$entry_class(${error_message(error)})", error)
            }
            class_loader to plugin_instance
        }
        val plugin_thread = AtomicReference<Thread?>(null)
        val executor = ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS,
            LinkedBlockingQueue(),
        ) { task -> Thread(task, "plugin-${entry.id}").also { plugin_thread.set(it) } }
        executor.prestartCoreThread()
        val dispatcher = executor.asCoroutineDispatcher()
        val plugin_scope = CoroutineScope(SupervisorJob() + dispatcher)
        val loaded = loaded_plugin(entry.id, entry.name, entry.version, entry.source.dir, loader)
        synchronized(lock) {
            entry.instance = instance
            entry.plugin_scope = plugin_scope
            entry.dispatcher = dispatcher
            entry.plugin_thread = plugin_thread.get()
        }
        if (!activation_still_valid(entry, source_snapshot)) {
            throw IllegalStateException("插件 ${entry.name} 在激活期间被移除、停用或更新")
        }
        synchronized(lock) { entry.on_load_started = true }
        val context = factory.create(loaded, plugin_scope)
        var failure: Throwable? = null
        val job = plugin_scope.launch {
            try {
                instance.onLoad(context)
            } catch (cancellation: CancellationException) {
                failure = cancellation
            } catch (error: Throwable) {
                failure = error
            }
        }
        val completed = withTimeoutOrNull(on_load_timeout_millis) { job.join(); true }
        if (completed != true) {
            throw IllegalStateException("onLoad 超时(${on_load_timeout_millis} 毫秒)")
        }
        failure?.let { error ->
            if (error is CancellationException && !plugin_scope.coroutineContext.isActive) throw error
            throw IllegalStateException("onLoad:${error_message(error)}", error)
        }
        return loaded
    }

    private fun capture_and_clear(entry: plugin_entry): captured_plugin {
        val result = synchronized(lock) {
            val captured = captured_plugin(entry.instance, entry.dispatcher, entry.plugin_thread)
            entry.instance = null
            entry.loaded = null
            entry.plugin_scope?.cancel()
            entry.plugin_scope = null
            entry.dispatcher = null
            entry.plugin_thread = null
            entry.on_load_started = false
            entry.command_impls.clear()
            entry.view_impls.clear()
            entry.tool_impls.clear()
            entry.event_subscriptions.clear()
            captured
        }
        return result
    }

    private suspend fun takedown_captured(plugin_id: String, plugin_name: String, captured: captured_plugin): Job? {
        val dispatcher = captured.dispatcher
        val instance = captured.instance ?: run {
            dispatcher?.close()
            return null
        }
        val abandoned = AtomicBoolean(false)
        val unload_job = scope.launch {
            try {
                withContext(dispatcher ?: EmptyCoroutineContext) {
                    instance.onUnload()
                }
            } catch (cancellation: CancellationException) {
                if (!currentCoroutineContext().isActive) throw cancellation
            } catch (error: Throwable) {
                if (!abandoned.get()) {
                    sink.on_user_error(plugin_id, plugin_name, "onUnload 出错:${error_message(error)}")
                }
            } finally {
                dispatcher?.close()
            }
        }
        try {
            val finished = withTimeoutOrNull(unload_timeout_millis) { unload_job.join(); true }
            if (finished != true) {
                abandoned.set(true)
                unload_job.cancel()
                captured.plugin_thread?.interrupt()
                sink.on_user_error(plugin_id, plugin_name, "onUnload 超过 ${unload_timeout_millis} 毫秒未完成,已放弃等待")
            }
        } catch (cancellation: CancellationException) {
            if (!currentCoroutineContext().isActive) throw cancellation
        }
        return unload_job
    }

    private suspend fun discard_loaded(entry: plugin_entry) {
        val captured = synchronized(lock) {
            val captured = captured_plugin(entry.instance, entry.dispatcher, entry.plugin_thread)
            entry.instance = null
            entry.loaded = null
            entry.plugin_scope?.cancel()
            entry.plugin_scope = null
            entry.dispatcher = null
            entry.plugin_thread = null
            val started = entry.on_load_started
            entry.on_load_started = false
            entry.command_impls.clear()
            entry.view_impls.clear()
            entry.tool_impls.clear()
            entry.event_subscriptions.clear()
            captured to started
        }
        if (captured.first.instance != null && captured.second) {
            entry.last_teardown = takedown_captured(entry.id, entry.name, captured.first)
        } else {
            captured.first.dispatcher?.close()
        }
    }

    private fun activation_still_valid(entry: plugin_entry, source_snapshot: plugin_source): Boolean =
        synchronized(lock) { activation_still_valid_locked(entry, source_snapshot) }

    private fun activation_still_valid_locked(entry: plugin_entry, source_snapshot: plugin_source): Boolean =
        entries[entry.id] === entry && entry.source === source_snapshot && entry.status == plugin_status.READY

    private fun mark_broken(entry: plugin_entry, reason: String, run_on_unload: Boolean) {
        synchronized(lock) {
            if (entry.status == plugin_status.BROKEN) return
            entry.status = plugin_status.BROKEN
            entry.error = reason
            entry.error_at = System.currentTimeMillis()
            refresh_states_locked()
        }
        val captured = capture_and_clear(entry)
        registry.remove(entry.id)
        sink.on_broken(entry.id, entry.name, reason)
        if (run_on_unload && captured.instance != null) {
            entry.last_teardown = unload_in_background(entry, captured)
        } else {
            captured.dispatcher?.close()
        }
    }

    private fun entry_usable_locked(owner: String, entry: plugin_entry): Boolean =
        entries[owner] === entry && entry.status == plugin_status.ACTIVE && entry.loaded != null

    private class handler_outcome<T> {
        var result: T? = null
        var failure: Throwable? = null
        var completed = false
    }

    private suspend fun <T> run_handler_in_scope(
        entry: plugin_entry,
        plugin_scope: CoroutineScope,
        timeout_millis: Long?,
        block: suspend () -> T,
    ): T {
        val outcome = handler_outcome<T>()
        plugin_scope.coroutineContext.ensureActive()
        val job = plugin_scope.launch {
            try {
                entry.handler_mutex.withLock {
                    outcome.result = block()
                    outcome.completed = true
                }
            } catch (cancellation: CancellationException) {
                outcome.failure = cancellation
            } catch (error: Throwable) {
                outcome.failure = error
            }
        }
        try {
            if (timeout_millis == null) {
                job.join()
            } else {
                withTimeout(timeout_millis) { job.join() }
            }
        } catch (error: Throwable) {
            job.cancel()
            throw error
        }
        outcome.failure?.let { failure -> throw failure }
        if (!outcome.completed) throw CancellationException("插件作用域已取消")
        @Suppress("UNCHECKED_CAST")
        return outcome.result as T
    }

    private suspend fun <T> guarded(owner: String, block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (timeout: TimeoutCancellationException) {
        report_user_error(owner, "处理超时")
        Result.failure(IllegalStateException("处理超时"))
    } catch (cancellation: CancellationException) {
        if (currentCoroutineContext().isActive) {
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

    private fun display_name(plugin_id: String): String {
        if (plugin_id == builtin_owner) return BUILTIN_DISPLAY_NAME
        return synchronized(lock) { entries[plugin_id]?.name } ?: plugin_id
    }

    private fun refresh_states_locked() {
        _states.value = entries.values.map { entry ->
            plugin_state(entry.id, entry.name, entry.version, entry.status, entry.error, entry.error_at)
        }
    }

    private companion object {
        const val DEFAULT_TOOL_TIMEOUT_MILLIS = 60000L
        const val ON_LOAD_TIMEOUT_MILLIS = 30000L
        const val EVENT_TIMEOUT_MILLIS = 30000L
        const val UNLOAD_TIMEOUT_MILLIS = 5000L
        const val BUILTIN_DISPLAY_NAME = "内置功能"
    }
}

private fun error_message(error: Throwable): String = error.message ?: error::class.java.simpleName
