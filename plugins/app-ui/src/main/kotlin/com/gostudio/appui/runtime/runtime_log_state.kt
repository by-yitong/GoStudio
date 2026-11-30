package com.gostudio.appui.runtime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jmwl.gostudio.pluginapi.PluginContext

internal enum class runtime_log_level { NORMAL, WARNING, ERROR }

internal fun runtime_log_level_of(line: String): runtime_log_level {
    val lower = line.lowercase()
    return when {
        line.startsWith("错误") || "失败" in line || "panic:" in lower ||
            "error" in lower || "exception" in lower -> runtime_log_level.ERROR
        line.startsWith("警告") || "warning" in lower -> runtime_log_level.WARNING
        else -> runtime_log_level.NORMAL
    }
}

internal class runtime_log_line(val text: String, val level: runtime_log_level)

internal class runtime_log_state(open: Boolean, private val remember_open: (Boolean) -> Unit = {}) {
    val lines = mutableStateListOf<runtime_log_line>()
    var open by mutableStateOf(open)
        private set
    var unseen by mutableIntStateOf(0)
        private set
    var unseen_has_problem by mutableStateOf(false)
        private set
    var button_x = Float.NaN
    var button_y = Float.NaN

    fun append(text: String) {
        val line = runtime_log_line(text, runtime_log_level_of(text))
        lines += line
        while (lines.size > max_lines) lines.removeAt(0)
        if (!open) {
            unseen++
            if (line.level != runtime_log_level.NORMAL) unseen_has_problem = true
        }
    }

    fun show() {
        open = true
        unseen = 0
        unseen_has_problem = false
        remember_open(true)
    }

    fun hide() {
        open = false
        remember_open(false)
    }

    fun clear() {
        lines.clear()
        unseen = 0
        unseen_has_problem = false
    }

    companion object {
        private const val max_lines = 400
    }
}

private const val LOG_OPEN_KEY = "runtime_log_open"

internal fun runtime_log_state_of(services: PluginContext): runtime_log_state = runtime_log_state(
    open = services.storage[LOG_OPEN_KEY] != "false"
) { services.storage.set(LOG_OPEN_KEY, it.toString()) }
