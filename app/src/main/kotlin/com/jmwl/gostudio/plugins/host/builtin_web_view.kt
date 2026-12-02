package com.jmwl.gostudio.plugins.host

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.ui.theme.app_text_field
import java.util.concurrent.atomic.AtomicBoolean

data class web_view_input(val url: String, val title: String?)

private val web_view_registered = AtomicBoolean(false)

internal fun reset_builtin_web_view_registration() {
    web_view_registered.set(false)
}

internal fun register_builtin_web_view() {
    if (!web_view_registered.compareAndSet(false, true)) return
    plugin_host.runtime.registry.add_builtin(builtin_owner) {
        view(id = "web", title = "网页预览", icon = "Public", container = "screen") { scope ->
            web_preview_content(scope)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun web_preview_content(scope: UiScope) {
    val input = scope.input as? web_view_input
    var address by remember { mutableStateOf(input?.url.orEmpty()) }
    var address_focused by remember { mutableStateOf(false) }
    var can_go_back by remember { mutableStateOf(false) }
    var reload_tick by remember { mutableIntStateOf(0) }
    var back_tick by remember { mutableIntStateOf(0) }
    var go_tick by remember { mutableIntStateOf(0) }
    var web_view_ref by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(Unit) {
        scope.setTitle(input?.title?.takeIf { it.isNotBlank() } ?: "网页预览")
    }
    LaunchedEffect(reload_tick) {
        if (reload_tick > 0) web_view_ref?.reload()
    }
    LaunchedEffect(back_tick) {
        if (back_tick > 0) web_view_ref?.goBack()
    }
    LaunchedEffect(go_tick) {
        if (go_tick > 0 && address.isNotBlank()) {
            val target = normalize_web_address(address)
            address = target
            web_view_ref?.loadUrl(target)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { back_tick += 1 },
                enabled = can_go_back
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "网页后退",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
            app_text_field(
                value = address,
                onValueChange = { address = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go_tick += 1 }),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { address_focused = it.isFocused },
            )
            IconButton(onClick = { reload_tick += 1 }) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "刷新",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            if (!url.isNullOrBlank() && !address_focused) address = url
                            can_go_back = view.canGoBack()
                        }
                    }
                    input?.url?.takeIf { it.isNotBlank() }?.let { loadUrl(normalize_web_address(it)) }
                }.also { web_view_ref = it }
            },
            onRelease = { it.destroy() },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

private fun normalize_web_address(address: String): String {
    val trimmed = address.trim()
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
    return "http://$trimmed"
}
