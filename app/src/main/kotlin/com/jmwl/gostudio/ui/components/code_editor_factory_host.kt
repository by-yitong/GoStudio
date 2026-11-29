package com.jmwl.gostudio.ui.components

import android.content.Context
import com.jmwl.gostudio.editor.settings.apply_editor_behavior_settings
import com.jmwl.gostudio.editor.settings.apply_editor_colors
import com.jmwl.gostudio.editor.settings.load_editor_settings
import com.jmwl.gostudio.gostudio_application
import io.github.rosemoe.sora.widget.CodeEditor

/** 注册宿主端代码编辑器工厂：插件请求创建编辑器时按 GoStudio 的 TextMate 语言、配色与行为设置产出的 CodeEditor 实例。 */
fun install_host_code_editor_factory() {
    code_editor_factory_holder.factory = { context: Context ->
        CodeEditor(context).apply {
            val language = gostudio_application.instance.create_textmate_language("main.go")
            language?.let(::setEditorLanguage)
            apply_editor_colors(context, this)
            apply_editor_behavior_settings(
                context = context,
                editor = this,
                settings = load_editor_settings(context),
                file_path = "main.go",
                current_language = language
            )
        }
    }
}
