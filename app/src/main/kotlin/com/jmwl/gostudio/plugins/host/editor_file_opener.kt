package com.jmwl.gostudio.plugins.host

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.jmwl.gostudio.activity.editor_activity
import com.jmwl.gostudio.gostudio_application
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.ui.toast.app_toast
import java.io.File

object editor_file_opener {

    private const val pending_open_limit = 20

    private val lock = Any()
    @Volatile
    private var handler: ((file: String, symbol: String?) -> Unit)? = null
    private var registration_id = 0L
    private val pending_opens = ArrayDeque<Pair<String, String?>>()
    private val main_handler by lazy { Handler(Looper.getMainLooper()) }
    internal var main_poster: (Runnable) -> Unit = { main_handler.post(it) }
    @Volatile
    internal var before_open: (() -> Unit)? = null

    fun register(handler: (file: String, symbol: String?) -> Unit): Long = synchronized(lock) {
        registration_id += 1
        this.handler = handler
        registration_id
    }

    fun unregister(registration_id: Long, keep_for_rebuild: Boolean = false) = synchronized(lock) {
        if (this.registration_id == registration_id) {
            if (!keep_for_rebuild) {
                this.handler = null
                pending_opens.clear()
            }
        }
    }

    fun open(project: ProjectHandle?, file: String, symbol: String?) {
        val handle = project ?: editor_project_holder.current
        if (handle == null) {
            toast_no_project()
            return
        }
        val target = resolve_path(handle, file)
        val foreground = foreground_activity_tracker.current_activity()
        if (foreground is editor_activity) {
            val current = synchronized(lock) { handler }
            if (current != null) {
                main_poster {
                    before_open?.invoke()
                    current(target, symbol)
                }
                return
            }
        }
        if (synchronized(lock) { handler != null }) {
            queue_open_locked(target, symbol)
            return
        }
        launch_editor(handle, target, symbol, foreground ?: gostudio_application.instance)
    }

    fun dispatch_pending() {
        val pending = synchronized(lock) {
            val copies = pending_opens.toList()
            pending_opens.clear()
            copies
        }
        if (pending.isEmpty()) return
        val current = synchronized(lock) { handler } ?: return
        for ((file, symbol) in pending) {
            main_poster { current(file, symbol) }
        }
    }

    private fun queue_open_locked(target: String, symbol: String?) {
        while (pending_opens.size >= pending_open_limit) {
            pending_opens.removeFirst()
        }
        pending_opens.addLast(target to symbol)
    }

    private fun resolve_path(project: ProjectHandle, file: String): String {
        val direct = File(file)
        if (direct.isAbsolute) return direct.absolutePath
        return File(project.root, file).absolutePath
    }

    private fun launch_editor(project: ProjectHandle, target: String, symbol: String?, from: Context) {
        val intent = Intent(from, editor_activity::class.java).apply {
            putExtra("project_name", project.name)
            putExtra("project_path", project.root.absolutePath)
            putExtra("open_file_path", target)
            if (symbol != null) putExtra("open_file_symbol", symbol)
        }
        if (from !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        from.startActivity(intent)
    }

    private fun toast_no_project() {
        main_poster {
            val activity = foreground_activity_tracker.current_activity()
            if (activity != null) {
                app_toast.show(activity, "没有打开的项目")
            }
        }
    }
}

fun locate_symbol(text: String, symbol: String): Int {
    if (symbol.isBlank()) return -1
    val escaped = Regex.escape(symbol)
    val declaration_patterns = listOf(
        Regex("\\bfun\\s+($escaped)\\b"),
        Regex("\\bfunc\\s+($escaped)\\b"),
        Regex("\\bclass\\s+($escaped)\\b"),
        Regex("\\bdef\\s+($escaped)\\b"),
        Regex("\\b($escaped)\\s*[:=]\\s*(?:fun\\b|func\\b|\\{|\\()"),
        Regex("\\b($escaped)\\s*\\(")
    )
    for (pattern in declaration_patterns) {
        val match = pattern.find(text) ?: continue
        val group = match.groups[1] ?: continue
        return group.range.first
    }
    val word = Regex("\\b($escaped)\\b").find(text) ?: return -1
    return word.groups[1]!!.range.first
}

fun line_column_of(text: String, offset: Int): Pair<Int, Int> {
    val safe_offset = offset.coerceIn(0, text.length)
    var line = 0
    var line_start = 0
    for (index in 0 until safe_offset) {
        if (text[index] == '\n') {
            line += 1
            line_start = index + 1
        }
    }
    return line to (safe_offset - line_start)
}
