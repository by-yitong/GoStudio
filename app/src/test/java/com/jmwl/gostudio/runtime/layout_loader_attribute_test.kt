package com.jmwl.gostudio.runtime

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

/**
 * 布局 XML 里写死的属性怎么落到控件上（textStyle、ellipsize、url、GridLayout 的方向）。
 * 这些属性靠 Android 的控件才能真正生效，JVM 里验不了渲染；这里钉住能验的两样：
 * 值怎么解析，以及 app 里和打包壳里的两份加载器对属性的处理一字不差。
 */
class layout_loader_attribute_test {

    private val app_loader = File("src/main/kotlin/com/jmwl/gostudio/runtime/runtime_layout_loader.kt")
    private val shell_loader = File("../shell/src/main/kotlin/com/jmwl/gostudio/shell/runtime_layout_loader.kt")

    @Test
    fun `text style values become typeface weights`() {
        assertThat(text_style_of("normal")).isEqualTo(Typeface.NORMAL)
        assertThat(text_style_of("bold")).isEqualTo(Typeface.BOLD)
        assertThat(text_style_of("italic")).isEqualTo(Typeface.ITALIC)
        assertThat(text_style_of("bold|italic")).isEqualTo(Typeface.BOLD or Typeface.ITALIC)
        // 大小写、空格、顺序都不挑
        assertThat(text_style_of(" italic | BOLD ")).isEqualTo(Typeface.BOLD or Typeface.ITALIC)
        // 不认识的写法按 normal 算，不认识的和认识的混着写只认认识的
        assertThat(text_style_of("1")).isEqualTo(Typeface.NORMAL)
        assertThat(text_style_of("")).isEqualTo(Typeface.NORMAL)
        assertThat(text_style_of("bold|underlined")).isEqualTo(Typeface.BOLD)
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

        // 属性名 → 落到控件上的那一串代码。预览专用的部分（for_preview、占位视图）两边本来就不一样，不比
        listOf(
            "apply_common_attributes" to "private fun apply_common_attributes",
            "apply_known_attribute" to "private fun apply_known_attribute",
            "apply_reflection_attribute" to "/** AndroLua 的兜底策略",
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

    /** 从 [marker] 那一行起到这个函数自己的收尾大括号为止的那一段源码（类里的成员缩进 4 格，顶层函数顶格）。 */
    private fun section(source: String, marker: String): String {
        val start = source.indexOf(marker)
        check(start >= 0) { "找不到 $marker" }
        val ends = listOf("\n    }\n", "\n}\n").map { source.indexOf(it, start) }.filter { it > start }
        val end = ends.minOrNull() ?: error("$marker 没有收尾")
        return source.substring(start, end)
    }
}
