package com.jmwl.gostudio.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginruntime.assistant_def
import com.jmwl.gostudio.pluginruntime.command_def
import com.jmwl.gostudio.pluginruntime.menu_context
import com.jmwl.gostudio.plugins.host.assistant_registry
import com.jmwl.gostudio.plugins.host.host_icon_registry
import com.jmwl.gostudio.plugins.host.plugin_host
import com.jmwl.gostudio.plugins.host.plugin_host_display_name
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.jmwl.gostudio.plugins.host.run_menu_command
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.ui.components.sub_page_top_bar
import com.jmwl.gostudio.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun main_settings_screen(
    on_back: () -> Unit,
    on_theme_click: () -> Unit = {},
    on_editor_theme_click: () -> Unit = {},
    on_editor_click: () -> Unit = {},
    on_ai_click: () -> Unit = {},
    on_about_click: () -> Unit = {},
    on_feedback_click: () -> Unit = {},
    on_tools_click: () -> Unit = {},
    on_plugins_click: () -> Unit = {},
    on_open_plugin_settings: (String) -> Unit = {}
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = { sub_page_top_bar("设置", on_back) }
    ) { padding_values ->
        main_settings_content(
            on_theme_click = on_theme_click,
            on_editor_theme_click = on_editor_theme_click,
            on_editor_click = on_editor_click,
            on_ai_click = on_ai_click,
            on_about_click = on_about_click,
            on_feedback_click = on_feedback_click,
            on_tools_click = on_tools_click,
            on_plugins_click = on_plugins_click,
            on_open_plugin_settings = on_open_plugin_settings,
            show_title = false,
            modifier = Modifier.padding(padding_values)
        )
    }
}

/**
 * 设置页内容主体（无返回按钮）：路由版 [main_settings_screen] 与
 * 首页底部导航的「设置」页签共用。
 * [show_title] = false 时不渲染页内大标题（由顶栏承担标题）。
 */
@Composable
fun main_settings_content(
    on_theme_click: () -> Unit = {},
    on_editor_theme_click: () -> Unit = {},
    on_editor_click: () -> Unit = {},
    on_ai_click: () -> Unit = {},
    on_about_click: () -> Unit = {},
    on_feedback_click: () -> Unit = {},
    on_tools_click: () -> Unit = {},
    on_plugins_click: () -> Unit = {},
    on_open_plugin_settings: (String) -> Unit = {},
    show_title: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val update_controller = remember { com.jmwl.gostudio.update.app_update_controller(context) }
    var update_checking by remember { mutableStateOf(false) }

    val plugin_group = remember_settings_plugin_group()

    val registry_assistants by plugin_host.runtime.registry.assistants.collectAsState()
    val plugin_runtime_states by plugin_host.runtime.states.collectAsState()
    val assistant_choices = remember(registry_assistants, plugin_runtime_states) {
        assistant_registry.available_assistants(registry_assistants, plugin_runtime_states)
    }
    var assistant_tick by remember { mutableStateOf(0) }
    val default_assistant_owner = remember(assistant_tick) { assistant_registry.default()?.owner }
    var show_default_assistant_dialog by remember { mutableStateOf(false) }
    if (show_default_assistant_dialog) {
        default_assistant_dialog(
            assistants = assistant_choices,
            on_select = { assistant ->
                assistant_registry.set_default(assistant.owner)
                assistant_tick++
                show_default_assistant_dialog = false
            },
            on_dismiss = { show_default_assistant_dialog = false }
        )
    }

    // 模块代理源切换弹窗（应用后刷新副标题显示）
    var show_goproxy_dialog by remember { mutableStateOf(false) }
    var goproxy_display_name by remember { mutableStateOf(com.jmwl.gostudio.toolchain.goproxy_store.current_display_name()) }
    if (show_goproxy_dialog) {
        com.jmwl.gostudio.ui.dialogs.main.goproxy_settings_dialog(
            on_dismiss = {
                show_goproxy_dialog = false
                goproxy_display_name = com.jmwl.gostudio.toolchain.goproxy_store.current_display_name()
            }
        )
    }

    // 手动检查更新
    fun start_update_check() {
        if (update_checking) return
        update_checking = true
        scope.launch {
            val result = update_controller.check()
            update_checking = false
            when (result) {
                is com.jmwl.gostudio.update.app_update_check_result.UpToDate ->
                    android.widget.Toast.makeText(
                        context,
                        "当前已是最新版本 v${com.jmwl.gostudio.update.app_update_controller.current_version_name(context)}",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                is com.jmwl.gostudio.update.app_update_check_result.Error ->
                    android.widget.Toast.makeText(
                        context,
                        "检查更新失败：${result.message}",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                is com.jmwl.gostudio.update.app_update_check_result.UpdateAvailable -> Unit // 弹窗自动弹出
            }
        }
    }

    if (update_checking) {
        com.jmwl.gostudio.ui.dialogs.main.app_update_checking_dialog()
    }
    com.jmwl.gostudio.ui.dialogs.main.app_update_dialog(
        controller = update_controller,
        on_dismiss = { update_controller.reset() }
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(modifier = Modifier.height(30.dp))

        if (show_title) {
            Column(
                horizontalAlignment = Alignment.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = "设置",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.title_large
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "应用设置与偏好",
                    fontSize = 13.sp,
                    color = colors.subtitle
                )
            }

            Spacer(modifier = Modifier.height(30.dp))
        }

        settings_group(colors = colors, title = "外观") {
            main_settings_card_item(
                icon = Icons.Default.BrightnessMedium,
                title = "主题模式",
                subtitle = "深色/浅色、字号缩放",
                colors = colors,
                onClick = on_theme_click,
                is_top = true,
                is_bottom = false
            )
            Spacer(modifier = Modifier.height(1.dp))
            main_settings_card_item(
                icon = Icons.Default.Palette,
                title = "编辑器主题",
                subtitle = "代码高亮配色",
                colors = colors,
                onClick = on_editor_theme_click,
                is_top = false,
                is_bottom = true
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        settings_group(colors = colors, title = "编辑器") {
            main_settings_card_item(
                icon = Icons.Default.Code,
                title = "编辑器",
                subtitle = "字体、缩进、自动保存、gopls",
                colors = colors,
                onClick = on_editor_click,
                is_top = true,
                is_bottom = true
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        settings_group(colors = colors, title = "工具") {
            main_settings_card_item(
                icon = Icons.Default.Build,
                title = "开发工具",
                subtitle = "Go 工具链、gopls、git 安装与管理",
                colors = colors,
                onClick = on_tools_click,
                is_top = true,
                is_bottom = false
            )
            Spacer(modifier = Modifier.height(1.dp))
            main_settings_card_item(
                icon = Icons.Default.Public,
                title = "模块代理 (GOPROXY)",
                subtitle = "当前：$goproxy_display_name · 内置国内源，支持自定义与测速",
                colors = colors,
                onClick = { show_goproxy_dialog = true },
                is_top = false,
                is_bottom = false
            )
            Spacer(modifier = Modifier.height(1.dp))
            main_settings_card_item(
                icon = Icons.Default.Extension,
                title = "插件",
                subtitle = "管理 GoStudio 插件",
                colors = colors,
                onClick = on_plugins_click,
                is_top = false,
                is_bottom = true
            )
        }

        val show_ai_settings_entry = remember(registry_assistants, plugin_runtime_states, assistant_tick) {
            com.jmwl.gostudio.plugins.host.ai_entry_visible(
                com.jmwl.gostudio.plugins.host.ai_entry_action.settings,
                assistant_registry.default()
            )
        }
        val assistant_items = listOfNotNull(
            if (show_ai_settings_entry && plugin_group.entries.none { it.id == default_assistant_owner }) {
                settings_plugin_group_item(
                    key = "ai",
                    icon = Icons.Default.AutoAwesome,
                    title = "AI 助手",
                    subtitle = "提供商、API Key、工具与 MCP"
                ) {
                    on_ai_click
                }
            } else {
                null
            },
            if (assistant_choices.size >= 2) {
                settings_plugin_group_item(
                    key = "default_assistant",
                    icon = Icons.Default.SmartToy,
                    title = "默认 AI 助手",
                    subtitle = assistant_choices.firstOrNull { it.owner == default_assistant_owner }?.name ?: "未设置"
                ) {
                    show_default_assistant_dialog = true
                }
            } else {
                null
            }
        )
        if (plugin_group.entries.isNotEmpty() || plugin_group.commands.isNotEmpty() || assistant_items.isNotEmpty()) {
            Spacer(modifier = Modifier.height(22.dp))

            settings_group(colors = colors, title = "插件") {
                val entry_items = plugin_group.entries.map { entry ->
                    settings_plugin_group_item(
                        key = "plugin:${entry.id}",
                        icon = if (entry.assistant) Icons.Default.AutoAwesome else Icons.Default.Extension,
                        title = entry.name,
                        subtitle = entry.subtitle
                    ) {
                        on_open_plugin_settings(entry.id)
                    }
                }
                val default_assistant_index = entry_items.indexOfFirst { it.key == "plugin:$default_assistant_owner" }
                val plugin_items: List<settings_plugin_group_item> =
                    if (default_assistant_index >= 0) {
                        entry_items.take(default_assistant_index + 1) + assistant_items + entry_items.drop(default_assistant_index + 1)
                    } else {
                        entry_items + assistant_items
                    }
                val items: List<settings_plugin_group_item> = plugin_items + plugin_group.commands.map { def ->
                        settings_plugin_group_item(
                            key = "command:${def.key}",
                            icon = plugin_command_icon(def.icon),
                            title = def.title,
                            subtitle = "由插件 ${plugin_host_display_name(def.owner)} 提供"
                        ) {
                            plugin_host.scope.launch {
                                withContext(Dispatchers.Main.immediate) {
                                    run_menu_command(
                                        def,
                                        CommandArgs(project = null, file = null, params = emptyMap()),
                                        save_open_files = false
                                    )
                                }
                            }
                        }
                    }
                items.forEachIndexed { index, item ->
                    main_settings_card_item(
                        icon = item.icon,
                        title = item.title,
                        subtitle = item.subtitle,
                        colors = colors,
                        onClick = item.on_click,
                        is_top = index == 0,
                        is_bottom = index == items.lastIndex
                    )
                    if (index < items.lastIndex) {
                        Spacer(modifier = Modifier.height(1.dp))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        settings_group(colors = colors, title = "关于") {
            main_settings_card_item(
                icon = Icons.Default.SystemUpdateAlt,
                title = "检查更新",
                subtitle = "当前版本 v${com.jmwl.gostudio.update.app_update_controller.current_version_name(context)} · 通过 GitHub 检查新版本",
                colors = colors,
                onClick = { start_update_check() },
                is_top = true,
                is_bottom = false
            )
            Spacer(modifier = Modifier.height(1.dp))
            main_settings_card_item(
                icon = Icons.Default.BugReport,
                title = "问题反馈",
                subtitle = "查看本设备的错误上报记录与处理状态",
                colors = colors,
                onClick = on_feedback_click,
                is_top = false,
                is_bottom = false
            )
            Spacer(modifier = Modifier.height(1.dp))
            main_settings_card_item(
                icon = Icons.Default.Info,
                title = "关于",
                subtitle = "版本信息、开源许可",
                colors = colors,
                onClick = on_about_click,
                is_top = false,
                is_bottom = true
            )
        }

        Spacer(modifier = Modifier.height(40.dp))
    }
}

@Composable
private fun settings_group(
    colors: app_colors,
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = colors.title_highlight,
            modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
        ) {
            content()
        }
    }
}

private data class settings_plugin_entry(val id: String, val name: String, val subtitle: String, val assistant: Boolean)

private data class settings_plugin_group(
    val entries: List<settings_plugin_entry>,
    val commands: List<command_def>
)

private data class settings_plugin_group_item(
    val key: String,
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val on_click: () -> Unit
)

@Composable
private fun remember_settings_plugin_group(): settings_plugin_group {
    val registry = com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry
    val configurations by registry.configurations.collectAsState()
    val settings_pages by registry.settings_pages.collectAsState()
    val assistants by registry.assistants.collectAsState()
    val commands by registry.commands.collectAsState()
    var generation_tick by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        val listener = {
            generation_tick++
            Unit
        }
        plugin_manager.add_listener(listener)
        onDispose { plugin_manager.remove_listener(listener) }
    }
    val settings_commands = remember(commands) { registry.menu("settings.main", menu_context()) }
    return remember(generation_tick, configurations, settings_pages, assistants, settings_commands) {
        val entries = plugin_manager.all()
            .filter { it.enabled && it.compatible }
            .mapNotNull { instance ->
                val defs = configurations.filter { it.owner == instance.id }
                val pages = settings_pages.filter { it.owner == instance.id }
                if (defs.isEmpty() && pages.isEmpty()) return@mapNotNull null
                val summary = listOfNotNull(
                    defs.takeIf { it.isNotEmpty() }?.let { "${it.size} 项设置" },
                    pages.takeIf { it.isNotEmpty() }?.let { "设置页" }
                ).joinToString(" · ")
                settings_plugin_entry(instance.id, instance.manifest.name, summary, assistants.any { it.owner == instance.id })
            }
        settings_plugin_group(entries, settings_commands)
    }
}

private fun plugin_command_icon(icon: String): ImageVector =
    host_icon_registry.icon(icon) ?: Icons.Default.Extension

@Composable
private fun main_settings_card_item(
    icon: ImageVector,
    title: String,
    subtitle: String,
    colors: app_colors,
    onClick: () -> Unit,
    is_top: Boolean = false,
    is_bottom: Boolean = false
) {
    val corner_radius = 12.dp
    val shape = when {
        is_top && is_bottom -> RoundedCornerShape(corner_radius)
        is_top -> RoundedCornerShape(topStart = corner_radius, topEnd = corner_radius, bottomStart = 0.dp, bottomEnd = 0.dp)
        is_bottom -> RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp, bottomStart = corner_radius, bottomEnd = corner_radius)
        else -> RoundedCornerShape(0.dp)
    }
    
    val interaction_source = remember { MutableInteractionSource() }
    val is_pressed by interaction_source.collectIsPressedAsState()
    
    val background_color = when {
        is_pressed -> colors.card_pressed
        else -> colors.card_bg
    }
    
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background_color)
            .clickable(
                interactionSource = interaction_source,
                indication = ripple(bounded = true)
            ) { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.card_icon_bg.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = title,
                    tint = colors.card_icon_bg,
                    modifier = Modifier.size(16.dp)
                )
            }
            
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.card_text_title
                )
                Text(
                    text = subtitle,
                    fontSize = 10.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Light,
                    color = colors.card_text_subtitle
                )
            }
            
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = "进入",
                tint = colors.card_chevron,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** 「默认 AI 助手」选择弹窗：列出可用助手，点选即设为默认并关闭，取消则不做任何更改。 */
@Composable
private fun default_assistant_dialog(
    assistants: List<assistant_def>,
    on_select: (assistant_def) -> Unit,
    on_dismiss: () -> Unit
) {
    val colors = app_theme_provider.colors
    val current_owner = remember { assistant_registry.default()?.owner }
    AlertDialog(
        onDismissRequest = on_dismiss,
        containerColor = colors.dialog_bg,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                text = "默认 AI 助手",
                color = colors.dialog_text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
            ) {
                for (assistant in assistants) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { on_select(assistant) }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = assistant.name,
                            color = colors.dialog_text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        if (assistant.owner == current_owner) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = "当前默认",
                                tint = colors.title_highlight,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = on_dismiss) {
                Text("取消", color = colors.subtitle)
            }
        }
    )
}