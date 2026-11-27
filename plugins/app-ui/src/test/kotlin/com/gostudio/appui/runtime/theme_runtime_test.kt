package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test

/**
 * theme_runtime 纯逻辑部分的 JVM 单测：M3 色板生成（material 的
 * color.utilities 是纯 Java，无 Android 依赖）、颜色解析、明暗判断。
 *
 * 注意：apply_to_view / apply_tree / apply_window 的 View tint 断言需要
 * Robolectric 或真机（本模块现有测试均为纯 JVM，未引入 Robolectric），
 * 故此处跳过 View 相关断言，仅覆盖可离线验证的逻辑。
 */
class theme_runtime_test {

    @Before
    fun reset() {
        theme_runtime.reset_session()
    }

    @Test
    fun `同一 seed 生成的 primary 确定一致`() {
        theme_runtime.set_seed(0xFF3F51B5.toInt())
        val first = theme_runtime.scheme(dark = false)!!.primary
        // 重新用同一 seed 生成，两次结果必须一致
        theme_runtime.set_seed(0xFF3F51B5.toInt())
        val second = theme_runtime.scheme(dark = false)!!.primary
        assertThat(first).isEqualTo(second)
    }

    @Test
    fun `明暗 scheme 的 primary 不同`() {
        theme_runtime.set_seed(0xFF3F51B5.toInt())
        val light = theme_runtime.scheme(dark = false)!!.primary
        val dark = theme_runtime.scheme(dark = true)!!.primary
        assertThat(light).isNotEqualTo(dark)
    }

    @Test
    fun `色板覆盖契约 token 且互不相同`() {
        theme_runtime.set_seed(0xFF00796B.toInt())
        val scheme = theme_runtime.scheme(dark = false)!!
        val tokens = listOf(
            scheme.primary, scheme.onPrimary, scheme.primaryContainer, scheme.onPrimaryContainer,
            scheme.secondary, scheme.onSecondary, scheme.surface, scheme.onSurface,
            scheme.surfaceVariant, scheme.onSurfaceVariant, scheme.error, scheme.onError
        )
        // 全部为不透明颜色（alpha FF），且 on/surface 族与 primary 有区分
        tokens.forEach { assertThat(it and 0xFF000000.toInt()).isEqualTo(0xFF000000.toInt()) }
        assertThat(tokens.distinct().size).isAtLeast(6)
    }

    @Test
    fun `未设种子时 scheme 为 null 且 theme_get 用默认值`() {
        assertThat(theme_runtime.seed_color).isNull()
        assertThat(theme_runtime.scheme(dark = true)).isNull()
        assertThat(theme_runtime.seed_hex()).isNull()
        assertThat(theme_runtime.default_primary_hex).isEqualTo("#6750A4")
    }

    @Test
    fun `parse 合法颜色`() {
        assertThat(theme_runtime.parse_color("#6750A4")).isEqualTo(0xFF6750A4.toInt())
        assertThat(theme_runtime.parse_color("#FF00FF00")).isEqualTo(0xFF00FF00.toInt())
        assertThat(theme_runtime.parse_color("#80FFFFFF")).isEqualTo(0x80FFFFFF.toInt())
        // 3 位缩写 #F0A = R:F G:0 B:A -> #FFFF00AA
        assertThat(theme_runtime.parse_color("#F0A")).isEqualTo(0xFFFF00AA.toInt())
        // 带空格也能容错
        assertThat(theme_runtime.parse_color(" #6750A4 ")).isEqualTo(0xFF6750A4.toInt())
    }

    @Test
    fun `parse 非法颜色不崩且返回 null`() {
        listOf(
            null, "", "   ", "6750A4", "#GGGGGG", "#6750A", "#12345", "#123456789",
            "red", "#zzz", "#"
        ).forEach { raw ->
            assertThat(theme_runtime.parse_color(raw)).isNull()
        }
    }

    @Test
    fun `seed_hex 输出 RRGGBB 且丢弃 alpha`() {
        theme_runtime.set_seed(0x80123456.toInt())
        assertThat(theme_runtime.seed_hex()).isEqualTo("#123456")
        theme_runtime.set_seed(0xFF6750A4.toInt())
        assertThat(theme_runtime.seed_hex()).isEqualTo("#6750A4")
    }

    @Test
    fun `is_night 按 uiMode NIGHT 段判断`() {
        // Configuration.UI_MODE_NIGHT_YES = 0x20, _NO = 0x10, _UNDEFINED = 0x0（编译期内联）
        assertThat(theme_runtime.is_night(0x20)).isTrue()
        assertThat(theme_runtime.is_night(0x10)).isFalse()
        assertThat(theme_runtime.is_night(0x0)).isFalse()
    }

    @Test
    fun `reset_session 恢复全部默认内存态`() {
        theme_runtime.set_seed(0xFF123456.toInt())
        theme_runtime.dark_mode = "dark"
        theme_runtime.back_pressed_subscribed = true
        theme_runtime.fullscreen = true
        theme_runtime.keep_screen_on = true
        theme_runtime.orientation_mode = "portrait"
        theme_runtime.status_bar_color = 0xFF000000.toInt()
        theme_runtime.status_bar_transparent = true
        theme_runtime.nav_bar_color = 0xFF000000.toInt()
        theme_runtime.nav_bar_transparent = true
        theme_runtime.reset_session()
        assertThat(theme_runtime.seed_color).isNull()
        assertThat(theme_runtime.dark_mode).isEqualTo("system")
        assertThat(theme_runtime.back_pressed_subscribed).isFalse()
        assertThat(theme_runtime.fullscreen).isFalse()
        assertThat(theme_runtime.keep_screen_on).isFalse()
        assertThat(theme_runtime.orientation_mode).isNull()
        assertThat(theme_runtime.status_bar_color).isNull()
        assertThat(theme_runtime.status_bar_transparent).isFalse()
        assertThat(theme_runtime.nav_bar_color).isNull()
        assertThat(theme_runtime.nav_bar_transparent).isFalse()
    }
}
