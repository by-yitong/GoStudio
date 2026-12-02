package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateListOf
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal enum class editor_output_tab(val title: String, val key: String) {
    Output("输出", "output"),
    Log("日志", "log")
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
    var plugin_task_running by mutableStateOf(false)
    var task_stopping by mutableStateOf(false)
    var output_revision by mutableStateOf(0)
    var dock_level by mutableStateOf(editor_log_dock_level.COLLAPSED)
    val output_lines = mutableStateListOf<editor_output_line>()
    val log_lines = mutableStateListOf<editor_output_line>()

    val plugin_lines = mutableStateListOf<editor_output_line>()

    val plugin_output_seen = HashMap<String, Long>()

    fun reveal(tab: String) {
        selected_tab = tab
        if (dock_level == editor_log_dock_level.COLLAPSED) dock_level = editor_log_dock_level.HALF
    }

    fun collapse() {
        dock_level = editor_log_dock_level.COLLAPSED
    }

    fun task_started() {
        clear_output()
        reveal(editor_output_tab.Output.key)
    }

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

    fun error_count_of(tab: String): Int = when (tab) {
        editor_output_tab.Output.key -> output_lines.count { it.level == editor_output_line_level.ERROR }
        editor_output_tab.Log.key -> (log_lines + plugin_lines).count { it.level == editor_output_line_level.ERROR }
        else -> 0
    }

    fun error_count(): Int = error_count_of(editor_output_tab.Output.key) + error_count_of(editor_output_tab.Log.key)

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

internal fun editor_process_line(raw: String): Pair<String, Boolean> {
    val line = raw.trimStart('\r')
    val from_stderr = line.startsWith("[ERR] ")
    if (!from_stderr && !line.startsWith("[OUT] ")) return raw to false
    val body = line.substring(6)
    val text = if (body.startsWith("-- ")) body.removePrefix("-- ") else body
    return text to from_stderr
}

internal fun editor_process_line_level(text: String, from_stderr: Boolean): editor_output_line_level {
    val lowered = text.lowercase()
    val warning = lowered.startsWith("go: warning") || lowered.startsWith("warning") || lowered.startsWith("note:")
    val progress = lowered.startsWith("go: downloading ") || lowered.startsWith("go: finding ") ||
        lowered.startsWith("go: extracting ") || lowered.startsWith("go: noted ") || lowered.startsWith("go: found ")
    return when {
        progress -> editor_output_line_level.NORMAL
        "error" in lowered || "failed" in lowered || "panic:" in lowered -> editor_output_line_level.ERROR
        warning -> editor_output_line_level.WARNING
        from_stderr -> editor_output_line_level.ERROR
        else -> editor_output_line_level.NORMAL
    }
}

@Composable
internal fun collect_plugin_output_lines(state: editor_output_panel_state) {
    val channels by com.jmwl.gostudio.plugins.host.plugin_output_channels.channels.collectAsState()
    var caught_up by remember { mutableStateOf(false) }
    LaunchedEffect(channels) {
        if (!caught_up) {
            caught_up = true
            skip_plugin_output_before(state, channels)
        }
        drain_plugin_output_into(state, channels)
    }
}

internal fun skip_plugin_output_before(
    state: editor_output_panel_state,
    channels: List<com.jmwl.gostudio.plugins.host.plugin_output_channel>
) {
    channels.forEach { state.plugin_output_seen[it.key] = it.total }
}

internal fun drain_plugin_output_into(
    state: editor_output_panel_state,
    channels: List<com.jmwl.gostudio.plugins.host.plugin_output_channel>
) {
    for (channel in channels) {
        val seen = state.plugin_output_seen[channel.key] ?: 0L
        val fresh = (channel.total - seen).toInt()
        if (fresh <= 0) continue
        val fresh_lines = channel.lines.takeLast(minOf(fresh, channel.lines.size))
        if (channel.name == com.jmwl.gostudio.plugins.host.plugin_output_channels.tasks_channel_name) {
            val tag = "[${channel.plugin_name}] "
            for (line in fresh_lines) {
                state.append_output(
                    line.text.removePrefix(tag),
                    if (line.error) editor_output_line_level.ERROR else editor_output_line_level.NORMAL
                )
            }
        } else {
            for (line in fresh_lines) {
                state.append_plugin_output("${channel.plugin_name} / ${channel.name}", line.text, line.error)
            }
        }
        state.plugin_output_seen[channel.key] = channel.total
    }
}
