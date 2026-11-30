package com.gostudio.appui.designer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.gostudio.appui.app_ui_commands
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class designer_result(
    val layout_file: String,
    val component_id: String? = null,
    val event_type: String? = null,
    val component_tag: String? = null
)

data class designer_input(val layout_file: String)

internal const val ATTRIBUTE_SHEET_VIEW = "attribute"
internal const val EXAMPLE_VIEW = "example"

const val DEFAULT_LAYOUT = """<LinearLayout orientation="vertical" gravity="center" padding="24dp">

    <TextView id="tv" text="你好" textSize="24sp"/>
    <Button id="btn" text="点我" layout_marginTop="16dp"/>

</LinearLayout>"""

private sealed interface designer_load_state {
    object loading : designer_load_state
    data class ready(val tree: d_node?) : designer_load_state
    data class invalid(val reason: String) : designer_load_state
}

@Composable
internal fun designer_view(scope: UiScope, services: PluginContext, commands: app_ui_commands) {
    val project_dir = (scope.input as? String)?.let { File(it).absoluteFile } ?: scope.project?.root?.absoluteFile
    if (project_dir == null) {
        BackHandler { scope.close(null) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有打开的项目", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val layout_file = (scope.input as? designer_input)?.layout_file?.takeIf { it.isNotBlank() }
        ?.let(::File) ?: File(project_dir, "layout.xml")
    val uids = remember { designer_uids() }
    val load_state = produceState<designer_load_state>(designer_load_state.loading, layout_file.path) {
        value = withContext(Dispatchers.IO) { load_layout(layout_file, uids) }
    }
    when (val state = load_state.value) {
        designer_load_state.loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        is designer_load_state.invalid -> {
            LaunchedEffect(state.reason) {
                services.ui.toast("布局 XML 语法错误：${state.reason}")
                scope.close(null)
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("布局 XML 语法错误,请回编辑器修复", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        is designer_load_state.ready -> designer_screen(
            ui_scope = scope,
            services = services,
            commands = commands,
            uids = uids,
            initial_file = layout_file,
            initial_tree = state.tree,
            project_dir = project_dir
        )
    }
}

private fun load_layout(layout_file: File, uids: designer_uids): designer_load_state {
    val text = try {
        if (layout_file.isFile) layout_file.readText() else DEFAULT_LAYOUT
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        return designer_load_state.invalid(e.message ?: "${layout_file.name} 读不出来")
    }
    return try {
        designer_load_state.ready(parse_xml(text, uids))
    } catch (e: Exception) {
        designer_load_state.invalid(e.message ?: "布局 XML 无法解析")
    }
}
