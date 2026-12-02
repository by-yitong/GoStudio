package com.gostudio.appui.runtime

import android.graphics.Typeface
import android.text.util.Linkify
import android.view.View
import android.widget.AbsListView
import android.widget.GridView
import android.widget.GridLayout
import android.widget.LinearLayout
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class layout_loader_attribute_test {
    private val app_loader = File("src/main/kotlin/com/gostudio/appui/runtime/runtime_layout_loader.kt")
    private val shell_loader = File("../../shell/src/main/kotlin/com/jmwl/gostudio/shell/runtime_layout_loader.kt")

    @Test
    fun `text style values become typeface weights`() {
        assertThat(text_style_of("normal")).isEqualTo(Typeface.NORMAL)
        assertThat(text_style_of("bold")).isEqualTo(Typeface.BOLD)
        assertThat(text_style_of("italic")).isEqualTo(Typeface.ITALIC)
        assertThat(text_style_of("bold|italic")).isEqualTo(Typeface.BOLD or Typeface.ITALIC)

        assertThat(text_style_of(" italic | BOLD ")).isEqualTo(Typeface.BOLD or Typeface.ITALIC)

        assertThat(text_style_of("1")).isEqualTo(Typeface.NORMAL)
        assertThat(text_style_of("")).isEqualTo(Typeface.NORMAL)
        assertThat(text_style_of("bold|underlined")).isEqualTo(Typeface.BOLD)
    }

    @Test
    fun `a button with a light background gets dark text unless a text colour is given`() {
        assertThat(text_color_on(0xFFFFFFFF.toInt())).isEqualTo(0xE1000000.toInt())
        assertThat(text_color_on(0xFFFFFF00.toInt())).isEqualTo(0xE1000000.toInt())
        assertThat(text_color_on(0xFF123456.toInt())).isEqualTo(0xFFFFFFFF.toInt())
        assertThat(text_color_on(0xFF673AB7.toInt())).isEqualTo(0xFFFFFFFF.toInt())

        val app = app_loader.readText()
        val shell = shell_loader.readText()
        val expected = "if (!attrs.containsKey(\"textColor\")) view.setTextColor(ColorStateList.valueOf(text_color_on(it)))"
        assertThat(app).contains(expected)
        assertThat(shell).contains(expected)
    }

    @Test
    fun `keyword values become the constants the widgets expect`() {
        assertThat(link_mask_of("web|phone")).isEqualTo(Linkify.WEB_URLS or Linkify.PHONE_NUMBERS)
        assertThat(link_mask_of("all")).isEqualTo(Linkify.ALL)
        assertThat(link_mask_of("")).isEqualTo(0)
        assertThat(choice_mode_of("single")).isEqualTo(AbsListView.CHOICE_MODE_SINGLE)
        assertThat(choice_mode_of("multiple")).isEqualTo(AbsListView.CHOICE_MODE_MULTIPLE)
        assertThat(choice_mode_of("")).isEqualTo(AbsListView.CHOICE_MODE_NONE)
        assertThat(over_scroll_mode_of("never")).isEqualTo(View.OVER_SCROLL_NEVER)
        assertThat(over_scroll_mode_of("always")).isEqualTo(View.OVER_SCROLL_ALWAYS)
        assertThat(over_scroll_mode_of("")).isEqualTo(View.OVER_SCROLL_IF_CONTENT_SCROLLS)
        assertThat(grid_alignment_mode_of("alignBounds")).isEqualTo(GridLayout.ALIGN_BOUNDS)
        assertThat(grid_alignment_mode_of("")).isEqualTo(GridLayout.ALIGN_MARGINS)
        assertThat(grid_stretch_mode_of("spacingWidthUniform")).isEqualTo(GridView.STRETCH_SPACING_UNIFORM)
        assertThat(grid_stretch_mode_of("")).isEqualTo(GridView.STRETCH_COLUMN_WIDTH)
        assertThat(show_dividers_of("beginning|middle")).isEqualTo(
            LinearLayout.SHOW_DIVIDER_BEGINNING or LinearLayout.SHOW_DIVIDER_MIDDLE
        )
        assertThat(show_dividers_of("none")).isEqualTo(0)
    }

    @Test
    fun `the app loader and the packaged shell loader turn attributes into the same calls`() {
        assumeTrue("找不到加载器的源文件（要在 app 模块目录下跑）", app_loader.isFile && shell_loader.isFile)
        val app = app_loader.readText()
        val shell = shell_loader.readText()

        listOf(
            "apply_common_attributes" to "private fun apply_common_attributes",
            "apply_known_attribute" to "private fun apply_known_attribute",
            "apply_reflection_attribute" to "private fun apply_reflection_attribute",
            "coerce" to "private fun coerce",
            "text_style_of" to "internal fun text_style_of",
            "truncate_at_of" to "internal fun truncate_at_of",
            "link_mask_of" to "internal fun link_mask_of",
            "choice_mode_of" to "internal fun choice_mode_of",
            "over_scroll_mode_of" to "internal fun over_scroll_mode_of",
            "grid_alignment_mode_of" to "internal fun grid_alignment_mode_of",
            "grid_stretch_mode_of" to "internal fun grid_stretch_mode_of",
            "show_dividers_of" to "internal fun show_dividers_of",
            "box_background_mode_of" to "private fun box_background_mode_of",
            "button_icon_gravity_of" to "private fun button_icon_gravity_of",
            "apply_shape" to "private fun apply_shape",
            "clip_to_rounded_rect" to "private fun clip_to_rounded_rect",
            "load_drawable" to "private fun load_drawable",
            "apply_compound_drawables" to "private fun apply_compound_drawables",
            "factory_for" to "private fun factory_for"
        ).forEach { (name, marker) ->
            assertWithMessage("$name 在两份加载器里不一样").that(section(app, marker)).isEqualTo(section(shell, marker))
        }
    }

    private fun section(source: String, marker: String): String {
        val start = source.indexOf(marker)
        check(start >= 0) { "找不到 $marker" }
        val ends = listOf("\n    }\n", "\n}\n").map { source.indexOf(it, start) }.filter { it > start }
        val end = ends.minOrNull() ?: error("$marker 没有收尾")
        return source.substring(start, end)
    }
}
