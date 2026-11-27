package com.jmwl.gostudio.ui.screens.editor

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.jmwl.gostudio.ui.theme.app_theme_provider
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal enum class editor_output_tab(val title: String, val key: String) {
    Output("构建输出", "output"),
    Log("IDE日志", "log")
}

internal enum class editor_output_line_level {
    NORMAL,
    INFO,
    WARNING,
    ERROR,
    SUCCESS
}

internal data class editor_output_line(
    val text: String,
    val level: editor_output_line_level = editor_output_line_level.NORMAL,
    val error: Boolean = false
)

private const val editor_output_max_lines = 1000
private val editor_log_time_formatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

internal class editor_output_panel_state {
    var selected_tab by mutableStateOf(editor_output_tab.Output.key)
    var task_running by mutableStateOf(false)
    var task_stopping by mutableStateOf(false)
    var output_revision by mutableStateOf(0)
    val output_lines = mutableStateListOf<editor_output_line>()
    val log_lines = mutableStateListOf<editor_output_line>()

    val plugin_lines = mutableStateListOf<editor_output_line>()

    val plugin_output_seen = HashMap<String, Long>()

    fun append_output(text: String, level: editor_output_line_level = editor_output_line_level.NORMAL) {
        append_lines(output_lines, text, level)
    }

    fun append_log(text: String, level: editor_output_line_level = editor_output_line_level.INFO) {
        val time = LocalTime.now().format(editor_log_time_formatter)
        append_lines(log_lines, "[$time] $text", level)
    }

    fun append_plugin_output(prefix: String, text: String, error: Boolean) {
        append_lines(
            plugin_lines,
            "$prefix: $text",
            if (error) editor_output_line_level.ERROR else editor_output_line_level.NORMAL,
            error = error
        )
    }

    fun clear_plugin_output() {
        plugin_lines.clear()
        output_revision++
    }

    fun clear_output() {
        output_lines.clear()
        output_revision++
    }

    fun clear_selected_tab() {
        when (selected_tab) {
            editor_output_tab.Output.key -> {
                output_lines.clear()
                output_revision++
            }
            editor_output_tab.Log.key -> {
                log_lines.clear()
                plugin_lines.clear()
                output_revision++
            }
            else -> {}
        }
    }

    fun selected_tab_text(): String {
        val lines = when (selected_tab) {
            editor_output_tab.Output.key -> output_lines
            editor_output_tab.Log.key -> log_lines + plugin_lines
            else -> emptyList()
        }
        return lines.joinToString("\n") { line -> line.text }
    }

    private fun append_lines(
        target: MutableList<editor_output_line>,
        text: String,
        level: editor_output_line_level,
        error: Boolean = level == editor_output_line_level.ERROR
    ) {
        text.lineSequence()
            .map { line -> line.trimEnd() }
            .filter { line -> line.isNotBlank() }
            .forEach { line ->
                target.add(editor_output_line(line, level, error))
            }
        if (target.size > editor_output_max_lines) {
            target.subList(0, target.size - editor_output_max_lines).clear()
        }
        output_revision++
    }
}

/**
 * 左侧抽屉「日志」工具面板：构建输出 / IDE 日志 两个内置子页签,
 * 注册表里容器为 editor.output 的插件视图追加为页签(每插件最多 2 个)。
 * 「IDE 日志」里合并显示插件输出通道的行(带「插件名 / 通道名」前缀,错误行错误色)。
 */
@Composable
internal fun editor_log_panel(
    state: editor_output_panel_state,
    plugin_views: List<com.jmwl.gostudio.pluginruntime.view_def>,
    on_plugin_unavailable: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current

    collect_plugin_output_lines(state)

    val selected_view = plugin_views.firstOrNull {
        plugin_view_tab_key(it.owner, it.id) == state.selected_tab
    }
    LaunchedEffect(selected_view, state.selected_tab) {
        val is_builtin_key = editor_output_tab.entries.any { it.key == state.selected_tab }
        if (selected_view == null && !is_builtin_key) {
            state.selected_tab = editor_output_tab.Log.key
        }
    }

    val plugin_tab_selected = selected_view != null
    val is_builtin_tab = !plugin_tab_selected
    val selected_title = selected_view?.title
        ?: editor_output_tab.entries.firstOrNull { it.key == state.selected_tab }?.title
        ?: "日志"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.editor_bg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(colors.editor_button_bg)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                editor_output_tab.entries.forEach { tab ->
                    val selected = state.selected_tab == tab.key
                    Text(
                        text = tab.title,
                        color = if (selected) colors.editor_tab_selected_text else colors.editor_hint,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.editor_tab_selected_bg else Color.Transparent)
                            .clickable {
                                if (!selected) state.selected_tab = tab.key
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                plugin_views.forEach { view ->
                    val key = plugin_view_tab_key(view.owner, view.id)
                    val selected = state.selected_tab == key
                    Text(
                        text = view.title,
                        color = if (selected) colors.editor_tab_selected_text else colors.editor_hint,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.editor_tab_selected_bg else Color.Transparent)
                            .clickable {
                                if (!selected) state.selected_tab = key
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            if (is_builtin_tab) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable {
                                share_editor_output_text(
                                    context = context,
                                    title = selected_title,
                                    text = state.selected_tab_text()
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "分享当前内容",
                            tint = colors.editor_hint,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable { state.clear_selected_tab() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "清理当前内容",
                            tint = colors.editor_hint,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }

        val selected_view = plugin_views.firstOrNull {
            plugin_view_tab_key(it.owner, it.id) == state.selected_tab
        }
        if (selected_view != null) {
            editor_plugin_view_content(
                owner = selected_view.owner,
                view_id = selected_view.id,
                on_unavailable = on_plugin_unavailable,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val lines = remember(state.selected_tab, state.output_revision) {
                when (state.selected_tab) {
                    editor_output_tab.Output.key -> state.output_lines.toList()
                    editor_output_tab.Log.key -> state.log_lines + state.plugin_lines
                    else -> emptyList()
                }
            }
            if (lines.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    editor_output_empty_state(tab = state.selected_tab)
                }
            } else if (state.selected_tab == editor_output_tab.Log.key) {
                editor_plugin_merged_line_list(
                    lines = lines,
                    revision = state.output_revision,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                editor_output_line_list(
                    lines = lines,
                    revision = state.output_revision,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

/** 把插件输出通道的行(增量)快照进面板:之后插件停用也不丢,直到清空 */
@Composable
private fun collect_plugin_output_lines(state: editor_output_panel_state) {
    val channels by com.jmwl.gostudio.plugins.host.plugin_output_channels.channels.collectAsState()
    LaunchedEffect(channels) {
        drain_plugin_output_into(state, channels)
    }
}

/** 按通道累计行数(total)做增量合并:通道被截头后新行仍能源源不断进入「IDE 日志」 */
internal fun drain_plugin_output_into(
    state: editor_output_panel_state,
    channels: List<com.jmwl.gostudio.plugins.host.plugin_output_channel>
) {
    for (channel in channels) {
        val seen = state.plugin_output_seen[channel.key] ?: 0L
        val fresh = (channel.total - seen).toInt()
        if (fresh <= 0) continue
        val fresh_lines = channel.lines.takeLast(minOf(fresh, channel.lines.size))
        for (line in fresh_lines) {
            state.append_plugin_output("${channel.plugin_name} / ${channel.name}", line.text, line.error)
        }
        state.plugin_output_seen[channel.key] = channel.total
    }
}

/** 「IDE 日志」合并视图:普通 CodeEditor 渲染不了逐行错误色,改用逐行文本 */
@Composable
private fun editor_plugin_merged_line_list(
    lines: List<editor_output_line>,
    revision: Int,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    val list_state = androidx.compose.foundation.lazy.rememberLazyListState()
    var previous_size by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(revision, lines.size) {
        if (lines.isEmpty()) {
            previous_size = 0
            return@LaunchedEffect
        }
        val info = list_state.layoutInfo
        val last_visible = info.visibleItemsInfo.lastOrNull()?.index
        val was_at_bottom = previous_size == 0 ||
            (last_visible != null && last_visible >= previous_size - 2)
        if (was_at_bottom) {
            list_state.scrollToItem(lines.size - 1)
        }
        previous_size = lines.size
    }
    androidx.compose.foundation.lazy.LazyColumn(
        state = list_state,
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        items(lines) { line ->
            Text(
                text = line.text,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontFamily = FontFamily.Monospace,
                color = if (line.error) colors.danger else colors.editor_text
            )
        }
    }
}

@Composable
private fun editor_output_line_list(
    lines: List<editor_output_line>,
    revision: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = app_theme_provider.colors
    var rendered_line_count by remember { mutableStateOf(0) }
    var rendered_revision by remember { mutableStateOf(-1) }
    val output_editor = remember {
        CodeEditor(context).apply {
            isEditable = false
            setUndoEnabled(false)
            setLineNumberEnabled(true)
            setWordwrap(false, false)
            setScrollBarEnabled(false)
            setVerticalScrollBarEnabled(false)
            setHorizontalScrollBarEnabled(false)
            setTextSize(11f)
            setLineInfoTextSize(10f)
            setLineSpacing(2f, 1.08f)
            setHighlightCurrentLine(false)
            setHighlightCurrentBlock(false)
            setHighlightBracketPair(false)
            setBlockLineEnabled(false)
            props.stickyScroll = false
        }
    }

    LaunchedEffect(colors) {
        val background = colors.editor_bg.toArgb()
        val line_number = colors.editor_hint.toArgb()
        output_editor.setBackgroundColor(background)
        output_editor.colorScheme.setColor(EditorColorScheme.WHOLE_BACKGROUND, background)
        output_editor.colorScheme.setColor(EditorColorScheme.TEXT_NORMAL, colors.editor_text.toArgb())
        output_editor.colorScheme.setColor(EditorColorScheme.CURRENT_LINE, Color.Transparent.toArgb())
        output_editor.colorScheme.setColor(EditorColorScheme.LINE_DIVIDER, Color.Transparent.toArgb())
        output_editor.colorScheme.setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, background)
        output_editor.colorScheme.setColor(EditorColorScheme.LINE_NUMBER, line_number)
        output_editor.colorScheme.setColor(EditorColorScheme.LINE_NUMBER_CURRENT, line_number)
        output_editor.invalidate()
    }

    LaunchedEffect(revision, lines.size) {
        if (rendered_revision == revision && rendered_line_count == lines.size) return@LaunchedEffect
        if (lines.size < rendered_line_count || rendered_revision < 0) {
            output_editor.setText("")
            rendered_line_count = 0
        }
        if (lines.size > rendered_line_count) {
            val append_text = lines.drop(rendered_line_count)
                .joinToString("\n", postfix = "\n") { line -> line.text }
            if (rendered_line_count == 0 || output_editor.text.length == 0) {
                output_editor.setText(append_text)
            } else {
                val last_line = output_editor.text.lineCount.coerceAtLeast(1) - 1
                val last_column = output_editor.text.getColumnCount(last_line)
                output_editor.text.insert(last_line, last_column, append_text)
            }
            rendered_line_count = lines.size
        }
        rendered_revision = revision
        val last_line = output_editor.text.lineCount.coerceAtLeast(1) - 1
        val last_column = output_editor.text.getColumnCount(last_line)
        delay(16)
        output_editor.post {
            output_editor.setSelection(last_line, last_column, true)
        }
    }

    DisposableEffect(output_editor) {
        onDispose { output_editor.release() }
    }

    AndroidView(
        factory = {
            output_editor.apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        modifier = modifier.fillMaxSize()
    )
}

@Composable
private fun editor_output_empty_state(
    tab: String,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    val title = when (tab) {
        editor_output_tab.Output.key -> "暂无构建输出"
        else -> "暂无 IDE 日志"
    }
    val subtitle = when (tab) {
        editor_output_tab.Output.key -> "点击编译后，构建输出会显示在这里"
        else -> "项目识别、IDE 状态与插件输出会显示在这里"
    }
    val icon = when (tab) {
        editor_output_tab.Output.key -> Icons.Default.Terminal
        else -> Icons.AutoMirrored.Filled.ListAlt
    }
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.editor_icon,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = title,
            color = colors.editor_text,
            fontSize = 22.sp,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = subtitle,
            color = colors.editor_hint,
            fontSize = 15.sp,
            textAlign = TextAlign.Center
        )
    }
}

private fun share_editor_output_text(
    context: Context,
    title: String,
    text: String
) {
    if (text.isBlank()) return
    val send_intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(send_intent, "分享$title"))
    }
}
