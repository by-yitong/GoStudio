package com.jmwl.gostudio.activity

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

class plugin_screen_activity : AppCompatActivity() {

    companion object {
        const val EXTRA_TOKEN = "token"
    }

    private var close_token: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val token = intent.getStringExtra(EXTRA_TOKEN)
        val request = token?.let {
            plugin_view_transfers.peek(it) as? plugin_view_request
        }
        if (token == null || request == null) {
            finish()
            return
        }
        close_token = token
        enableEdgeToEdge()
        setContent {
            app_theme_provider {
                plugin_screen_content(token, request)
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            close_token?.let { plugin_view_transfers.complete_result(it, null) }
        }
        close_token = null
        super.onDestroy()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun plugin_screen_content(token: String, request: plugin_view_request) {
        val colors = app_theme_provider.colors
        var title by remember { mutableStateOf(request.title ?: request.plugin.id) }
        val show_top_bar = remember(token) { plugin_screen_show_top_bar(request.title) }
        val closed = remember { AtomicBoolean(false) }

        fun close_with(result: Any?) {
            if (!closed.compareAndSet(false, true)) return
            plugin_view_transfers.complete_result(token, result)
            finish()
        }

        val scope = remember {
            plugin_view_scope(
                plugin = request.plugin,
                project = editor_project_holder.current,
                input = request.input,
                activity = this@plugin_screen_activity,
                container = com.jmwl.gostudio.pluginapi.UiContainers.SCREEN,
                on_title = { title = it },
                on_close = { result -> close_with(result) }
            )
        }

        BackHandler(enabled = true) {
            close_with(null)
        }

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.gradient_start),
            topBar = {
                if (show_top_bar) {
                    TopAppBar(
                        title = { Text(title, color = colors.title_large) },
                        navigationIcon = {
                            IconButton(onClick = { onBackPressedDispatcher.onBackPressed() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "返回",
                                    tint = colors.top_button_icon
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                    )
                }
            },
            containerColor = Color.Transparent,
            contentWindowInsets = if (show_top_bar) ScaffoldDefaults.contentWindowInsets else WindowInsets(0, 0, 0, 0)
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
}

internal fun plugin_screen_show_top_bar(request_title: String?): Boolean = request_title?.isNotEmpty() ?: true
