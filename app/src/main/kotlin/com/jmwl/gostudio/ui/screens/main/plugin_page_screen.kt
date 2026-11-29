package com.jmwl.gostudio.ui.screens.main

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.jmwl.gostudio.plugins.host.editor_project_holder
import com.jmwl.gostudio.plugins.host.plugin_view_host
import com.jmwl.gostudio.plugins.host.plugin_view_request
import com.jmwl.gostudio.plugins.host.plugin_view_scope
import com.jmwl.gostudio.plugins.host.plugin_view_transfers
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun plugin_page_screen(token: String, on_close: () -> Boolean) {    val request = remember(token) {
        plugin_view_transfers.peek(token)
    } as? plugin_view_request
    if (request == null) {
        LaunchedEffect(token) { on_close() }
        return
    }

    val colors = app_theme_provider.colors
    val back_dispatcher_owner = LocalOnBackPressedDispatcherOwner.current
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    var title by remember { mutableStateOf(request.title ?: request.plugin.id) }
    val closed = remember { AtomicBoolean(false) }
    DisposableEffect(token) {
        onDispose {
            val finishing = activity?.isFinishing == true
            val changing = activity?.isChangingConfigurations == true
            if (activity == null || plugin_page_should_complete_on_dispose(finishing, changing)) {
                plugin_view_transfers.complete_result(token, null)
            }
        }
    }
    /** 关闭插件页并回传结果;source 仅用于日志区分来源(返回键 / 顶栏返回 / 插件视图自己关闭);重复的关闭请求直接忽略,弹出返回失败时恢复为可再次关闭。 */
    fun close_with(result: Any?, source: String) {
        if (!closed.compareAndSet(false, true)) {
            android.util.Log.i("plugin_page", "忽略关闭请求(已关闭): token=$token source=$source")
            return
        }
        android.util.Log.i("plugin_page", "关闭: token=$token owner=${request.owner} view=${request.view_id} source=$source")
        plugin_view_transfers.complete_result(token, result)
        if (!on_close()) {
            closed.set(false)
            android.util.Log.e("plugin_page", "关闭后没能返回上一页,已恢复为可再次关闭: token=$token source=$source")
        }
    }
    val scope = remember {
        plugin_view_scope(
            plugin = request.plugin,
            project = editor_project_holder.current,
            input = request.input,
            activity = null,
            container = com.jmwl.gostudio.pluginapi.UiContainers.PAGE,
            on_title = { title = it },
            on_close = { result -> close_with(result, "scope_close") }
        )
    }

    android.util.Log.i("plugin_page", "打开: token=$token owner=${request.owner} view=${request.view_id}")

    BackHandler(enabled = true) {
        close_with(null, "back_key")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, color = colors.title_large) },
                navigationIcon = {
                    IconButton(onClick = {
                        val owner = back_dispatcher_owner
                        if (owner != null) {
                            owner.onBackPressedDispatcher.onBackPressed()
                        } else {
                            close_with(null, "top_bar")
                        }
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = colors.top_button_icon
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        containerColor = Color.Transparent
    ) { padding_values ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding_values)
        ) {
            plugin_view_host(request.owner, request.view_id, scope, on_unavailable = {})
        }
    }
}

internal fun plugin_page_should_complete_on_dispose(is_finishing: Boolean, is_changing_configurations: Boolean): Boolean =
    is_finishing || !is_changing_configurations
