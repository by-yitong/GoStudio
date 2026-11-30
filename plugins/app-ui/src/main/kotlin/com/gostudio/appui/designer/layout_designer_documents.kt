package com.gostudio.appui.designer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jmwl.gostudio.pluginapi.PluginContext
import java.io.File

internal class designer_settings(private val services: PluginContext) {
    var open_properties_after_add: Boolean
        get() = services.settings.get(SETTING_OPEN_PROPERTIES_AFTER_ADD) == true
        set(value) = services.settings.set(SETTING_OPEN_PROPERTIES_AFTER_ADD, value)

    var add_prompt_seen: Boolean
        get() = services.storage[KEY_ADD_PROMPT_SEEN] == "true"
        set(value) = services.storage.set(KEY_ADD_PROMPT_SEEN, value.toString())

    companion object {
        const val SETTING_OPEN_PROPERTIES_AFTER_ADD = "openPropertiesAfterAdd"
        private const val KEY_ADD_PROMPT_SEEN = "designer_add_prompt_seen"
    }
}

internal class designer_document(val file: File, initial_tree: d_node?) {
    var tree by mutableStateOf(initial_tree)
    var selected_uid by mutableStateOf<Int?>(null)

    var publish_count by mutableIntStateOf(0)
    val history = designer_history(initial_tree, null)
    var has_unsaved_changes by mutableStateOf(false)
    var panel_open by mutableStateOf(false)

    var panel_node by mutableStateOf<d_node?>(null)
}

internal class designer_file_save(val file: File, val xml: String)

internal enum class build_line_level { NORMAL, WARNING, ERROR }

private val go_error_position = Regex("""^(\.{1,2}/)?[\w./\-+]+\.(go|mod|s|c|h)(:\d+){1,2}: """)

internal fun build_line_level_of(line: String): build_line_level {
    val lower = line.lowercase()
    return when {
        "error" in lower || "failed" in lower || "panic:" in lower ||
            "错误" in line || "失败" in line || go_error_position.containsMatchIn(line) -> build_line_level.ERROR
        "warning" in lower || "警告" in line -> build_line_level.WARNING
        else -> build_line_level.NORMAL
    }
}

internal class designer_build_line(val text: String, val level: build_line_level)

internal class designer_build_state {
    var running by mutableStateOf(false)

    var failed by mutableStateOf(false)

    var failure_unseen by mutableStateOf(false)
    val lines = mutableStateListOf<designer_build_line>()

    fun reset() {
        lines.clear()
        failed = false
        failure_unseen = false
    }

    fun finish(success: Boolean) {
        running = false
        failed = !success
        failure_unseen = !success
    }

    fun append(text: String) {
        lines += designer_build_line(text, build_line_level_of(text))

        while (lines.size > max_lines) lines.removeAt(0)
    }

    companion object {
        private const val max_lines = 2000
    }
}
