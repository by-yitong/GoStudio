package com.jmwl.gostudio.ui.screens.main

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import com.jmwl.gostudio.plugins.host.plugin_card_model
import com.jmwl.gostudio.plugins.host.plugin_card_models
import com.jmwl.gostudio.plugins.host.plugin_card_state
import com.jmwl.gostudio.plugins.host.plugin_host
import com.jmwl.gostudio.plugins.plugin_instance
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.ui.dialogs.main.plugin_more_menu
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 插件列表页:六种状态卡片(启用/停用/出错停用/不兼容/内置/本地导入)、
 * 顶栏只留「浏览市场」+ 溢出按钮(开发者入口),详情进独立子页面。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun plugins_screen(
    on_back: () -> Unit,
    on_browse: () -> Unit,
    on_open_detail: (String) -> Unit = {},
    on_open_log: (String) -> Unit = {}
) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var generation_tick by remember { mutableStateOf(0) }
    var states_tick by remember { mutableStateOf(0) }
    var pending_delete by remember { mutableStateOf<plugin_instance?>(null) }
    var more_menu_open by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = {
            generation_tick++
            Unit
        }
        plugin_manager.add_listener(listener)
        onDispose { plugin_manager.remove_listener(listener) }
    }
    val runtime_states by plugin_host.runtime.states.collectAsState()
    LaunchedEffect(runtime_states) { states_tick++ }

    val cards by produceState(emptyList(), generation_tick, states_tick) {
        value = withContext(Dispatchers.IO) { plugin_card_models.all() }
    }
    val instances = remember(generation_tick) { plugin_manager.all() }

    fun refresh() {
        generation_tick++
    }

    fun toggle_enabled(id: String, enabled: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { plugin_manager.set_enabled(id, enabled) }
            refresh()
        }
    }

    val zip_picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        plugin_manager.install(context, stream).getOrThrow()
                    } ?: throw IllegalStateException("无法读取所选文件")
                }
            }
            result.fold(
                onSuccess = { manifest ->
                    snackbar.showSnackbar("已安装 ${manifest.name}(默认停用),在详情里确认后启用")
                    refresh()
                },
                onFailure = { error ->
                    snackbar.showSnackbar("安装失败:${error.message ?: "未知错误"}")
                }
            )
        }
    }

    val dir_picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val root = DocumentFile.fromTreeUri(context, uri)
                        ?: throw IllegalStateException("无法读取所选目录")
                    val staging = java.io.File(context.cacheDir, "plugin-import-${System.currentTimeMillis()}")
                    staging.mkdirs()
                    try {
                        copy_document_tree(context, root, staging)
                        plugin_manager.install_from_directory(staging).getOrThrow()
                    } finally {
                        staging.deleteRecursively()
                    }
                }
            }
            result.fold(
                onSuccess = { manifest ->
                    snackbar.showSnackbar("已安装 ${manifest.name}(默认停用),在详情里确认后启用")
                    refresh()
                },
                onFailure = { error ->
                    snackbar.showSnackbar("安装失败:${error.message ?: "未知错误"}")
                }
            )
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("插件", color = colors.title_large) },
                navigationIcon = {
                    IconButton(onClick = on_back) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = colors.top_button_icon
                        )
                    }
                },
                actions = {
                    TextButton(onClick = on_browse) {
                        Icon(
                            Icons.Default.Storefront,
                            contentDescription = null,
                            tint = colors.title_highlight,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("浏览市场", color = colors.title_highlight, fontSize = 14.sp)
                    }
                    IconButton(onClick = { more_menu_open = true }) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "更多操作",
                            tint = colors.top_button_icon
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        containerColor = Color.Transparent
    ) { padding ->
        if (cards.isEmpty()) {
            plugins_empty_state(
                modifier = Modifier.padding(padding),
                on_browse = on_browse
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Spacer(Modifier.height(4.dp))
                val builtin_cards = cards.filter { it.builtin }
                val installed_cards = cards.filter { !it.builtin }
                if (builtin_cards.isNotEmpty()) {
                    plugin_section_header("内置插件")
                    builtin_cards.forEach { card ->
                        plugin_list_card(
                            card = card,
                            instance = instances.firstOrNull { it.id == card.id },
                            on_toggle = { enabled -> toggle_enabled(card.id, enabled) },
                            on_reenable = { toggle_enabled(card.id, true) },
                            on_delete = {
                                instances.firstOrNull { it.id == card.id }?.let { pending_delete = it }
                            },
                            on_open_detail = { on_open_detail(card.id) }
                        )
                    }
                }
                if (installed_cards.isNotEmpty()) {
                    plugin_section_header("已安装插件")
                    installed_cards.forEach { card ->
                        plugin_list_card(
                            card = card,
                            instance = instances.firstOrNull { it.id == card.id },
                            on_toggle = { enabled -> toggle_enabled(card.id, enabled) },
                            on_reenable = { toggle_enabled(card.id, true) },
                            on_delete = {
                                instances.firstOrNull { it.id == card.id }?.let { pending_delete = it }
                            },
                            on_open_detail = { on_open_detail(card.id) }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (more_menu_open) {
        plugin_more_menu(
            on_dismiss = { more_menu_open = false },
            on_import_zip = { zip_picker.launch(arrayOf("application/zip", "application/octet-stream")) },
            on_import_folder = { dir_picker.launch(null) },
            on_view_log = { plugin_id -> on_open_log(plugin_id) },
            on_reload_all = {
                more_menu_open = false
                plugin_host.scope.launch {
                    withContext(Dispatchers.IO) { plugin_host.reload_all() }
                    kotlinx.coroutines.withContext(Dispatchers.Main) {
                        snackbar.showSnackbar("已重新加载全部插件")
                        refresh()
                    }
                }
            }
        )
    }

    // 删除确认
    pending_delete?.let { plugin ->
        AlertDialog(
            onDismissRequest = { pending_delete = null },
            title = { Text("卸载插件") },
            text = { Text("确定卸载「${plugin.manifest.name}」？插件目录将被删除。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { plugin_manager.uninstall(plugin.id) }
                        if (ok) snackbar.showSnackbar("已卸载 ${plugin.manifest.name}")
                    }
                    pending_delete = null
                    refresh()
                }) { Text("卸载", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pending_delete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun plugin_section_header(title: String) {
    val colors = app_theme_provider.colors
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = colors.card_text_subtitle,
        modifier = Modifier.padding(start = 4.dp)
    )
}

@Composable
private fun plugin_list_card(
    card: plugin_card_model,
    instance: plugin_instance?,
    on_toggle: (Boolean) -> Unit,
    on_reenable: () -> Unit,
    on_delete: () -> Unit,
    on_open_detail: () -> Unit
) {
    val colors = app_theme_provider.colors
    val chips by produceState<Set<String>>(card.contributions.keys, card.id, card.contributions) {
        val extra = withContext(Dispatchers.IO) { instance?.capabilities().orEmpty() }
        value = card.contributions.keys + extra.filter { it !in card.contributions.keys }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.card_bg)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { on_open_detail() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.card_icon_bg.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Extension,
                        contentDescription = null,
                        tint = colors.title_highlight,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        card.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.card_text_title
                    )
                    Text(
                        buildString {
                            append("v${card.version}")
                            if (card.author.isNotBlank()) append(" · ${card.author}")
                            append(" · ${card.source_label}")
                        },
                        fontSize = 11.sp,
                        color = colors.card_text_subtitle
                    )
                }
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = "详情",
                    tint = colors.card_text_subtitle.copy(alpha = 0.6f),
                    modifier = Modifier.size(16.dp)
                )
            }
            Switch(
                checked = card.enabled,
                onCheckedChange = on_toggle,
                enabled = card.state != plugin_card_state.INCOMPATIBLE,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = colors.title_highlight,
                    checkedThumbColor = colors.dialog_clone_text
                )
            )
        }

        when (card.state) {
            plugin_card_state.BROKEN -> plugin_card_status_row(
                icon = { Icon(Icons.Default.ErrorOutline, null, tint = colors.danger, modifier = Modifier.size(14.dp)) },
                text = "运行出错,已自动停用",
                color = colors.danger,
                action_label = "重新启用",
                on_action = on_reenable
            )
            plugin_card_state.INCOMPATIBLE -> plugin_card_status_row(
                icon = null,
                text = "需要更新 App 后使用",
                color = colors.danger,
                action_label = null,
                on_action = null
            )
            else -> {}
        }

        if (card.description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                card.description,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = colors.card_text_subtitle
            )
        }

        if (chips.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chips.take(5).forEach { chip ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.card_icon_bg.copy(alpha = 0.12f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(chip, fontSize = 10.sp, color = colors.card_text_subtitle)
                    }
                }
            }
        }

        if (!card.builtin) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = on_delete) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "卸载",
                        tint = colors.card_text_subtitle.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun plugin_card_status_row(
    icon: (@Composable () -> Unit)?,
    text: String,
    color: Color,
    action_label: String?,
    on_action: (() -> Unit)?
) {
    val colors = app_theme_provider.colors
    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontSize = 12.sp, color = color, modifier = Modifier.weight(1f))
        if (action_label != null && on_action != null) {
            Text(
                action_label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.title_highlight,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { on_action() }
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun plugins_empty_state(modifier: Modifier = Modifier, on_browse: () -> Unit) {
    val colors = app_theme_provider.colors
    Box(
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.Extension,
                contentDescription = null,
                tint = colors.card_text_subtitle.copy(alpha = 0.5f),
                modifier = Modifier.size(44.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text("暂无插件", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.subtitle)
            Spacer(Modifier.height(16.dp))
            androidx.compose.material3.Button(onClick = on_browse) {
                Icon(
                    Icons.Default.Storefront,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("浏览插件市场", fontSize = 14.sp)
            }
        }
    }
}

/** 递归拷贝 SAF 文档树到本地目录(开发模式的插件目录导入) */
private fun copy_document_tree(
    context: android.content.Context,
    source: DocumentFile,
    target: java.io.File
) {
    target.mkdirs()
    source.listFiles().forEach { child ->
        val name = child.name ?: return@forEach
        if (child.isDirectory) {
            copy_document_tree(context, child, java.io.File(target, name))
        } else {
            context.contentResolver.openInputStream(child.uri)?.use { input ->
                java.io.File(target, name).outputStream().use { input.copyTo(it) }
            } ?: throw IllegalStateException("无法读取文件 $name")
        }
    }
}
