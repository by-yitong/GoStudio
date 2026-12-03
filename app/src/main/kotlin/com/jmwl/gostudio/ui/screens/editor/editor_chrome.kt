package com.jmwl.gostudio.ui.screens.editor

import android.view.ViewGroup
import android.widget.FrameLayout
import com.jmwl.gostudio.editor.model.editor_tab_item

import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.luminance
import com.jmwl.gostudio.ui.screens.editor.editor_file_icon_res
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.theme.motion
import io.github.rosemoe.sora.widget.CodeEditor

private const val TAB_LIFT_SCALE = 1.06f

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun editor_tabs_bar(
    tabs: List<editor_tab_item>,
    selected_tab_path: String?,
    toolbar_visible: Boolean,
    on_toggle_toolbar: () -> Unit,
    on_select_tab: (String) -> Unit,
    on_pin_tab: (String) -> Unit,
    on_close_tab: (String) -> Unit,
    on_close_other_tabs: (String) -> Unit,
    on_close_all_tabs: () -> Unit,
    modifier: Modifier = Modifier,
    on_reorder_tabs: (List<String>) -> Unit = {}
) {
    val colors = app_theme_provider.colors
    val outline = MaterialTheme.colorScheme.outlineVariant
    val card_shape = RoundedCornerShape(8.dp)
    val view = LocalView.current
    val density = LocalDensity.current
    val tab_spacing_px = with(density) { 4.dp.roundToPx() }
    val tab_row_start_px = with(density) { 6.dp.roundToPx() }
    val tab_edge_px = with(density) { 48.dp.roundToPx() }
    val tab_scroll_step_px = with(density) { 6.dp.roundToPx() }
    val tab_scroll = rememberScrollState()
    val tab_paths = tabs.map { it.path }
    var tab_order by remember(tabs) { mutableStateOf(tab_paths) }
    var moving_tab by remember { mutableStateOf<String?>(null) }
    var moved_tab by remember { mutableStateOf(false) }
    var drag_offset by remember { mutableFloatStateOf(0f) }
    val tab_widths = remember { mutableStateMapOf<String, Int>() }
    var tab_row_width_px by remember { mutableIntStateOf(0) }
    val ordered_tabs = tab_order.mapNotNull { path -> tabs.firstOrNull { it.path == path } } +
        tabs.filter { it.path !in tab_order }

    LaunchedEffect(moving_tab) {
        val moving = moving_tab ?: return@LaunchedEffect
        while (moving_tab == moving) {
            withFrameNanos { }
            val width = tab_widths[moving] ?: 0
            val left = tab_slot_x(tab_order, tab_widths, moving, tab_spacing_px, tab_row_start_px) + drag_offset - tab_scroll.value
            val step = when {
                left + width > tab_row_width_px - tab_edge_px && tab_scroll.canScrollForward -> tab_scroll_step_px.toFloat()
                left < tab_edge_px && tab_scroll.canScrollBackward -> -tab_scroll_step_px.toFloat()
                else -> 0f
            }
            if (step != 0f) {
                val scrolled = tab_scroll.scrollBy(step)
                val shift = tab_drag_shift(tab_order, tab_order.map { tab_widths[it] ?: 0 }, moving, drag_offset + scrolled, tab_spacing_px)
                tab_order = shift.order
                drag_offset = shift.offset
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.editor_bg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = on_toggle_toolbar
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (toolbar_visible) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (toolbar_visible) "隐藏工具栏" else "显示工具栏",
                    tint = colors.editor_tab_add_icon,
                    modifier = Modifier.size(18.dp)
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(tab_scroll)
                    .onSizeChanged { tab_row_width_px = it.width }
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (tabs.isEmpty()) {
                    Text(
                        text = "未打开任何文件",
                        color = colors.editor_tab_unselected_content,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                ordered_tabs.forEach { tab ->
                    val selected = tab.path == selected_tab_path
                    val lifting = moving_tab == tab.path
                    val text_color = if (selected) colors.editor_tab_selected_text else colors.editor_tab_unselected_content
                    val card_border = if (selected) {
                        BorderStroke(1.dp, colors.title_highlight.copy(alpha = 0.48f))
                    } else {
                        null
                    }
                    var menu_expanded by remember(tab.path) { mutableStateOf(false) }
                    val reveal_request = remember(tab.path) { BringIntoViewRequester() }
                    LaunchedEffect(selected) {
                        if (selected) reveal_request.bringIntoView()
                    }

                    Box(
                        modifier = Modifier
                            .bringIntoViewRequester(reveal_request)
                            .fillMaxHeight()
                            .zIndex(if (lifting) 1f else 0f)
                            .graphicsLayer {
                                if (lifting) {
                                    scaleX = TAB_LIFT_SCALE
                                    scaleY = TAB_LIFT_SCALE
                                }
                            }
                            .offset { IntOffset(if (lifting) drag_offset.roundToInt() else 0, 0) }
                            .onSizeChanged { if (it.width > 0) tab_widths[tab.path] = it.width }
                            .pointerInput(tab_paths) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        view.performHapticFeedback(
                                            HapticFeedbackConstants.LONG_PRESS,
                                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                                        )
                                        moved_tab = false
                                        moving_tab = tab.path
                                        drag_offset = 0f
                                    },
                                    onDragEnd = {
                                        moving_tab = null
                                        when {
                                            !moved_tab -> menu_expanded = true
                                            tab_order != tab_paths -> on_reorder_tabs(tab_order)
                                        }
                                    },
                                    onDragCancel = { moving_tab = null },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        moved_tab = moved_tab || abs(amount.x) > 0.5f
                                        val shift = tab_drag_shift(
                                            tab_order,
                                            tab_order.map { tab_widths[it] ?: 0 },
                                            tab.path,
                                            drag_offset + amount.x,
                                            tab_spacing_px
                                        )
                                        tab_order = shift.order
                                        drag_offset = shift.offset
                                    }
                                )
                            }
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    if (!selected) on_select_tab(tab.path)
                                }
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .widthIn(min = 104.dp, max = 230.dp)
                                .height(28.dp)
                                .background(
                                    color = if (selected) colors.editor_tab_selected_bg else Color.Transparent,
                                    shape = card_shape
                                )
                                .then(card_border?.let { Modifier.border(it, card_shape) } ?: Modifier)
                                .clip(card_shape)
                                .padding(start = 9.dp, end = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (tab.pinned) {
                                Icon(
                                    imageVector = Icons.Default.PushPin,
                                    contentDescription = "已置顶",
                                    tint = colors.editor_icon,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }

                            Image(
                                painter = painterResource(editor_file_icon_res(tab.title, colors.editor_bg.luminance() < 0.5f)),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )

                            Text(
                                text = tab.title,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = text_color,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .weight(1f, fill = false)
                                    .widthIn(max = 128.dp)
                            )

                            if (tab.has_changes) {
                                Box(
                                    modifier = Modifier
                                        .padding(start = 7.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(colors.editor_tab_selected_icon)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .padding(start = 3.dp)
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        enabled = !tab.pinned
                                    ) { on_close_tab(tab.path) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "关闭 ${tab.title}",
                                    tint = if (tab.pinned) colors.editor_tab_unselected_content.copy(alpha = 0.35f) else colors.editor_tab_unselected_content,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }

                        editor_dropdown_menu(
                            expanded = menu_expanded,
                            on_dismiss_request = { menu_expanded = false }
                        ) {
                            editor_menu_item(
                                icon = Icons.Default.PushPin,
                                label = if (tab.pinned) "取消置顶" else "置顶"
                            ) {
                                menu_expanded = false
                                on_pin_tab(tab.path)
                            }
                            Spacer(Modifier.height(4.dp))
                            editor_menu_item(
                                icon = Icons.Default.Close,
                                label = "关闭当前",
                                enabled = !tab.pinned
                            ) {
                                menu_expanded = false
                                on_close_tab(tab.path)
                            }
                            editor_menu_item(
                                icon = Icons.Default.Close,
                                label = "关闭其他",
                                enabled = tabs.any { it.path != tab.path && !it.pinned }
                            ) {
                                menu_expanded = false
                                on_close_other_tabs(tab.path)
                            }
                            editor_menu_item(
                                icon = Icons.Default.Close,
                                label = "关闭全部",
                                enabled = tabs.any { !it.pinned }
                            ) {
                                menu_expanded = false
                                on_close_all_tabs()
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 工作区顶栏：抽屉切换 · 项目名 · 运行/停止 · AI · 只读 · 更多菜单。
 * 项目动作与「更多」位置的菜单项合并在更多菜单里(项目动作排最前,同一命令只出现一次)。
 * 菜单项与条件按钮一律来自注册表(builtin + 插件),点击经 run_menu_command 派发。
 */
@Composable
fun editor_top_bar(
    project_name: String,
    read_only: Boolean,
    has_open_file: Boolean,
    on_toggle_drawer: () -> Unit,
    drawer_fraction: () -> Float = { 0f },
    on_build: () -> Unit,
    on_run: () -> Unit,
    show_run_build: Boolean = true,
    can_go_back: Boolean = false,
    on_go_back: () -> Unit = {},
    build_running: Boolean,
    build_stopping: Boolean,
    on_toggle_read_only: () -> Unit = {},
    on_open_ai: () -> Unit = {},
    show_ai_button: Boolean = true,
    plugin_task_running: Boolean = false,
    on_stop_plugin_tasks: () -> Unit = {},
    toolbar_commands: List<com.jmwl.gostudio.pluginruntime.command_def> = emptyList(),
    project_action_commands: List<com.jmwl.gostudio.pluginruntime.command_def> = emptyList(),
    more_commands: List<com.jmwl.gostudio.pluginruntime.command_def> = emptyList(),
    tools: List<com.jmwl.gostudio.ui.dialogs.editor.editor_tool_entry> = emptyList(),
    on_run_command: (com.jmwl.gostudio.pluginruntime.command_def) -> Unit = {},
    on_open_tool: (com.jmwl.gostudio.ui.dialogs.editor.editor_tool_entry) -> Unit = {}
) {
    val colors = app_theme_provider.colors
    val accent = MaterialTheme.colorScheme.primary
    var more_menu_open by remember { mutableStateOf(false) }
    val merged_more_commands = remember(project_action_commands, more_commands) {
        (project_action_commands + more_commands).distinctBy { it.key }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.editor_bg,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            editor_sidebar_toggle_button(
                fraction = drawer_fraction,
                on_click = on_toggle_drawer
            )

            Text(
                text = project_name,
                color = colors.editor_text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            )

            toolbar_commands.forEach { command ->
                editor_top_bar_icon_button(
                    icon = editor_command_icon(command),
                    content_description = command.title,
                    tint = colors.editor_toolbar_icon,
                    on_click = { on_run_command(command) }
                )
            }

            if (can_go_back) {
                editor_top_bar_icon_button(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    content_description = "返回上一处",
                    tint = colors.editor_toolbar_icon,
                    on_click = on_go_back
                )
            }

            when {
                build_running && show_run_build -> editor_top_bar_icon_button(
                    icon = Icons.Default.Stop,
                    content_description = if (build_stopping) "正在停止" else "停止",
                    tint = colors.danger,
                    on_click = on_build
                )
                plugin_task_running -> editor_top_bar_icon_button(
                    icon = Icons.Default.Stop,
                    content_description = "停止插件任务",
                    tint = colors.danger,
                    on_click = on_stop_plugin_tasks
                )
                show_run_build -> editor_top_bar_icon_button(
                    icon = Icons.Default.PlayArrow,
                    content_description = "运行",
                    tint = accent,
                    on_click = on_run
                )
            }

            if (show_ai_button) {
                editor_top_bar_icon_button(
                    icon = Icons.Default.AutoAwesome,
                    content_description = "AI 助手",
                    tint = colors.editor_toolbar_icon,
                    on_click = on_open_ai
                )
            }

            // 只读切换：眼睛图标（开启时高亮），原在「更多」菜单里
            editor_top_bar_icon_button(
                icon = if (read_only) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                content_description = if (read_only) "退出只读模式" else "切换只读模式",
                tint = if (read_only) accent else colors.editor_toolbar_icon,
                on_click = on_toggle_read_only
            )

            Box {
                editor_top_bar_icon_button(
                    icon = Icons.Default.MoreVert,
                    content_description = "更多",
                    tint = colors.editor_toolbar_icon,
                    on_click = { more_menu_open = true }
                )
                editor_dropdown_menu(
                    expanded = more_menu_open,
                    on_dismiss_request = { more_menu_open = false },
                    pivot_x = 1f
                ) {
                    merged_more_commands.forEach { command ->
                        editor_menu_item(
                            icon = editor_command_icon(command),
                            label = command.title
                        ) {
                            more_menu_open = false
                            on_run_command(command)
                        }
                    }
                    if (merged_more_commands.isNotEmpty() && tools.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                    }
                    tools.forEach { tool ->
                        editor_menu_item(
                            icon = editor_plugin_item_icon(tool.icon),
                            label = tool.name
                        ) {
                            more_menu_open = false
                            on_open_tool(tool)
                        }
                    }
                }
            }
        }
    }
}

internal fun editor_dropdown_mounted(previously_mounted: Boolean, expanded: Boolean): Boolean =
    previously_mounted || expanded

@Composable
private fun BoxScope.editor_dropdown_menu(
    expanded: Boolean,
    on_dismiss_request: () -> Unit,
    pivot_x: Float = 0f,
    content: @Composable ColumnScope.() -> Unit
) {
    var anchor_height_px by remember { mutableIntStateOf(0) }
    Spacer(
        modifier = Modifier
            .matchParentSize()
            .onSizeChanged { anchor_height_px = it.height }
    )

    var mounted by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) { mounted = editor_dropdown_mounted(mounted, expanded) }
    if (!mounted) return

    val gap_px = with(LocalDensity.current) { 6.dp.roundToPx() }
    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
    LaunchedEffect(expanded) { visibility.targetState = expanded }
    LaunchedEffect(visibility.currentState, visibility.targetState) {
        if (!visibility.targetState && visibility.isIdle) mounted = false
    }
    val transform_origin = TransformOrigin(pivot_x, 0f)
    val shape = RoundedCornerShape(16.dp)

    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(0, anchor_height_px + gap_px),
        onDismissRequest = on_dismiss_request,
        properties = PopupProperties(focusable = true)
    ) {
        AnimatedVisibility(
            visibleState = visibility,
            enter = fadeIn(tween(motion.FAST, easing = motion.soft)) +
                expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = tween(motion.FAST, easing = motion.soft)
                ) +
                scaleIn(
                    initialScale = 0.94f,
                    transformOrigin = transform_origin,
                    animationSpec = tween(motion.FAST, easing = motion.soft)
                ),
            exit = fadeOut(tween(motion.FAST / 2, easing = motion.soft)) +
                shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = tween(motion.FAST, easing = motion.soft)
                ) +
                scaleOut(
                    targetScale = 0.94f,
                    transformOrigin = transform_origin,
                    animationSpec = tween(motion.FAST, easing = motion.soft)
                )
        ) {
            Surface(
                modifier = Modifier.border(
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    shape
                ),
                shape = shape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 0.dp,
                shadowElevation = 14.dp
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 196.dp, max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun editor_menu_item(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    enabled: Boolean = true,
    on_click: () -> Unit
) {
    val menu_text = MaterialTheme.colorScheme.onSurface
    val text_color = when {
        !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        active -> MaterialTheme.colorScheme.primary
        else -> menu_text
    }
    val icon_tint = when {
        !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        active -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                color = text_color,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        },
        leadingIcon = {
            Icon(icon, null, Modifier.size(16.dp), tint = icon_tint)
        },
        enabled = enabled,
        onClick = on_click
    )
}

@Composable
private fun editor_top_bar_icon_button(
    icon: ImageVector,
    content_description: String,
    tint: Color,
    on_click: () -> Unit,
    enabled: Boolean = true
) {
    editor_header_icon_button(on_click = on_click, enabled = enabled) {
        Icon(
            imageVector = icon,
            contentDescription = content_description,
            tint = if (enabled) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun editor_header_icon_button(
    on_click: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val colors = app_theme_provider.colors
    val interaction_source = remember { MutableInteractionSource() }
    val pressed by interaction_source.collectIsPressedAsState()
    val background by animateColorAsState(
        targetValue = if (pressed) colors.editor_sidebar_selected_bg else Color.Transparent,
        animationSpec = if (pressed) snap() else tween(motion.FAST, easing = motion.soft),
        label = "header_icon_button_background"
    )
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .clickable(
                interactionSource = interaction_source,
                indication = null,
                enabled = enabled,
                onClick = on_click
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * 抽屉切换按钮：一枚「迷你屏幕」图标，线框内的分隔线即抽屉边缘——
 * 随抽屉开度 0→1 向右滑动并染上主色（手势拖动抽屉时图标实时跟随）。
 * 移植自 CodeAssist SidebarToggleButton；fraction 以 lambda 传入、
 * 仅在绘制阶段读取，抽屉动画不会触发顶栏重组。
 */
@Composable
private fun editor_sidebar_toggle_button(
    fraction: () -> Float,
    on_click: () -> Unit
) {
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    editor_header_icon_button(on_click = on_click) {
        Canvas(modifier = Modifier.size(width = 19.dp, height = 15.dp)) {
            val f = fraction().coerceIn(0f, 1f)
            val stroke = 1.5.dp.toPx()
            val inset = stroke / 2f
            val corner = CornerRadius(3.5.dp.toPx())
            // 分隔线 = 抽屉边缘：随开度右移（风格化的行程，保证 19dp 内可读）
            val divider = inset + (size.width - 2 * inset) * (0.34f + 0.30f * f)
            val frame = Path().apply {
                addRoundRect(
                    RoundRect(
                        inset,
                        inset,
                        size.width - inset,
                        size.height - inset,
                        corner
                    )
                )
            }
            clipPath(frame) {
                drawRect(
                    color = lerp(outline.copy(alpha = 0.32f), accent, f),
                    topLeft = Offset(inset, inset),
                    size = Size(divider - inset, size.height - 2 * inset)
                )
            }
            drawRoundRect(
                color = outline,
                topLeft = Offset(inset, inset),
                size = Size(size.width - 2 * inset, size.height - 2 * inset),
                cornerRadius = corner,
                style = Stroke(stroke)
            )
            drawLine(outline, Offset(divider, inset), Offset(divider, size.height - inset), stroke)
        }
    }
}

@Composable
fun code_editor_panel(
    editor: CodeEditor,
    modifier: Modifier = Modifier,
    on_focus_change: (Boolean) -> Unit = {}
) {
    val current_on_focus_change by rememberUpdatedState(on_focus_change)

    DisposableEffect(editor) {
        editor.setOnFocusChangeListener { _, has_focus ->
            current_on_focus_change(has_focus)
        }
        current_on_focus_change(editor.isFocused)
        onDispose {
            editor.setOnFocusChangeListener(null)
        }
    }

    AndroidView(
        factory = { context ->
            FrameLayout(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        modifier = modifier,
        update = { container ->
            if (editor.parent !== container) {
                (editor.parent as? ViewGroup)?.removeView(editor)
                container.removeAllViews()
                container.addView(
                    editor,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
            current_on_focus_change(editor.isFocused)
        }
    )
}
