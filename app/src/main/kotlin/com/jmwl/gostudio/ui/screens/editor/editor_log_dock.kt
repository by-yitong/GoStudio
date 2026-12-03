package com.jmwl.gostudio.ui.screens.editor

import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.lsp.gopls.gopls_diagnostic
import com.jmwl.gostudio.pluginruntime.view_def
import com.jmwl.gostudio.ui.theme.app_colors
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.theme.motion
import com.jmwl.gostudio.ui.toast.app_toast
import kotlin.math.abs

internal enum class editor_log_dock_level { COLLAPSED, HALF, EXPANDED }

private val editor_log_dock_bar_height = 36.dp
private val editor_log_dock_top_margin = 16.dp
private val editor_log_dock_header_height = 46.dp

internal fun editor_log_dock_height(
    level: editor_log_dock_level,
    area_px: Float,
    collapsed_px: Float,
    margin_px: Float
): Float {
    val widest = (area_px - margin_px).coerceAtLeast(collapsed_px)
    return when (level) {
        editor_log_dock_level.COLLAPSED -> collapsed_px
        editor_log_dock_level.HALF -> collapsed_px + (widest - collapsed_px) * 0.5f
        editor_log_dock_level.EXPANDED -> widest
    }
}

internal fun editor_log_dock_level_for(
    height_px: Float,
    area_px: Float,
    collapsed_px: Float,
    margin_px: Float
): editor_log_dock_level {
    val levels = editor_log_dock_level.entries
    return levels.minBy { level ->
        abs(editor_log_dock_height(level, area_px, collapsed_px, margin_px) - height_px)
    }
}

@Composable
internal fun editor_log_dock(
    state: editor_output_panel_state,
    plugin_views: List<view_def>,
    on_plugin_unavailable: () -> Unit,
    file_name: String?,
    diagnostics: List<gopls_diagnostic>,
    on_diagnostic_click: (gopls_diagnostic) -> Unit,
    on_ai_fix_diagnostics: () -> Unit,
    show_ai_fix: Boolean,
    on_height_change: (Float) -> Unit,
    hidden: Boolean = false,
    on_line_click: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    collect_plugin_output_lines(state)
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    var area_px by remember { mutableFloatStateOf(0f) }
    var height_px by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var settle_tick by remember { mutableIntStateOf(0) }
    val collapsed_px = with(density) { editor_log_dock_bar_height.toPx() }
    val margin_px = with(density) { editor_log_dock_top_margin.toPx() }
    val widest_px = area_px.takeIf { it > 0f }?.let { (it - margin_px).coerceAtLeast(collapsed_px) } ?: collapsed_px

    fun target_px() = editor_log_dock_height(state.dock_level, area_px, collapsed_px, margin_px)

    LaunchedEffect(state.dock_level, settle_tick, area_px) {
        if (dragging || area_px <= 0f) return@LaunchedEffect
        val target = target_px()
        if (height_px <= 0f || abs(target - height_px) < 1f) {
            height_px = target
        } else {
            animate(
                initialValue = height_px,
                targetValue = target,
                animationSpec = tween(motion.BASE, easing = motion.quiet)
            ) { value, _ -> height_px = value }
        }
    }
    LaunchedEffect(height_px, hidden) { on_height_change(if (hidden) 0f else height_px) }

    fun Modifier.draggable_height(): Modifier = pointerInput(area_px) {
        detectDragGestures(
            onDragStart = { dragging = true },
            onDragEnd = {
                dragging = false
                state.dock_level = editor_log_dock_level_for(height_px, area_px, collapsed_px, margin_px)
                settle_tick++
            },
            onDragCancel = {
                dragging = false
                settle_tick++
            }
        ) { change, amount ->
            change.consume()
            height_px = (height_px - amount.y).coerceIn(collapsed_px, widest_px)
        }
    }

    val open = state.dock_level != editor_log_dock_level.COLLAPSED || dragging
    val selected_view = plugin_views.firstOrNull {
        plugin_view_tab_key(it.owner, it.id) == state.selected_tab
    }
    LaunchedEffect(selected_view, state.selected_tab) {
        val is_builtin_key = editor_output_tab.entries.any { it.key == state.selected_tab }
        if (selected_view == null && !is_builtin_key && state.selected_tab != editor_log_dock_tab_problems) {
            state.selected_tab = editor_output_tab.Log.key
        }
    }
    val lines = remember(state.selected_tab, state.output_revision) {
        when (state.selected_tab) {
            editor_output_tab.Output.key -> state.output_lines.toList()
            editor_output_tab.Log.key -> state.log_lines.toList() + state.plugin_lines.toList()
            else -> emptyList()
        }
    }
    val all_lines = remember(state.output_revision) {
        state.output_lines.toList() + state.log_lines.toList() + state.plugin_lines.toList()
    }
    val output_errors = remember(state.output_revision) { state.error_count_of(editor_output_tab.Output.key) }
    val log_errors = remember(state.output_revision) { state.error_count_of(editor_output_tab.Log.key) }
    val error_count = output_errors + log_errors
    val diagnostic_errors = diagnostics.count { it.severity == 1 }
    val selected_title = selected_view?.title ?: state.selected_tab_title()

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { area_px = it.height.toFloat() }
    ) {
        if (!hidden) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(with(density) { height_px.coerceAtLeast(0f).toDp() })
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .draggable_height(),
                color = editor_log_dock_surface_color(colors),
                tonalElevation = 0.dp,
                shadowElevation = 10.dp
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (open) {
                        editor_log_dock_header(
                            state = state,
                            plugin_views = plugin_views,
                            output_errors = output_errors,
                            log_errors = log_errors,
                            diagnostic_errors = diagnostic_errors,
                            on_copy = { copy_editor_output(context, selected_title, state.selected_tab_text()) },
                            on_share = { share_editor_output_text(context, selected_title, state.selected_tab_text()) },
                            on_clear = { state.clear_selected_tab() },
                            on_collapse = { state.dock_level = editor_log_dock_level.COLLAPSED }
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            when {
                                state.selected_tab == editor_log_dock_tab_problems -> editor_errors_panel(
                                    file_name = file_name,
                                    diagnostics = diagnostics,
                                    on_diagnostic_click = on_diagnostic_click,
                                    on_ai_fix_all = on_ai_fix_diagnostics,
                                    show_ai_fix = show_ai_fix,
                                    modifier = Modifier.fillMaxSize()
                                )
                                selected_view != null -> editor_plugin_view_content(
                                    owner = selected_view.owner,
                                    view_id = selected_view.id,
                                    on_unavailable = on_plugin_unavailable,
                                    modifier = Modifier.fillMaxSize()
                                )
                                lines.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = if (state.selected_tab == editor_output_tab.Output.key) {
                                            "还没有输出,运行或构建后这里会显示详细日志"
                                        } else {
                                            "还没有日志"
                                        },
                                        color = colors.editor_hint,
                                        fontSize = 13.sp
                                    )
                                }
                                else -> editor_log_dock_lines(
                                    lines = lines,
                                    revision = state.output_revision,
                                    on_line_click = on_line_click,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    } else {
                        editor_log_dock_bar(
                            preview = all_lines.lastOrNull { it.text.isNotBlank() }?.text ?: "日志",
                            running = state.task_running || state.plugin_task_running,
                            error_count = error_count,
                            diagnostic_errors = diagnostic_errors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(editor_log_dock_bar_height)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { state.dock_level = editor_log_dock_level.HALF }
                        )
                    }
                }
            }
        }
    }
}

internal fun editor_log_dock_surface_color(colors: app_colors): Color =
    colors.editor_panel_overlay.compositeOver(colors.editor_bg)

internal const val editor_log_dock_tab_problems = "problems"

internal fun editor_output_panel_state.selected_tab_title(): String = when (selected_tab) {
    editor_output_tab.Output.key -> editor_output_tab.Output.title
    editor_log_dock_tab_problems -> "问题"
    else -> editor_output_tab.Log.title
}

@Composable
private fun editor_log_dock_header(
    state: editor_output_panel_state,
    plugin_views: List<view_def>,
    output_errors: Int,
    log_errors: Int,
    diagnostic_errors: Int,
    on_copy: () -> Unit,
    on_share: () -> Unit,
    on_clear: () -> Unit,
    on_collapse: () -> Unit
) {
    val colors = app_theme_provider.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(width = 32.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(colors.editor_hint.copy(alpha = 0.5f))
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(editor_log_dock_header_height - 16.dp)
                .padding(start = 8.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                editor_log_dock_tab(
                    label = editor_output_tab.Output.title,
                    badge = output_errors,
                    selected = state.selected_tab == editor_output_tab.Output.key,
                    on_click = { state.selected_tab = editor_output_tab.Output.key }
                )
                editor_log_dock_tab(
                    label = editor_output_tab.Log.title,
                    badge = log_errors,
                    selected = state.selected_tab == editor_output_tab.Log.key,
                    on_click = { state.selected_tab = editor_output_tab.Log.key }
                )
                editor_log_dock_tab(
                    label = "问题",
                    badge = diagnostic_errors,
                    selected = state.selected_tab == editor_log_dock_tab_problems,
                    on_click = { state.selected_tab = editor_log_dock_tab_problems }
                )
                plugin_views.forEach { view ->
                    val key = plugin_view_tab_key(view.owner, view.id)
                    editor_log_dock_tab(
                        label = view.title,
                        badge = 0,
                        selected = state.selected_tab == key,
                        on_click = { state.selected_tab = key }
                    )
                }
            }
            val problems_tab = state.selected_tab == editor_log_dock_tab_problems
            if (!problems_tab) {
                editor_log_dock_action(Icons.Default.ContentCopy, "复制", on_copy)
                editor_log_dock_action(Icons.Default.Share, "分享", on_share)
                editor_log_dock_action(Icons.Default.DeleteOutline, "清空", on_clear)
            }
            editor_log_dock_action(Icons.Default.ExpandMore, "收起", on_collapse)
        }
    }
}

@Composable
private fun editor_log_dock_tab(label: String, badge: Int, selected: Boolean, on_click: () -> Unit) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) colors.editor_sidebar_selected_bg else Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = on_click
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (selected) colors.editor_tab_selected_text else colors.editor_hint,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
        if (badge > 0) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(text = badge.toString(), color = colors.danger, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun editor_log_dock_action(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, on_click: () -> Unit) {
    val colors = app_theme_provider.colors
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = on_click
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = description, tint = colors.editor_hint, modifier = Modifier.size(18.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun editor_log_dock_lines(
    lines: List<editor_output_line>,
    revision: Int,
    on_line_click: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val list_state = rememberLazyListState()
    var previous_size by remember { mutableIntStateOf(0) }
    LaunchedEffect(revision, lines.size) {
        if (lines.isEmpty()) {
            previous_size = 0
            return@LaunchedEffect
        }
        val last_visible = list_state.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        val follow = previous_size == 0 || (last_visible != null && last_visible >= previous_size - 2)
        if (follow) list_state.scrollToItem(lines.size - 1)
        previous_size = lines.size
    }
    LazyColumn(
        state = list_state,
        modifier = modifier,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)
    ) {
        itemsIndexed(lines) { _, line ->
            val position = remember(line.text) { com.jmwl.gostudio.editor.log_position_in(line.text) }
            val text = if (position == null) {
                AnnotatedString(line.text)
            } else {
                buildAnnotatedString {
                    append(line.text)
                    addStyle(SpanStyle(color = colors.title_highlight), position.start, position.end)
                }
            }
            Text(
                text = text,
                color = when (line.level) {
                    editor_output_line_level.ERROR -> colors.danger
                    editor_output_line_level.WARNING -> colors.warning
                    editor_output_line_level.SUCCESS -> colors.success
                    else -> colors.editor_text
                },
                fontSize = 12.sp,
                lineHeight = 18.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { on_line_click(line.text) },
                        onLongClick = {
                            clipboard.setText(AnnotatedString(line.text))
                            app_toast.show(context, "已复制这一行", app_toast.LENGTH_SHORT)
                        }
                    )
                    .padding(vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun editor_log_dock_bar(
    preview: String,
    running: Boolean,
    error_count: Int,
    diagnostic_errors: Int,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = modifier.padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.KeyboardArrowUp,
            contentDescription = "打开日志",
            tint = colors.editor_hint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        when {
            error_count > 0 -> Text(text = "✕ $error_count", color = colors.danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            running -> Text(text = "运行中", color = colors.title_highlight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            diagnostic_errors > 0 -> Text(text = "问题 $diagnostic_errors", color = colors.danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            else -> Text(text = "日志", color = colors.editor_hint, fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = preview,
            color = colors.editor_text,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun copy_editor_output(context: Context, title: String, text: String) {
    if (text.isBlank()) {
        app_toast.show(context, "没有可复制的内容", app_toast.LENGTH_SHORT)
        return
    }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(title, text))
    app_toast.show(context, "已复制", app_toast.LENGTH_SHORT)
}

private fun share_editor_output_text(context: Context, title: String, text: String) {
    if (text.isBlank()) {
        app_toast.show(context, "没有可分享的内容", app_toast.LENGTH_SHORT)
        return
    }
    val send_intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(send_intent, "分享$title"))
    }
}
