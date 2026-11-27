package com.gostudio.appui.runtime

import android.view.Gravity
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File

fun parse_drawer_gravity(raw: String): Int? = when (raw.trim().ifBlank { "start" }) {
    "start" -> Gravity.START
    "end" -> Gravity.END
    else -> null
}

fun drawer_gravity_side(gravity: Int): String =
    if (gravity and Gravity.END == Gravity.END ||
        gravity and Gravity.RIGHT == Gravity.RIGHT
    ) "end" else "start"

fun sanitize_file_name(raw: String?): String {
    val cleaned = (raw ?: "")
        .substringAfterLast('/')
        .replace(Regex("[\\\\/:*?\"<>|\u0000]"), "")
        .trim()
        .take(120)
    return cleaned.ifBlank { "picked" }
}

fun unique_file_name(existing: Set<String>, name: String): String {
    if (name !in existing) return name
    val dot = name.lastIndexOf('.')
    val stem = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var index = 1
    while ("$stem-$index$ext" in existing) index++
    return "$stem-$index$ext"
}

class runtime_overlay_manager(
    private val activity: AppCompatActivity,
    private val base_dir: File,
    private val register_views: (Map<String, View>) -> Unit,
    private val unregister_views: (Map<String, View>) -> Unit,
    private val wire_events: (String, View) -> Unit,
    private val on_event: (id: String, event: String, value: Boolean) -> Unit
) {
    private var bottom_sheet: BottomSheetDialog? = null
    private var sheet_views: Map<String, View>? = null
    private var centered_dialog: AlertDialog? = null
    private var dialog_views: Map<String, View>? = null

    fun show_bottom_sheet(layout: String): String? {
        dismiss_bottom_sheet(notify = false)
        val loaded = load_overlay_layout(layout) ?: return "页面布局不存在: $layout"
        val sheet = BottomSheetDialog(activity)
        sheet.setContentView(loaded.root)
        sheet.setOnDismissListener { handle_sheet_dismissed() }
        bottom_sheet = sheet
        sheet_views = loaded.views
        register_views(loaded.views)
        loaded.views.forEach { (id, view) -> wire_events(id, view) }
        sheet.show()
        theme_runtime.apply_tree(loaded.root)
        return null
    }

    fun dismiss_bottom_sheet(notify: Boolean = true) {
        val sheet = bottom_sheet ?: return
        if (!notify) sheet.setOnDismissListener(null)
        runCatching { sheet.dismiss() }
        if (!notify) {
            sheet_views?.let(unregister_views)
            sheet_views = null
            bottom_sheet = null
        }
    }

    fun show_dialog(layout: String): String? {
        dismiss_dialog(notify = false)
        val loaded = load_overlay_layout(layout) ?: return "页面布局不存在: $layout"
        val dialog = AlertDialog.Builder(activity)
            .setView(loaded.root)
            .create()
        dialog.setOnDismissListener { handle_dialog_dismissed() }
        centered_dialog = dialog
        dialog_views = loaded.views
        register_views(loaded.views)
        loaded.views.forEach { (id, view) -> wire_events(id, view) }
        dialog.show()
        theme_runtime.apply_tree(loaded.root)
        theme_runtime.tint_dialog(dialog)
        return null
    }

    fun dismiss_dialog(notify: Boolean = true) {
        val dialog = centered_dialog ?: return
        if (!notify) dialog.setOnDismissListener(null)
        runCatching { dialog.dismiss() }
        if (!notify) {
            dialog_views?.let(unregister_views)
            dialog_views = null
            centered_dialog = null
        }
    }

    fun find_view(vid: String): View? = sheet_views?.get(vid) ?: dialog_views?.get(vid)

    fun close_all() {
        dismiss_bottom_sheet(notify = false)
        dismiss_dialog(notify = false)
    }

    private fun handle_sheet_dismissed() {
        sheet_views?.let(unregister_views)
        sheet_views = null
        bottom_sheet = null
        on_event("", "bottom_sheet_dismissed", false)
    }

    private fun handle_dialog_dismissed() {
        dialog_views?.let(unregister_views)
        dialog_views = null
        centered_dialog = null
        on_event("", "dialog_dismissed", false)
    }

    private fun load_overlay_layout(layout: String): runtime_layout_loader.Result? {
        val file = File(base_dir, layout)
        if (!file.isFile) return null
        return runtime_layout_loader(activity).load(file, base_dir)
    }
}
