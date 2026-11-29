package com.jmwl.gostudio.designer

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * 设计器自己记住的几个偏好（「添加后开属性」这类小开关）。
 * 每个项目都一样，不跟项目走，所以不和项目配置放在一起。
 */
internal class designer_settings(context: Context) {
    // 拿不到偏好存储时（桌面预览渲染那种环境）就当默认值，读不到也不影响页面
    private val prefs = runCatching {
        context.applicationContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }.getOrNull()

    /**
     * 从组件栏添加组件之后要不要自动打开属性面板。默认不开：连着加好几个时每加一个弹一次面板很打断。
     * 平时在「设置 → 插件」里改；第一次进设计器时会问一次（见 [add_prompt_seen]）。
     */
    var open_properties_after_add: Boolean
        get() = prefs?.getBoolean(KEY_OPEN_PROPERTIES_AFTER_ADD, false) ?: false
        set(value) {
            prefs?.edit()?.putBoolean(KEY_OPEN_PROPERTIES_AFTER_ADD, value)?.apply()
        }

    /** 第一次进设计器时那个「添加后要不要自动开属性」的问题问过了没有。 */
    var add_prompt_seen: Boolean
        get() = prefs?.getBoolean(KEY_ADD_PROMPT_SEEN, false) ?: false
        set(value) {
            prefs?.edit()?.putBoolean(KEY_ADD_PROMPT_SEEN, value)?.apply()
        }

    companion object {
        private const val PREFS = "layout_designer"
        private const val KEY_OPEN_PROPERTIES_AFTER_ADD = "open_properties_after_add"
        private const val KEY_ADD_PROMPT_SEEN = "add_prompt_seen"
    }
}

/**
 * 一个正在编辑的布局文件，和它的全部编辑状态（树、选中项、撤销历史、有没有没保存的修改、属性面板开没开）。
 * 顶部文件标签栏里每个文件各有一份，切走再切回来还是原样，没保存的修改也不会因为切换而丢。
 */
internal class designer_document(val file: File, initial_tree: d_node?) {
    var tree by mutableStateOf(initial_tree)
    var selected_uid by mutableStateOf<Int?>(null)
    /** 每发布一棵新树加一：只用来让读它的地方重组。 */
    var publish_count by mutableIntStateOf(0)
    val history = designer_history(initial_tree, null)
    var has_unsaved_changes by mutableStateOf(false)
    var panel_open by mutableStateOf(false)
    /** 面板收起 / 展开的动画播完之前选中的节点可能已经没了，留住最后一个给动画用。 */
    var panel_node by mutableStateOf<d_node?>(null)
}

/** 要写到磁盘上的一个布局文件。 */
internal class designer_file_save(val file: File, val xml: String)

/* ---------- 构建输出 ---------- */

internal enum class build_line_level { NORMAL, WARNING, ERROR }

/** Go 编译错误的行首：`./main.go:7:2: `、`/home/x/a.go:12: `（有的编译器错误行里没有 error 这个词）。 */
private val go_error_position = Regex("""^(\.{1,2}/)?[\w./\-+]+\.(go|mod|s|c|h)(:\d+){1,2}: """)

/** 一行构建输出算正常、警告还是错误：决定日志里用什么颜色画，以及构建结束后要不要自动展开日志。 */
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

/** 一次「运行」的构建过程：构建器往里写日志，页面照着它画进度和日志。 */
internal class designer_build_state {
    var running by mutableStateOf(false)
    /** 最近一次构建失败了。 */
    var failed by mutableStateOf(false)
    /** 这次失败的日志还没被看过：页面据此自动把日志展开，省得用户找不到报错。 */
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
        // 一次构建输出几百行顶天了；真碰到刷屏的日志只留最后一段
        while (lines.size > max_lines) lines.removeAt(0)
    }

    companion object {
        private const val max_lines = 2000
    }
}
