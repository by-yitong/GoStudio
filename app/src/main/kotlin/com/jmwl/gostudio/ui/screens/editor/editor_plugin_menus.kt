package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.ui.graphics.vector.ImageVector
import com.jmwl.gostudio.plugins.host.host_icon_registry
import com.jmwl.gostudio.plugins.host.run_menu_command
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginruntime.command_def
import com.jmwl.gostudio.pluginruntime.menu_context
import com.jmwl.gostudio.pluginruntime.tool_def
import com.jmwl.gostudio.ui.dialogs.editor.editor_tool_entry
import com.jmwl.gostudio.ui.dialogs.editor.to_editor_tool_entry

/** 统一的菜单命令取数:registry.menu(location, context),宿主项在前、插件项在后 */
@Composable
internal fun editor_menu_commands(location: String, context: menu_context): List<command_def> {
    val registry = com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry
    val commands by registry.commands.collectAsState()
    return remember(location, context, commands) {
        registry.menu(location, context)
    }
}

internal fun List<tool_def>.tool_entries_in(placement: String): List<editor_tool_entry> =
    filter { placement in it.show_in }.map { it.to_editor_tool_entry() }

@Composable
internal fun editor_plugin_tool_entries(placement: String): List<editor_tool_entry> {
    val tools by com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry.tools.collectAsState()
    return remember(placement, tools) { tools.tool_entries_in(placement) }
}

internal fun editor_command_icon(def: command_def): ImageVector =
    host_icon_registry.icon(def.icon) ?: Icons.Default.Extension

internal fun editor_plugin_item_icon(name: String): ImageVector =
    host_icon_registry.icon(name) ?: Icons.Default.Extension
