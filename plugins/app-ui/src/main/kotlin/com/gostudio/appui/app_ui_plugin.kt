package com.gostudio.appui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.vector.ImageVector
import com.gostudio.appui.designer.ATTRIBUTE_SHEET_VIEW
import com.gostudio.appui.designer.EXAMPLE_VIEW
import com.gostudio.appui.designer.attribute_sheet
import com.gostudio.appui.designer.designer_view
import com.gostudio.appui.designer.example_view
import com.gostudio.appui.runtime.runtime_view
import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.PluginEvents

class app_ui_plugin : GostudioPlugin {

    private lateinit var services: PluginContext
    private lateinit var commands: app_ui_commands

    override suspend fun onLoad(context: PluginContext) {
        services = context
        commands = app_ui_commands(context)
        val icons: (String) -> ImageVector? = { name -> context.ui.icon(name) }

        context.views.register("runtime") { scope ->
            CompositionLocalProvider(local_appui_icons provides icons) {
                runtime_view(scope, context)
            }
        }
        context.views.register("designer") { scope ->
            CompositionLocalProvider(local_appui_icons provides icons) {
                designer_view(scope, context, commands)
            }
        }
        context.views.register(ATTRIBUTE_SHEET_VIEW) { scope ->
            CompositionLocalProvider(local_appui_icons provides icons) {
                attribute_sheet(scope)
            }
        }
        context.views.register(EXAMPLE_VIEW) { scope ->
            CompositionLocalProvider(local_appui_icons provides icons) {
                example_view(scope)
            }
        }
        context.commands.register("run") { args -> commands.run(args) }
        context.commands.register("build") { args -> commands.build(args) }
        context.commands.register("pack") { args -> commands.pack(args) }
        context.commands.register("design") { args -> commands.design(args) }
        context.commands.register("bindings") { args -> commands.generate_bindings(args) }
        context.events.subscribe(PluginEvents.PROJECT_OPENED) { event ->
            event.project?.let { commands.upgrade_sdk(it) }
        }
    }

    override suspend fun onUnload() {}
}
