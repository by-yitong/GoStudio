package com.jmwl.gostudio.runtime

import android.content.DialogInterface
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.AbsSeekBar
import android.widget.Button
import android.widget.CompoundButton
import android.widget.ProgressBar
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.utilities.Scheme
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.BaseProgressIndicator
import com.google.android.material.radiobutton.MaterialRadioButton

/**
 * 「主题与窗口」运行时状态与 M3 动态色板。
 *
 * - 状态只保内存（object 单例，可跨 Activity recreate 存活），不持久化；
 *   Go 侧负责每次启动（onCreate 事件）重新设置。
 * - 色板用 material 库内置的 color.utilities（纯 Java，可 JVM 单测）：
 *   由种子色生成明/暗两套 M3 tonal spot scheme（Scheme.light/dark）。
 * - 双端（shell / runtime）同步拷贝维护，除 package 行外必须完全一致。
 */
object theme_runtime {

    /** 未设置种子色时 theme_get 返回的 M3 baseline primary。 */
    const val default_primary_hex = "#6750A4"

    /** M3 主题种子色（ARGB）；null = 未设置，控件保持 Material 默认色。 */
    var seed_color: Int? = null
        private set

    /** 壳内深浅模式："light" / "dark" / "system"。 */
    var dark_mode: String = "system"

    /** Go 是否订阅返回键事件（back_pressed_subscribe 置位）；仅内存态。 */
    var back_pressed_subscribed: Boolean = false

    // ---- 窗口偏好（仅内存态，recreate 后由 apply_activity_state 恢复） ----
    var fullscreen: Boolean = false
    var keep_screen_on: Boolean = false
    /** "portrait" / "landscape" / "auto"；null = 未设置过。 */
    var orientation_mode: String? = null
    var status_bar_color: Int? = null
    var status_bar_transparent: Boolean = false
    var nav_bar_color: Int? = null
    var nav_bar_transparent: Boolean = false

    private var light_scheme: Scheme? = null
    private var dark_scheme: Scheme? = null

    /** 全新一次 App 运行（onCreate 且非 recreate）时清空内存态。 */
    fun reset_session() {
        seed_color = null
        dark_mode = "system"
        back_pressed_subscribed = false
        fullscreen = false
        keep_screen_on = false
        orientation_mode = null
        status_bar_color = null
        status_bar_transparent = false
        nav_bar_color = null
        nav_bar_transparent = false
        light_scheme = null
        dark_scheme = null
    }

    /** 设置种子色并生成明/暗两套 M3 色板。 */
    fun set_seed(argb: Int) {
        seed_color = argb
        light_scheme = Scheme.light(argb)
        dark_scheme = Scheme.dark(argb)
    }

    /** 当前种子色的 "#RRGGBB" 文案；未设置返回 null。 */
    fun seed_hex(): String? = seed_color?.let { "#%06X".format(it and 0xFFFFFF) }

    /** 取指定深浅下的 M3 色板；未设种子时为 null。 */
    fun scheme(dark: Boolean): Scheme? = if (dark) dark_scheme else light_scheme

    /** resources.configuration.uiMode 的 NIGHT 段是否为夜间。 */
    fun is_night(ui_mode: Int): Boolean =
        (ui_mode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /**
     * "#RGB" / "#ARGB" / "#RRGGBB" / "#AARRGGBB" -> ARGB Int。
     * 纯 Kotlin 实现（不依赖 android.graphics.Color，JVM 单测可跑）；
     * 非法输入返回 null 不抛异常。
     */
    fun parse_color(raw: String?): Int? {
        val text = raw?.trim()?.takeIf { it.startsWith("#") } ?: return null
        val body = text.substring(1)
        if (!Regex("^[0-9a-fA-F]{3,8}$").matches(body)) return null
        return runCatching {
            when (body.length) {
                3 -> expand_short(alpha = 'f', red = body[0], green = body[1], blue = body[2])
                4 -> expand_short(alpha = body[0], red = body[1], green = body[2], blue = body[3])
                6 -> (0xFF shl 24) or body.toInt(16)
                8 -> body.toLong(16).toInt()
                else -> null
            }
        }.getOrNull()
    }

    /** 3/4 位缩写色每通道 4bit 扩展为 8bit（0xf -> 0xff）。 */
    private fun expand_short(alpha: Char, red: Char, green: Char, blue: Char): Int {
        fun channel(c: Char) = Character.digit(c, 16) * 17
        return (channel(alpha) shl 24) or (channel(red) shl 16) or
            (channel(green) shl 8) or channel(blue)
    }

    /**
     * 按控件类型应用主题色（仅种子已设置时生效，未设置保持 Material 默认）：
     * - Button（含 MaterialButton，继承自 Button）：背景 primary、文字 onPrimary
     * - Material 的复选框 / 单选框：选中 primary、未选中 onSurfaceVariant（MD3 的配色）
     * - MaterialSwitch：滑块 onPrimary / outline，轨道 primary / surfaceVariant
     * - Material 的进度指示器：指示 primary、轨道 secondaryContainer
     * - 其余勾选类（ToggleButton）：背景 primary、文字 onPrimary
     * - 进度类：进度条 primary、轨道 surfaceVariant、滑块（AbsSeekBar）primary
     * - 其余类型不动（MaterialTextView 等由布局/默认主题决定）
     *
     * Material 控件自己读的是主题里的颜色，而种子色不会写回主题，所以要按 MD3 的规则在这里逐类染色。
     * 分支顺序有讲究：
     * - 勾选类控件都继承自 Button，必须排在 Button 分支前面。以前 CompoundButton 的分支排在 Button 之后，
     *   从来到不了，复选框 / 开关被当成按钮处理：勾选色没变，文字反而成了 onPrimary（浅色底上白字看不见）。
     * - 进度指示器也是 ProgressBar，要排在它前面。
     */
    fun apply_to_view(view: View) {
        val scheme = scheme(is_night(view.resources.configuration.uiMode)) ?: return
        val primary = ColorStateList.valueOf(scheme.primary)
        when (view) {
            is MaterialSwitch -> {
                view.thumbTintList = state_colors(checked = scheme.onPrimary, unchecked = scheme.outline)
                view.trackTintList = state_colors(checked = scheme.primary, unchecked = scheme.surfaceVariant)
            }
            is MaterialCheckBox, is MaterialRadioButton ->
                view.buttonTintList = state_colors(checked = scheme.primary, unchecked = scheme.onSurfaceVariant)
            is CompoundButton -> {
                // 其余的系统勾选控件（ToggleButton）：保持原来的做法，整块背景 primary、文字 onPrimary
                view.backgroundTintList = primary
                view.setTextColor(scheme.onPrimary)
            }
            is BaseProgressIndicator<*> -> {
                view.setIndicatorColor(scheme.primary)
                view.setTrackColor(scheme.secondaryContainer)
            }
            is AbsSeekBar -> {
                view.progressTintList = primary
                view.progressBackgroundTintList = ColorStateList.valueOf(scheme.surfaceVariant)
                view.thumbTintList = primary
            }
            is ProgressBar -> {
                view.progressTintList = primary
                view.progressBackgroundTintList = ColorStateList.valueOf(scheme.surfaceVariant)
            }
            is Button -> {
                view.backgroundTintList = primary
                view.setTextColor(scheme.onPrimary)
            }
        }
    }

    /** 勾选、未勾选两个状态各一种颜色。 */
    private fun state_colors(checked: Int, unchecked: Int): ColorStateList = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(checked, unchecked)
    )

    /** 递归遍历视图树逐个 apply_to_view。 */
    fun apply_tree(root: View) {
        apply_to_view(root)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) apply_tree(root.getChildAt(index))
        }
    }

    /** 窗口状态栏/导航栏颜色跟随色板；Go 显式指定过（含 transparent）则不动。 */
    fun apply_window(window: Window, dark: Boolean) {
        val scheme = scheme(dark) ?: return
        if (!status_bar_transparent && status_bar_color == null) {
            window.statusBarColor = scheme.surface
        }
        if (!nav_bar_transparent && nav_bar_color == null) {
            window.navigationBarColor = scheme.surface
        }
    }

    /** 对话框按钮套主题色（未设种子时保持默认）；须在 dialog.show() 之后调用，按钮才已创建。 */
    fun tint_dialog(dialog: AlertDialog) {
        val scheme = scheme(is_night(dialog.context.resources.configuration.uiMode)) ?: return
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setTextColor(scheme.primary)
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE)?.setTextColor(scheme.primary)
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL)?.setTextColor(scheme.primary)
    }

    /**
     * 把全部内存态应用到 Activity：主题种子变化后即时刷新（控件树、页面背景、窗口色），
     * 以及 recreate 后恢复（栏颜色覆盖、透明沉浸、全屏、常亮、方向）。
     */
    fun apply_activity_state(activity: AppCompatActivity, content: View?) {
        if (seed_color != null) {
            val dark = is_night(activity.resources.configuration.uiMode)
            if (content != null) {
                apply_tree(content)
                scheme(dark)?.let { content.setBackgroundColor(it.surface) }
            }
            apply_window(activity.window, dark)
        }
        if (status_bar_transparent) {
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            activity.window.statusBarColor = Color.TRANSPARENT
        } else if (status_bar_color != null) {
            WindowCompat.setDecorFitsSystemWindows(activity.window, true)
            activity.window.statusBarColor = status_bar_color!!
        }
        if (nav_bar_transparent) {
            activity.window.navigationBarColor = Color.TRANSPARENT
        } else if (nav_bar_color != null) {
            activity.window.navigationBarColor = nav_bar_color!!
        }
        if (fullscreen) {
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        if (keep_screen_on) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        orientation_mode?.let { mode ->
            activity.requestedOrientation = when (mode) {
                "portrait" -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                "landscape" -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}
