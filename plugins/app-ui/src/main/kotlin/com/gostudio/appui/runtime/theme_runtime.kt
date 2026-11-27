package com.gostudio.appui.runtime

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
import com.google.android.material.color.utilities.Scheme

object theme_runtime {

    const val default_primary_hex = "#6750A4"

    var seed_color: Int? = null
        private set

    var dark_mode: String = "system"

    var back_pressed_subscribed: Boolean = false

    var fullscreen: Boolean = false
    var keep_screen_on: Boolean = false

    var orientation_mode: String? = null
    var status_bar_color: Int? = null
    var status_bar_transparent: Boolean = false
    var nav_bar_color: Int? = null
    var nav_bar_transparent: Boolean = false

    private var light_scheme: Scheme? = null
    private var dark_scheme: Scheme? = null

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

    fun set_seed(argb: Int) {
        seed_color = argb
        light_scheme = Scheme.light(argb)
        dark_scheme = Scheme.dark(argb)
    }

    fun seed_hex(): String? = seed_color?.let { "#%06X".format(it and 0xFFFFFF) }

    fun scheme(dark: Boolean): Scheme? = if (dark) dark_scheme else light_scheme

    fun is_night(ui_mode: Int): Boolean =
        (ui_mode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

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

    private fun expand_short(alpha: Char, red: Char, green: Char, blue: Char): Int {
        fun channel(c: Char) = Character.digit(c, 16) * 17
        return (channel(alpha) shl 24) or (channel(red) shl 16) or
            (channel(green) shl 8) or channel(blue)
    }

    fun apply_to_view(view: View) {
        val scheme = scheme(is_night(view.resources.configuration.uiMode)) ?: return
        val primary = ColorStateList.valueOf(scheme.primary)
        when (view) {
            is Button -> {
                view.backgroundTintList = primary
                view.setTextColor(scheme.onPrimary)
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
            is CompoundButton -> view.buttonTintList = primary
        }
    }

    fun apply_tree(root: View) {
        apply_to_view(root)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) apply_tree(root.getChildAt(index))
        }
    }

    fun apply_window(window: Window, dark: Boolean) {
        val scheme = scheme(dark) ?: return
        if (!status_bar_transparent && status_bar_color == null) {
            window.statusBarColor = scheme.surface
        }
        if (!nav_bar_transparent && nav_bar_color == null) {
            window.navigationBarColor = scheme.surface
        }
    }

    fun tint_dialog(dialog: AlertDialog) {
        val scheme = scheme(is_night(dialog.context.resources.configuration.uiMode)) ?: return
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setTextColor(scheme.primary)
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE)?.setTextColor(scheme.primary)
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL)?.setTextColor(scheme.primary)
    }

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
