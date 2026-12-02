package com.jmwl.gostudio.ui.screens.main

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import com.jmwl.gostudio.ui.toast.app_toast
import com.jmwl.gostudio.ui.components.press_scale
import com.jmwl.gostudio.ui.components.entrance_slide_up
import com.jmwl.gostudio.ui.components.remember_project_icon_bitmap
import com.jmwl.gostudio.ui.components.project_icon_image
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.R
import com.jmwl.gostudio.pluginruntime.home_card_def
import com.jmwl.gostudio.pluginruntime.home_tab_def
import com.jmwl.gostudio.plugins.host.displayed_home_tabs
import com.jmwl.gostudio.plugins.host.editor_project_holder
import com.jmwl.gostudio.plugins.host.host_icon_registry
import com.jmwl.gostudio.plugins.host.home_tab_key_projects
import com.jmwl.gostudio.plugins.host.home_tab_key_settings
import com.jmwl.gostudio.plugins.host.plugin_command_launcher
import com.jmwl.gostudio.plugins.host.plugin_home_tab_key
import com.jmwl.gostudio.plugins.host.plugin_host
import com.jmwl.gostudio.plugins.host.plugin_self_of
import com.jmwl.gostudio.plugins.host.plugin_view_host
import com.jmwl.gostudio.plugins.host.plugin_view_scope
import com.jmwl.gostudio.plugins.host.resolved_home_tab
import com.jmwl.gostudio.ui.theme.*
import com.jmwl.gostudio.ui.theme.motion
import kotlinx.coroutines.launch

data class recent_project(
    val name: String,
    val path: String,
    val go_version: String,
    val last_opened: String,
    val template: String = "",
    val icon_path: String = ""
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalAnimationApi::class)
@Composable
fun main_screen(
    on_new_project: () -> Unit = {},
    on_open_project: () -> Unit = {},
    on_tools: () -> Unit = {},
    on_plugins: () -> Unit = {},
    on_open_plugin_settings: (String) -> Unit = {},
    on_terminal: () -> Unit = {},
    on_theme_click: () -> Unit = {},
    on_editor_theme_click: () -> Unit = {},
    on_editor_click: () -> Unit = {},
    on_ai_settings_click: () -> Unit = {},
    on_about_click: () -> Unit = {},
    on_feedback_click: () -> Unit = {},
    recent_projects: List<recent_project> = emptyList(),
    on_project_click: (recent_project) -> Unit = {},
    on_project_copy: (recent_project) -> Unit = {},
    on_project_delete: (recent_project) -> Unit = {},
    on_project_export: (recent_project, Uri) -> Unit = { _, _ -> }
) {
    val colors = app_theme_provider.colors
    val plugin_tabs by plugin_host.runtime.registry.home_tabs.collectAsState()
    val plugin_cards by plugin_host.runtime.registry.home_cards.collectAsState()
    // rememberSaveable：从二级页返回时恢复页签，不再跳回「项目」
    var selected_tab_key by rememberSaveable { mutableStateOf(home_tab_key_projects) }
    val current_tab_key = resolved_home_tab(selected_tab_key, plugin_tabs)
    LaunchedEffect(current_tab_key) {
        if (selected_tab_key != current_tab_key) selected_tab_key = current_tab_key
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        bottomBar = {
            NavigationBar(
                containerColor = colors.card_bg,
                tonalElevation = 0.dp
            ) {
                val item_colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.title_highlight,
                    selectedTextColor = colors.title_highlight,
                    unselectedIconColor = colors.subtitle,
                    unselectedTextColor = colors.subtitle,
                    indicatorColor = colors.title_highlight.copy(alpha = 0.14f)
                )
                NavigationBarItem(
                    selected = current_tab_key == home_tab_key_projects,
                    onClick = { selected_tab_key = home_tab_key_projects },
                    icon = { Icon(Icons.Default.Folder, contentDescription = "项目") },
                    label = { Text("项目") },
                    alwaysShowLabel = true,
                    colors = item_colors
                )
                displayed_home_tabs(plugin_tabs).forEach { tab ->
                    NavigationBarItem(
                        selected = current_tab_key == plugin_home_tab_key(tab),
                        onClick = { selected_tab_key = plugin_home_tab_key(tab) },
                        icon = {
                            Icon(
                                imageVector = host_icon_registry.icon(tab.icon) ?: Icons.Default.Extension,
                                contentDescription = tab.title
                            )
                        },
                        label = { Text(tab.title) },
                        alwaysShowLabel = true,
                        colors = item_colors
                    )
                }
                NavigationBarItem(
                    selected = current_tab_key == home_tab_key_settings,
                    onClick = { selected_tab_key = home_tab_key_settings },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "设置") },
                    label = { Text("设置") },
                    alwaysShowLabel = true,
                    colors = item_colors
                )
            }
        }
    ) { padding_values ->
        // 页签交叉淡入（CodeAssist HomeScreen 原样：Crossfade + Motion.BASE/soft）
        Crossfade(
            targetState = current_tab_key,
            animationSpec = tween(motion.BASE, easing = motion.soft),
            label = "homeTab",
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding_values.calculateBottomPadding())
        ) { tab ->
            when {
                tab == home_tab_key_projects -> projects_page(
                    on_new_project = on_new_project,
                    on_open_project = on_open_project,
                    on_terminal = on_terminal,
                    recent_projects = recent_projects,
                    on_project_click = on_project_click,
                    on_project_copy = on_project_copy,
                    on_project_delete = on_project_delete,
                    on_project_export = on_project_export,
                    plugin_cards = plugin_cards
                )
                tab == home_tab_key_settings -> Box(Modifier.statusBarsPadding()) {
                    settings_tab_page(
                        on_theme_click = on_theme_click,
                        on_editor_theme_click = on_editor_theme_click,
                        on_editor_click = on_editor_click,
                        on_ai_settings_click = on_ai_settings_click,
                        on_about_click = on_about_click,
                        on_feedback_click = on_feedback_click,
                        on_tools_click = on_tools,
                        on_plugins_click = on_plugins,
                        on_open_plugin_settings = on_open_plugin_settings
                    )
                }
                else -> {
                    val tab_def = plugin_tabs.firstOrNull { plugin_home_tab_key(it) == tab }
                    if (tab_def != null) {
                        Box(Modifier.statusBarsPadding()) {
                            plugin_home_tab_content(tab_def)
                        }
                    }
                }
            }
        }
    }
}

/** 渲染插件注册的首页页签：为页签所属插件构建 HOME_TAB 容器的视图作用域并挂载其插件视图。 */
@Composable
private fun plugin_home_tab_content(tab: home_tab_def) {
    val context = LocalContext.current
    val scope = remember(tab.key) {
        plugin_self_of(tab.owner)?.let { plugin ->
            plugin_view_scope(
                plugin = plugin,
                project = editor_project_holder.current,
                input = null,
                activity = context as? Activity,
                container = com.jmwl.gostudio.pluginapi.UiContainers.HOME_TAB,
                on_title = {},
                on_close = {}
            )
        }
    }
    if (scope != null) {
        plugin_view_host(tab.owner, tab.view, scope, on_unavailable = {})
    }
}

/** 「项目」页 —— 逐段移植 CodeAssist ProjectPickerScreen：折叠大标题 + 卡片流 + 项目卡列表。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun projects_page(
    on_new_project: () -> Unit,
    on_open_project: () -> Unit,
    on_terminal: () -> Unit,
    recent_projects: List<recent_project>,
    on_project_click: (recent_project) -> Unit,
    on_project_copy: (recent_project) -> Unit,
    on_project_delete: (recent_project) -> Unit,
    on_project_export: (recent_project, Uri) -> Unit,
    plugin_cards: List<home_card_def>
) {
    val context = LocalContext.current
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val coroutine_scope = rememberCoroutineScope()
    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LargeTopAppBar(
                title = { Text("项目") },
                // 容器色与正文 background 统一，消除顶栏白/灰分界线
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
                actions = {
                    IconButton(onClick = on_terminal) {
                        Icon(Icons.Default.Terminal, contentDescription = "终端")
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 主操作卡打头（NewProjectCard）
                new_project_card(on_click = on_new_project)
                // 导入项目（CodeAssist ImportGradleCard 同款描边卡）
                outlined_action_card(Icons.Default.FolderOpen, "导入项目", "从文件管理器导入项目目录或 ZIP 压缩包", on_open_project)
                plugin_cards.forEach { card ->
                    outlined_action_card(
                        icon = host_icon_registry.icon(card.icon) ?: Icons.Default.Extension,
                        title = card.title,
                        subtitle = card.description
                    ) {
                        coroutine_scope.launch {
                            val launched = plugin_command_launcher.launch(card.owner, card.command, editor_project_holder.current)
                            if (!launched) {
                                app_toast.show(context, "插件未就绪", app_toast.LENGTH_SHORT)
                            }
                        }
                    }
                }

                if (recent_projects.isEmpty()) {
                    // 空状态：图标 + 双行引导（替代单行灰字）
                    Column(
                        Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier.size(52.dp)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Folder, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.outline)
                        }
                        Text(
                            "还没有项目",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "点上方「新建项目」开始你的第一个 Go 项目",
                            color = MaterialTheme.colorScheme.outline,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    section_label("最近项目", count = recent_projects.size)

                    // 长按操作菜单 / 删除确认 / 导出目标选择
                    var menu_project by remember { mutableStateOf<recent_project?>(null) }
                    var confirm_delete_project by remember { mutableStateOf<recent_project?>(null) }
                    var export_project by remember { mutableStateOf<recent_project?>(null) }

                    val export_launcher = rememberLauncherForActivityResult(
                        ActivityResultContracts.CreateDocument("application/zip")
                    ) { uri ->
                        val project = export_project
                        export_project = null
                        if (uri != null && project != null) on_project_export(project, uri)
                    }

                    recent_projects.forEachIndexed { i, project ->
                        project_card(
                            project = project,
                            delay_millis = i * 50,
                            on_open = { on_project_click(project) },
                            on_long_click = { menu_project = project }
                        )
                    }

                    menu_project?.let { project ->
                        project_actions_sheet(
                            project = project,
                            on_copy = {
                                menu_project = null
                                on_project_copy(project)
                            },
                            on_delete = {
                                menu_project = null
                                confirm_delete_project = project
                            },
                            on_export = {
                                menu_project = null
                                export_project = project
                                export_launcher.launch(project.name + ".zip")
                            },
                            on_dismiss = { menu_project = null }
                        )
                    }

                    confirm_delete_project?.let { project ->
                        AlertDialog(
                            onDismissRequest = { confirm_delete_project = null },
                            title = { Text("删除项目") },
                            text = { Text("将删除项目目录及全部内容：\n${project.path}") },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirm_delete_project = null
                                    on_project_delete(project)
                                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirm_delete_project = null }) { Text("取消") }
                            }
                        )
                    }
                }
            }
        }
    }
}

/** 主操作卡（CodeAssist NewProjectCard 原样）：primaryContainer 填充 + primary 图标块。 */
@Composable
private fun new_project_card(on_click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .press_scale(interaction)
            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(18.dp))
            .clickable(interaction, indication = null, onClick = on_click)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(52.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Add, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        Column(Modifier.weight(1f)) {
            Text(
                "新建项目",
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "创建一个新的 Go 项目",
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/** 导入项目描边卡（CodeAssist ImportGradleCard 原样）：surface 底 + outlineVariant 描边。 */
@Composable
private fun outlined_action_card(
    icon: ImageVector,
    title: String,
    subtitle: String,
    on_click: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .press_scale(interaction)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(18.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .clickable(interaction, indication = null, onClick = on_click)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
    }
}

/** 分组小标题（CodeAssist SectionLabel 原样）：大写字标签 + 计数胶囊。 */
@Composable
private fun section_label(text: String, count: Int? = null) {
    Row(
        Modifier.padding(start = 2.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text.uppercase(),
            color = MaterialTheme.colorScheme.outline,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (count != null) {
            Box(
                Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(999.dp))
                    .padding(horizontal = 7.dp, vertical = 1.dp),
            ) {
                Text(
                    count.toString(),
                    color = MaterialTheme.colorScheme.outline,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/** 项目卡：错峰滑入 + 头像（App 界面项目用自身 icon.png）+ 版本胶囊；长按弹操作菜单。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun project_card(
    project: recent_project,
    delay_millis: Int,
    on_open: () -> Unit,
    on_long_click: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .entrance_slide_up(delay_millis)
            .fillMaxWidth()
            .press_scale(interaction)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(18.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = on_open,
                onLongClick = on_long_click
            )
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val icon_bitmap = remember_project_icon_bitmap(project.icon_path)
        val kind_icon = remember(project.template, project.path) {
            val kind = com.jmwl.gostudio.project.project_kind_resolver.resolve(
                java.io.File(project.path), project.template
            )
            kind.icon?.let { com.jmwl.gostudio.plugins.host.host_icon_registry.icon(it) }
        }
        when {
            icon_bitmap != null -> project_icon_image(icon_bitmap, size = 54.dp, corner = 14.dp)
            kind_icon != null -> Box(
                Modifier.size(54.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    kind_icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(24.dp)
                )
            }
            else -> Box(
                Modifier.size(54.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    project.name.take(1).uppercase().ifBlank { "G" },
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                project.name,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // 上次打开时间独占一行（CA：clock + 相对时间）
            if (project.last_opened.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Default.Schedule, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(
                        project.last_opened,
                        color = MaterialTheme.colorScheme.outline,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            // 类型标签（CA：Android 绿胶囊；GoStudio：Go 青胶囊 + 路径尾段，尾段与项目名重复时省略）
            val path_tail = project.path.substringAfterLast('/')
            if (project.go_version.isNotBlank() || (path_tail.isNotBlank() && path_tail != project.name)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (project.go_version.isNotBlank()) {
                        Row(
                            Modifier
                                .background(Color(0xFF00ACD8).copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Default.Code, null, Modifier.size(12.dp), tint = Color(0xFF0087A8))
                            Text(
                                "Go ${project.go_version}",
                                color = Color(0xFF0087A8),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    if (path_tail.isNotBlank() && path_tail != project.name) {
                        Text(
                            path_tail,
                            color = MaterialTheme.colorScheme.outline,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
    }
}

/** 「设置」页：设置列表主体。 */
@Composable
private fun settings_tab_page(
    on_theme_click: () -> Unit,
    on_editor_theme_click: () -> Unit,
    on_editor_click: () -> Unit,
    on_ai_settings_click: () -> Unit,
    on_about_click: () -> Unit,
    on_feedback_click: () -> Unit,
    on_tools_click: () -> Unit,
    on_plugins_click: () -> Unit,
    on_open_plugin_settings: (String) -> Unit
) {
    main_settings_content(
        on_theme_click = on_theme_click,
        on_editor_theme_click = on_editor_theme_click,
        on_editor_click = on_editor_click,
        on_ai_click = on_ai_settings_click,
        on_about_click = on_about_click,
        on_feedback_click = on_feedback_click,
        on_tools_click = on_tools_click,
        on_plugins_click = on_plugins_click,
        on_open_plugin_settings = on_open_plugin_settings
    )
}


/** 项目长按操作菜单：复制 / 删除 / 导出。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun project_actions_sheet(
    project: recent_project,
    on_copy: () -> Unit,
    on_delete: () -> Unit,
    on_export: () -> Unit,
    on_dismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = on_dismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                project.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                project.path,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp, bottom = 14.dp)
            )
            project_action_item(Icons.Default.ContentCopy, "复制项目", "复制到同目录副本", on_copy)
            project_action_item(Icons.Default.FileDownload, "导出项目", "打包为 ZIP 保存", on_export)
            project_action_item(Icons.Default.Delete, "删除项目", "删除目录并移出最近列表", on_delete, destructive = true)
        }
    }
}

@Composable
private fun project_action_item(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    destructive: Boolean = false
) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = tint)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}
