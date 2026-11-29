package com.jmwl.gostudio.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.rosemoe.sora.widget.CodeEditor

/** 宿主注入 CodeEditor 创建工厂的挂点(ui-kit 不直接依赖主题与语言配置);未注入时 [gostudio_code_editor] 用裸的默认构造。 */
object code_editor_factory_holder {
    var factory: ((Context) -> CodeEditor?)? = null
}

/** 在 Compose 里嵌入 sora 代码编辑器:创建时填入 [initialText] 并回调 [onReady],离开组合时释放编辑器。 */
@Composable
fun gostudio_code_editor(
    modifier: Modifier = Modifier,
    initialText: String,
    onReady: (CodeEditor) -> Unit
) {
    AndroidView(
        modifier = modifier,
        factory = { view_context ->
            val editor = code_editor_factory_holder.factory?.invoke(view_context) ?: CodeEditor(view_context)
            editor.setText(initialText)
            onReady(editor)
            editor
        },
        onRelease = { editor ->
            editor.release()
        }
    )
}
