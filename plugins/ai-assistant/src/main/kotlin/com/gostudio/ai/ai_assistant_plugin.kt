package com.gostudio.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.vector.ImageVector
import com.gostudio.ai.ui.Local_ai_services
import com.gostudio.ai.ui.ai_chat_prefill
import com.gostudio.ai.ui.ai_chat_view
import com.gostudio.ai.ui.ai_explain_prompt
import com.gostudio.ai.ui.ai_fix_diagnostics_prompt
import com.gostudio.ai.ui.ai_session_history_view
import com.gostudio.ai.ui.ai_settings_view
import com.gostudio.ai.ui.local_ai_icons
import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import java.io.File
import java.util.UUID

class ai_assistant_plugin : GostudioPlugin {

    /** 插件加载入口：构建运行时，注册 chat/history/settings 三个视图和 open/explain/fix 等命令 */
    override suspend fun onLoad(context: PluginContext) {
        val home_dir = context.plugin.dataDir.parentFile?.parentFile?.parentFile ?: context.plugin.dataDir
        val runtime = ai_assistant_runtime(
            settings = ai_settings_store(context.secrets),
            scope = context.scope,
            editor = context.editor,
            processes = context.processes,
            peers = context.peers,
            assets_skills_dir = File(context.plugin.assetsDir, "skills"),
            home_dir = home_dir
        )
        val icons: (String) -> ImageVector? = { name -> context.ui.icon(name) }

        context.views.register("chat") { scope ->
            CompositionLocalProvider(
                local_ai_icons provides icons,
                Local_ai_services provides context
            ) {
                ai_chat_view(scope, context, runtime)
            }
        }
        context.views.register("history") { scope ->
            CompositionLocalProvider(local_ai_icons provides icons) {
                ai_session_history_view(scope, context, runtime)
            }
        }
        context.views.register("settings") { scope ->
            CompositionLocalProvider(
                local_ai_icons provides icons,
                Local_ai_services provides context
            ) {
                ai_settings_view(scope, context, runtime)
            }
        }

        context.commands.register("open") { _ ->
            context.ui.openSide("chat")
        }

        context.commands.register("explain") { _ ->
            val snapshot = context.editor.snapshot()
            val prompt = ai_explain_prompt(snapshot?.selection ?: "")
            if (prompt == null) {
                context.ui.toast("没有选中的代码")
                return@register
            }
            context.ui.openSide(
                "chat",
                input = ai_chat_prefill(token = UUID.randomUUID().toString(), text = prompt)
            )
        }

        context.commands.register("fix") { args ->
            val snapshot = context.editor.snapshot()
            val project = snapshot?.project ?: args.project ?: return@register
            val file_name = snapshot?.file?.substringAfterLast('/') ?: "当前文件"
            val prompt = ai_fix_diagnostics_prompt(file_name, context.editor.diagnostics(project))
            if (prompt == null) {
                context.ui.toast("当前文件没有诊断")
                return@register
            }
            context.ui.openSide(
                "chat",
                input = ai_chat_prefill(token = UUID.randomUUID().toString(), text = prompt)
            )
        }

        context.commands.register("history") { _ ->
            context.ui.openPage("history")
        }

        context.commands.register("settings") { _ ->
            context.ui.openPage("settings")
        }
    }

    override suspend fun onUnload() {
    }
}
