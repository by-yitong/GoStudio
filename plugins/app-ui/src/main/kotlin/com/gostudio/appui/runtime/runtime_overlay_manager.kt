package com.gostudio.appui.runtime

import android.view.Gravity
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File

/**
 * 「容器与文件」运行时的纯逻辑部分,供 JVM 单元测试:
 * drawer gravity 关键字解析、文件选择结果的文件名清洗与去重。
 * BottomSheet / Dialog 的展示依赖 Android 框架与窗口,无法纯 JVM 断言。
 */

/** drawer gravity 关键字 -> Gravity 常量；空白视为 start（缺省），非法返回 null。 */
fun parse_drawer_gravity(raw: String): Int? = when (raw.trim().ifBlank { "start" }) {
    "start" -> Gravity.START
    "end" -> Gravity.END
    else -> null
}

/** 子 view 的 layout_gravity -> "start"/"end" 文案（end/right 一律归为 end 侧）。 */
fun drawer_gravity_side(gravity: Int): String =
    if (gravity and Gravity.END == Gravity.END ||
        gravity and Gravity.RIGHT == Gravity.RIGHT
    ) "end" else "start"

/** 内容 URI 显示名清洗为安全文件名：去路径分隔、剔非法字符、限 120 字符，空回退 "picked"。 */
fun sanitize_file_name(raw: String?): String {
    val cleaned = (raw ?: "")
        .substringAfterLast('/')
        .replace(Regex("[\\\\/:*?\"<>|\u0000]"), "")
        .trim()
        .take(120)
    return cleaned.ifBlank { "picked" }
}

/** existing 中已有同名文件时追加 "-1"/"-2"... 序号，保留扩展名；无冲突原样返回。 */
fun unique_file_name(existing: Set<String>, name: String): String {
    if (name !in existing) return name
    val dot = name.lastIndexOf('.')
    val stem = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var index = 1
    while ("$stem-$index$ext" in existing) index++
    return "$stem-$index$ext"
}

/**
 * 底部弹窗（BottomSheetDialog）与自定义布局居中弹窗（AlertDialog）管理器。
 *
 * - 弹层布局复用 runtime_layout_loader 的页面加载逻辑，弹层内控件注册进
 *   宿主控件表（关闭时按实例移除），Go 侧按控件 id 直接操作；
 * - 手势滑关或显式关闭都会向 Go 发 bottom_sheet_dismissed / dialog_dismissed；
 * - 同一时刻各只保留一个：再次 show 时静默替换旧弹层（不发关闭事件）；
 * - 双端（shell / runtime）同步拷贝维护，除 package 行外必须完全一致。
 */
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

    /** 显示底部弹窗；返回 null 表示成功，否则为错误信息。 */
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
        // loader 逐控件套过主题色；show 后再对整棵树补一次，覆盖弹层专属宿主容器
        theme_runtime.apply_tree(loaded.root)
        return null
    }

    /** 关闭底部弹窗；notify=false 用于新弹层替换旧弹层，不发关闭事件。 */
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

    /** 显示自定义布局居中弹窗；返回 null 表示成功，否则为错误信息。 */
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

    /** 关闭居中弹窗；notify=false 用于新弹层替换旧弹层，不发关闭事件。 */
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

    /** 弹层内控件查找兜底：宿主控件表查不到时再查当前弹层（弹层关闭后自动失效）。 */
    fun find_view(vid: String): View? = sheet_views?.get(vid) ?: dialog_views?.get(vid)

    /** Activity 销毁兜底：静默关闭弹层（此时 Go 桥也已在销毁，不再发事件）。 */
    fun close_all() {
        dismiss_bottom_sheet(notify = false)
        dismiss_dialog(notify = false)
    }

    /** 手势滑关 / 显式 dismiss 都会走到这里：清理注册并发事件。 */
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
