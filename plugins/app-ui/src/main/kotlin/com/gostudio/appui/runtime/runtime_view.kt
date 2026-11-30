package com.gostudio.appui.runtime

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.gostudio.appui.designer_colors
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import java.io.File

@Composable
internal fun runtime_view(scope: UiScope, services: PluginContext) {
    val activity = scope.activity
    if (activity !is androidx.appcompat.app.AppCompatActivity) {
        runtime_notice("运行界面需要在全屏容器里打开")
        BackHandler { scope.close(null) }
        return
    }
    val project_dir = remember {
        (scope.input as? String)?.let { File(it).absoluteFile } ?: scope.project?.root?.absoluteFile
    }
    if (project_dir == null || !File(project_dir, "layout.xml").isFile) {
        runtime_notice("项目缺少 layout.xml,不是 App 界面项目")
        BackHandler { scope.close(null) }
        return
    }

    var fresh_run by rememberSaveable { androidx.compose.runtime.mutableStateOf(true) }
    if (fresh_run) {
        theme_runtime.reset_session()
        fresh_run = false
    }

    val log_colors = designer_colors()
    val controller = remember {
        runtime_screen_controller(activity, scope, services, log_colors, services.ui::icon, project_dir)
    }

    BackHandler { controller.on_back() }

    AndroidView(
        factory = { controller.build_root() },
        modifier = Modifier.fillMaxSize()
    )

    LaunchedEffect(controller) { controller.start() }

    DisposableEffect(activity) {
        controller.bind_lifecycle(activity)
        onDispose { controller.dispose() }
    }
}

@Composable
private fun runtime_notice(message: String) {
    Box(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
