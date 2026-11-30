package com.jmwl.gostudio.plugins.host

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import com.jmwl.gostudio.pluginapi.Clipboard
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.Commands
import com.jmwl.gostudio.pluginapi.Editor
import com.jmwl.gostudio.pluginapi.Events
import com.jmwl.gostudio.pluginapi.HostInfo
import com.jmwl.gostudio.pluginapi.Output
import com.jmwl.gostudio.pluginapi.Peers
import com.jmwl.gostudio.pluginapi.PluginApi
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
import com.jmwl.gostudio.pluginapi.Toolchains
import com.jmwl.gostudio.pluginapi.Tutorials
import com.jmwl.gostudio.pluginapi.Views
import com.jmwl.gostudio.pluginapi.Workspace
import com.jmwl.gostudio.pluginruntime.loaded_plugin
import com.jmwl.gostudio.pluginruntime.plugin_context_factory
import com.jmwl.gostudio.toolchain.toolchain_runtime_provider
import java.io.File
import kotlinx.coroutines.CoroutineScope

internal class plugin_context_factory_impl(
    private val context: Context,
    private val data_root: File
) : plugin_context_factory {

    override fun create(loaded: loaded_plugin, scope: CoroutineScope): PluginContext {
        val data_dir = File(data_root, loaded.id)
        data_dir.mkdirs()
        return plugin_context_impl(
            plugin = PluginSelf(
                id = loaded.id,
                version = loaded.version,
                dir = loaded.dir,
                assetsDir = File(loaded.dir, "assets"),
                dataDir = data_dir
            ),
            plugin_name = loaded.name,
            host = host_info(),
            scope = scope,
            context = context
        )
    }

    private fun host_info(): HostInfo = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        HostInfo(
            appVersionName = info.versionName ?: "",
            appVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION") info.versionCode
            },
            apiLevel = PluginApi.LEVEL
        )
    }.getOrDefault(HostInfo(appVersionName = "", appVersionCode = 0, apiLevel = PluginApi.LEVEL))
}

internal class plugin_context_impl(
    override val plugin: PluginSelf,
    private val plugin_name: String,
    override val host: HostInfo,
    override val scope: CoroutineScope,
    private val context: Context
) : PluginContext {

    override val commands: Commands = plugin_code_commands(plugin.id)
    override val views: Views = plugin_code_views(plugin.id)
    override val tools: Tools = plugin_code_tools(plugin.id)
    override val events: Events = plugin_code_events(plugin.id)

    override val processes: Processes by lazy {
        plugin_process_service(plugin.id, toolchain_runtime_provider.guest_runner())
    }
    override val tasks: Tasks = plugin_tasks_service(plugin.id, plugin_name)
    override val terminals: Terminals = plugin_terminal_service(context)
    override val workspace: Workspace = plugin_workspace_service(plugin.id)
    override val toolchains: Toolchains = plugin_toolchains_service()
    override val ui: Ui = plugin_ui_service(plugin.id, context)
    override val storage: Storage = plugin_storage_service(plugin.dataDir)
    override val settings: Settings = plugin_settings_service.of_plugin(
        plugin.id,
        plugin.dataDir
    ) { plugin_host.configuration_defs_of(plugin.id) }
    override val output: Output = plugin_output_service(plugin.id, plugin_name)
    override val logger: PluginLogger = plugin_logger_impl(plugin.id)
    override val clipboard: Clipboard = plugin_clipboard_service(context)
    override val editor: Editor = plugin_editor_service()
    override val secrets: Secrets by lazy {
        plugin_secrets_service(
            plugin_secrets_store.prefs_factory(context, plugin_secrets_service.prefs_name_of(plugin.id))
        )
    }
    override val peers: Peers = plugin_peers_service(plugin.id)
    override val tutorials: Tutorials = plugin_tutorials_service()
}

internal class plugin_code_commands(private val owner: String) : Commands {

    override fun register(id: String, handler: suspend (CommandArgs) -> Unit) {
        plugin_host.register_command_impl(owner, id, handler)
    }
}

internal class plugin_code_views(private val owner: String) : Views {

    override fun register(id: String, content: @Composable (UiScope) -> Unit) {
        plugin_host.register_view_impl(owner, id, content)
    }
}

internal class plugin_code_tools(private val owner: String) : Tools {

    override fun register(id: String, handler: suspend (String, Map<String, String>) -> String) {
        plugin_host.register_tool_impl(owner, id, handler)
    }
}

internal class plugin_code_events(private val owner: String) : Events {

    override fun subscribe(name: String, handler: suspend (PluginEvent) -> Unit) {
        plugin_host.register_event_subscription(owner, name, handler)
    }
}
