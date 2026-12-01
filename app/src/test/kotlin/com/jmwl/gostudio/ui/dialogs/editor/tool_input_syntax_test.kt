package com.jmwl.gostudio.ui.dialogs.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.style.TextDecoration
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.ui.theme.dark_app_colors
import com.jmwl.gostudio.ui.theme.light_app_colors
import org.junit.Test

class tool_input_syntax_test {

    private fun tokens(text: String): List<Pair<String, tool_input_token_kind>> =
        tool_input_tokens(text).map { text.substring(it.range.min, it.range.max) to it.kind }

    @Test
    fun `键 字符串 数字 字面量和标点各归各类且顺序不变`() {
        assertThat(tokens("""{"name": "a:b", "n": -1.5e3, "ok": true, "x": null, "a": [1, 2]}"""))
            .containsExactly(
                "{" to tool_input_token_kind.PUNCTUATION,
                "\"name\"" to tool_input_token_kind.KEY,
                ":" to tool_input_token_kind.PUNCTUATION,
                "\"a:b\"" to tool_input_token_kind.STRING,
                "," to tool_input_token_kind.PUNCTUATION,
                "\"n\"" to tool_input_token_kind.KEY,
                ":" to tool_input_token_kind.PUNCTUATION,
                "-1.5e3" to tool_input_token_kind.NUMBER,
                "," to tool_input_token_kind.PUNCTUATION,
                "\"ok\"" to tool_input_token_kind.KEY,
                ":" to tool_input_token_kind.PUNCTUATION,
                "true" to tool_input_token_kind.LITERAL,
                "," to tool_input_token_kind.PUNCTUATION,
                "\"x\"" to tool_input_token_kind.KEY,
                ":" to tool_input_token_kind.PUNCTUATION,
                "null" to tool_input_token_kind.LITERAL,
                "," to tool_input_token_kind.PUNCTUATION,
                "\"a\"" to tool_input_token_kind.KEY,
                ":" to tool_input_token_kind.PUNCTUATION,
                "[" to tool_input_token_kind.PUNCTUATION,
                "1" to tool_input_token_kind.NUMBER,
                "," to tool_input_token_kind.PUNCTUATION,
                "2" to tool_input_token_kind.NUMBER,
                "]" to tool_input_token_kind.PUNCTUATION,
                "}" to tool_input_token_kind.PUNCTUATION
            ).inOrder()
    }

    @Test
    fun `单引号字符串和裸键按容错语法着色`() {
        assertThat(tokens("{name: 'Go', tags: [1, 2]}")).containsExactly(
            "{" to tool_input_token_kind.PUNCTUATION,
            "name" to tool_input_token_kind.KEY,
            ":" to tool_input_token_kind.PUNCTUATION,
            "'Go'" to tool_input_token_kind.STRING,
            "," to tool_input_token_kind.PUNCTUATION,
            "tags" to tool_input_token_kind.KEY,
            ":" to tool_input_token_kind.PUNCTUATION,
            "[" to tool_input_token_kind.PUNCTUATION,
            "1" to tool_input_token_kind.NUMBER,
            "," to tool_input_token_kind.PUNCTUATION,
            "2" to tool_input_token_kind.NUMBER,
            "]" to tool_input_token_kind.PUNCTUATION,
            "}" to tool_input_token_kind.PUNCTUATION
        ).inOrder()
    }

    @Test
    fun `转义引号不会提前结束字符串 未闭合的字符串不着色`() {
        assertThat(tokens("""{"a\"b": "c\\d"}""" + "\n" + "\"broken"))
            .containsExactly(
                "{" to tool_input_token_kind.PUNCTUATION,
                "\"a\\\"b\"" to tool_input_token_kind.KEY,
                ":" to tool_input_token_kind.PUNCTUATION,
                "\"c\\\\d\"" to tool_input_token_kind.STRING,
                "}" to tool_input_token_kind.PUNCTUATION
            ).inOrder()
    }

    @Test
    fun `后面没有冒号的词不着色 带前缀的字面量不当成字面量`() {
        assertThat(tokens("{ \"a\": hello, \"b\": truly, \"c\": nullable }").map { it.second })
            .containsExactly(
                tool_input_token_kind.PUNCTUATION,
                tool_input_token_kind.KEY,
                tool_input_token_kind.PUNCTUATION,
                tool_input_token_kind.PUNCTUATION,
                tool_input_token_kind.KEY,
                tool_input_token_kind.PUNCTUATION,
                tool_input_token_kind.PUNCTUATION,
                tool_input_token_kind.KEY,
                tool_input_token_kind.PUNCTUATION,
                tool_input_token_kind.PUNCTUATION
            ).inOrder()
    }

    @Test
    fun `超过上限的输入不着色`() {
        val huge = " ".repeat(TOOL_INPUT_HIGHLIGHT_LIMIT) + """{"a": 1}"""
        assertThat(tool_input_tokens(huge)).isEmpty()
        assertThat(tokens(" ".repeat(TOOL_INPUT_HIGHLIGHT_LIMIT - 1) + "1")).containsExactly("1" to tool_input_token_kind.NUMBER)
    }

    @Test
    fun `着色只改颜色 文字和位置都不变并保留输入法下划线`() {
        val underline = SpanStyle(textDecoration = TextDecoration.Underline)
        val source = buildAnnotatedString {
            append("{\"a\": 1}")
            addStyle(underline, 1, 4)
        }
        val highlighted = highlight_tool_input(source, dark_app_colors)

        assertThat(highlighted.text).isEqualTo(source.text)
        assertThat(highlighted.spanStyles.map { it.start to it.end })
            .containsExactly(1 to 4, 0 to 1, 1 to 4, 4 to 5, 6 to 7, 7 to 8).inOrder()
        assertThat(highlighted.spanStyles.filter { it.item.textDecoration == TextDecoration.Underline })
            .containsExactly(AnnotatedString.Range(underline, 1, 4))
        assertThat(highlighted.spanStyles.filter { it.item.color != Color.Unspecified }.map { it.item.color })
            .containsExactly(
                dark_app_colors.subtitle,
                dark_app_colors.title_highlight,
                dark_app_colors.subtitle,
                dark_app_colors.warning,
                dark_app_colors.subtitle
            ).inOrder()
    }

    @Test
    fun `没有可着色的内容时原样返回`() {
        val source = AnnotatedString("plain words only")
        assertThat(highlight_tool_input(source, dark_app_colors)).isSameInstanceAs(source)
    }

    @Test
    fun `统计文字按换行数行数 按字符数计字符数`() {
        assertThat(tool_input_stats("{\n  \"a\": 1\n}")).isEqualTo("3 行 · 12 字符")
        assertThat(tool_input_stats("a\n")).isEqualTo("2 行 · 2 字符")
        assertThat(tool_input_stats("中文")).isEqualTo("1 行 · 2 字符")
    }

    @Test
    fun `深浅主题各自的语义色`() {
        for (colors in listOf(dark_app_colors, light_app_colors)) {
            assertThat(tool_input_token_color(tool_input_token_kind.KEY, colors)).isEqualTo(colors.title_highlight)
            assertThat(tool_input_token_color(tool_input_token_kind.STRING, colors)).isEqualTo(colors.success)
            assertThat(tool_input_token_color(tool_input_token_kind.NUMBER, colors)).isEqualTo(colors.warning)
            assertThat(tool_input_token_color(tool_input_token_kind.LITERAL, colors)).isEqualTo(colors.warning)
            assertThat(tool_input_token_color(tool_input_token_kind.PUNCTUATION, colors)).isEqualTo(colors.subtitle)
        }
    }

    @Test
    fun `可视化变换返回原文和恒等的位置映射`() {
        val source = AnnotatedString("{\n  \"name\": \"Go\"\n}")
        val transformed = tool_input_visual_transformation(dark_app_colors).filter(source)

        assertThat(transformed.text.text).isEqualTo(source.text)
        assertThat(transformed.offsetMapping.originalToTransformed(0)).isEqualTo(0)
        assertThat(transformed.offsetMapping.originalToTransformed(source.length)).isEqualTo(source.length)
        assertThat(transformed.offsetMapping.transformedToOriginal(9)).isEqualTo(9)
        assertThat(transformed.text.spanStyles.map { TextRange(it.start, it.end) })
            .containsExactly(TextRange(0, 1), TextRange(4, 10), TextRange(10, 11), TextRange(12, 16), TextRange(17, 18))
    }
}
