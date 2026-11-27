package com.jmwl.gostudio.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.plugins.host.marketplace_entry_compatible
import com.jmwl.gostudio.plugins.host.plugin_host
import com.jmwl.gostudio.plugins.marketplace_entry
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.plugins.plugin_marketplace
import com.jmwl.gostudio.ui.dialogs.common.install_progress_dialog
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.toast.app_toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun plugin_market_detail_screen(
    entry_id: String,
    on_back: () -> Unit
) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    var entries by remember { mutableStateOf<List<marketplace_entry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var install_request by remember { mutableStateOf<marketplace_entry?>(null) }
    var install_running by remember { mutableStateOf(false) }
    var installed_versions by remember {
        mutableStateOf(plugin_manager.all().associate { it.id to it.manifest.version })
    }
    var reload_tick by remember { mutableStateOf(0) }
    val host_version_code = remember { plugin_manager.host_version(context) }

    androidx.compose.runtime.LaunchedEffect(reload_tick) {
        plugin_marketplace.fetch_index().fold(
            onSuccess = {
                entries = it
                error = null
            },
            onFailure = { error = it.message ?: "网络错误" }
        )
    }

    val entry = entries?.firstOrNull { it.id == entry_id }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("插件详情", color = colors.title_large) },
                navigationIcon = {
                    IconButton(onClick = on_back) {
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
    ) { padding ->
        when {
            error != null -> market_error_state(
                message = error!!,
                on_retry = { reload_tick += 1 },
                modifier = Modifier.padding(padding)
            )
            entries == null -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = colors.title_highlight)
            }
            entry == null -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("市场中没有这个插件", fontSize = 14.sp, color = colors.subtitle)
            }
            else -> {
                val compatible = marketplace_entry_compatible(entry.api, entry.min_app_version, host_version_code)
                val installed_version = installed_versions[entry.id]
                val installed_same = installed_version == entry.version
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.card_icon_bg.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Extension,
                                contentDescription = null,
                                tint = colors.title_highlight,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                entry.name,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.card_text_title
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("v${entry.version}", fontSize = 11.sp, color = colors.card_text_subtitle)
                                plugin_source_badge(if (entry.kind == "code") "代码插件" else "数据包", false)
                            }
                            if (entry.author.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(entry.author, fontSize = 11.sp, color = colors.card_text_subtitle)
                            }
                        }
                    }

                    if (entry.description.isNotBlank()) {
                        Text(
                            entry.description,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = colors.card_text_subtitle
                        )
                    }

                    plugin_permission_card(emptyList(), builtin = false, data_only = entry.kind != "code")

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.card_bg)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = null,
                                tint = colors.card_text_subtitle,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("安装信息", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.card_text_title)
                        }
                        Text(
                            buildString {
                                append("类型:")
                                append(if (entry.kind == "code") "代码插件(在 App 内运行)" else "数据包(不执行代码)")
                                if (entry.size > 0) append(" · ${(entry.size + 1023) / 1024} KB")
                            },
                            fontSize = 12.sp,
                            color = colors.card_text_subtitle
                        )
                        if (installed_version != null) {
                            Text(
                                if (installed_same) "已安装 v$installed_version" else "已安装 v$installed_version,可更新到 v${entry.version}",
                                fontSize = 12.sp,
                                color = colors.card_text_subtitle
                            )
                        }
                        if (!compatible) {
                            Text("需要更新 App 后才能安装这个插件", fontSize = 12.sp, color = colors.danger)
                        }
                    }

                    if (installed_same) {
                        Button(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Text("已安装", fontSize = 15.sp)
                        }
                    } else {
                        Button(
                            onClick = { install_request = entry },
                            enabled = compatible && !install_running,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.title_highlight,
                                contentColor = colors.dialog_clone_text,
                                disabledContainerColor = colors.top_button_bg,
                                disabledContentColor = colors.card_text_subtitle
                            ),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Text(
                                if (!compatible) {
                                    "需要更新 App"
                                } else if (install_running) {
                                    "安装中…"
                                } else if (installed_version != null) {
                                    "更新"
                                } else {
                                    "安装"
                                },
                                fontSize = 15.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    install_request?.let { request ->
        install_progress_dialog(
            title = "安装 ${request.name}",
            task = { on_log, on_progress ->
                val finished = CompletableDeferred<Boolean>()
                val toast_context = context.applicationContext
                install_running = true
                plugin_host.scope.launch {
                    var success = false
                    try {
                        val result = plugin_marketplace.install(context, request, on_log, on_progress)
                        success = result.isSuccess
                        withContext(Dispatchers.Main) {
                            result.fold(
                                onSuccess = { manifest ->
                                    installed_versions = plugin_manager.all().associate { it.id to it.manifest.version }
                                    val enabled_now = plugin_manager.all()
                                        .firstOrNull { it.id == manifest.id }?.enabled == true
                                    val state_text = if (enabled_now) ",已启用" else "(保持原来的启用状态)"
                                    app_toast.show(toast_context, "已安装 ${manifest.name}$state_text", app_toast.LENGTH_SHORT)
                                },
                                onFailure = { e ->
                                    app_toast.show(toast_context, "安装失败:${e.message ?: "未知错误"}", app_toast.LENGTH_SHORT)
                                }
                            )
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        withContext(Dispatchers.Main) {
                            app_toast.show(toast_context, "安装失败:${error.message ?: "未知错误"}", app_toast.LENGTH_SHORT)
                        }
                    } finally {
                        finished.complete(success)
                        withContext(Dispatchers.Main) { install_running = false }
                    }
                }
                finished.await()
            },
            on_dismiss = { install_request = null },
            on_success = { install_request = null },
            on_minimize = { install_request = null }
        )
    }
}
