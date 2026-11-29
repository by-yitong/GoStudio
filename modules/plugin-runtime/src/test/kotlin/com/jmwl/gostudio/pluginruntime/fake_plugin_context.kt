package com.jmwl.gostudio.pluginruntime

import androidx.compose.runtime.Composable
import com.jmwl.gostudio.pluginapi.Clipboard
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.Commands
import com.jmwl.gostudio.pluginapi.Editor
import com.jmwl.gostudio.pluginapi.Events
import com.jmwl.gostudio.pluginapi.HostInfo
import com.jmwl.gostudio.pluginapi.Output
import com.jmwl.gostudio.pluginapi.Peers
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.PluginEvent
import com.jmwl.gostudio.pluginapi.PluginLogger
import com.jmwl.gostudio.pluginapi.PluginSelf
import com.jmwl.gostudio.pluginapi.Processes
import com.jmwl.gostudio.pluginapi.Secrets
import com.jmwl.gostudio.pluginapi.Settings
import com.jmwl.gostudio.pluginapi.Storage
import com.jmwl.gostudio.pluginapi.Tasks
import com.jmwl.gostudio.pluginapi.Terminals
import com.jmwl.gostudio.pluginapi.Tools
import com.jmwl.gostudio.pluginapi.Ui
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.pluginapi.Views
import com.jmwl.gostudio.pluginapi.Workspace
import com.jmwl.gostudio.pluginapi.Toolchains
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope

internal open class recording_sink : plugin_events_sink {
    val user_errors = CopyOnWriteArrayList<Triple<String, String, String>>()
    val broken = CopyOnWriteArrayList<Triple<String, String, String>>()

    override fun on_user_error(plugin_id: String, plugin_name: String, message: String) {
        user_errors += Triple(plugin_id, plugin_name, message)
    }

    override fun on_broken(plugin_id: String, plugin_name: String, reason: String) {
        broken += Triple(plugin_id, plugin_name, reason)
    }
}

internal class fake_plugin_context(
    override val plugin: PluginSelf,
    override val scope: CoroutineScope,
    private val runtime_ref: () -> plugin_runtime?,
    private val logs: CopyOnWriteArrayList<String>,
) : PluginContext {

    private val runtime: plugin_runtime? get() = runtime_ref()

    override val host: HostInfo get() = unsupported()
    override val processes: Processes get() = unsupported()
    override val tasks: Tasks get() = unsupported()
    override val terminals: Terminals get() = unsupported()
    override val workspace: Workspace get() = unsupported()
    override val toolchains: Toolchains get() = unsupported()
    override val ui: Ui get() = unsupported()
    override val storage: Storage get() = unsupported()
    override val settings: Settings get() = unsupported()
    override val output: Output get() = unsupported()
    override val clipboard: Clipboard get() = unsupported()
    override val editor: Editor get() = unsupported()
    override val secrets: Secrets get() = unsupported()
    override val peers: Peers get() = unsupported()

    override val commands: Commands = object : Commands {
        override fun register(id: String, handler: suspend (CommandArgs) -> Unit) {
            runtime?.register_command_impl(plugin.id, id, handler)
                ?: throw IllegalStateException("运行时还没有创建")
        }
    }

    override val views: Views = object : Views {
        override fun register(id: String, content: @Composable (UiScope) -> Unit) {
            runtime?.register_view_impl(plugin.id, id, content)
                ?: throw IllegalStateException("运行时还没有创建")
        }
    }

    override val tools: Tools = object : Tools {
        override fun register(id: String, handler: suspend (String, Map<String, String>) -> String) {
            runtime?.register_tool_impl(plugin.id, id, handler)
                ?: throw IllegalStateException("运行时还没有创建")
        }
    }

    override val events: Events = object : Events {
        override fun subscribe(name: String, handler: suspend (PluginEvent) -> Unit) {
            runtime?.register_event_subscription(plugin.id, name, handler)
                ?: throw IllegalStateException("运行时还没有创建")
        }
    }

    override val logger: PluginLogger = object : PluginLogger {
        override fun i(message: String) {
            logs += "i:$message"
        }

        override fun w(message: String) {
            logs += "w:$message"
        }

        override fun e(message: String, error: Throwable?) {
            logs += "e:$message"
        }
    }

    private fun unsupported(): Nothing = throw UnsupportedOperationException("测试夹具未实现该服务")
}

internal class recording_factory : plugin_context_factory {
    val logs = CopyOnWriteArrayList<String>()
    var runtime: plugin_runtime? = null

    override fun create(loaded: loaded_plugin, scope: CoroutineScope): PluginContext =
        fake_plugin_context(
            plugin = PluginSelf(loaded.id, loaded.version, loaded.dir, loaded.dir, File(loaded.dir, "data")),
            scope = scope,
            runtime_ref = { runtime },
            logs = logs,
        )
}

internal class host_caused_exception(cause: Throwable) : RuntimeException("宿主包装", cause, false, false)

internal object host_exception_wrapper {
    fun wrap(cause: Throwable): RuntimeException = host_caused_exception(cause)
}

internal object activation_gate {
    private val gates = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<Unit>>()

    fun reopen(name: String) {
        gates[name] = kotlinx.coroutines.CompletableDeferred()
    }

    fun deferred(name: String): kotlinx.coroutines.CompletableDeferred<Unit> =
        gates.computeIfAbsent(name) { kotlinx.coroutines.CompletableDeferred() }

    suspend fun await(name: String) {
        deferred(name).await()
    }

    fun open(name: String) {
        deferred(name).complete(Unit)
    }
}
