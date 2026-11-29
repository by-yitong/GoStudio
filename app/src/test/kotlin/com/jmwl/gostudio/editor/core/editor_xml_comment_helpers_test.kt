package com.jmwl.gostudio.editor.core

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.jmwl.gostudio.runtime.strip_xml_comments
import com.jmwl.gostudio.ui.screens.editor.editor_parse_widget_binding_tags
import org.junit.Test
import kotlin.random.Random

/**
 * XML 注释切换回归：布局里「注释掉」的控件必须真的不再被解析，
 * 注释与取消注释要无损往返，已有的注释不能被套娃（XML 注释不能嵌套，也不能含 `--`）。
 */
class editor_xml_comment_helpers_test {

    private val layout_lines = listOf(
        "<LinearLayout orientation=\"vertical\">",
        "    <Button id=\"btn\" text=\"登录\"/>",
        "</LinearLayout>"
    )

    /** 模拟编辑器侧的一次切换：按状态给出的顺序，把编辑逐个应用到各行。 */
    private fun apply(lines: List<String>, state: xml_block_comment_state): List<String> {
        val result = lines.toMutableList()
        state.edits.forEach { edit ->
            val line_text = result[edit.line]
            result[edit.line] = line_text.substring(0, edit.column) +
                edit.inserted_text +
                line_text.substring(edit.column + edit.removed_length)
        }
        return result
    }

    /** 光标在 [line] 行（或选中 [line, last_line]）时点一下注释按钮之后的全文本。 */
    private fun toggle(lines: List<String>, line: Int, last_line: Int = line): List<String>? {
        val state = create_xml_block_comment_state(lines, line, last_line) ?: return null
        assert_back_to_front(state.edits)
        return apply(lines, state)
    }

    /** 光标在 [line] 行时按钮的动作：true 取消注释，false 注释，null 按钮不可用。 */
    private fun should_uncomment(lines: List<String>, line: Int): Boolean? =
        create_xml_block_comment_state(lines, line, line)?.should_uncomment

    /** 约定：编辑按从后往前排，照顺序应用时前面编辑的列号不受影响。 */
    private fun assert_back_to_front(edits: List<xml_block_comment_edit>) {
        edits.map { edit -> edit.line to edit.column }.zipWithNext().forEach { (first, second) ->
            val is_earlier = first.first > second.first ||
                (first.first == second.first && first.second > second.second)
            assertThat(is_earlier).isTrue()
        }
    }

    // ---------- 注释 ----------

    @Test
    fun `comments the cursor line with a real xml comment`() {
        assertThat(toggle(layout_lines, 1)).containsExactly(
            "<LinearLayout orientation=\"vertical\">",
            "    <!-- <Button id=\"btn\" text=\"登录\"/> -->",
            "</LinearLayout>"
        ).inOrder()
    }

    @Test
    fun `commented out widget is no longer parsed`() {
        val original = layout_lines.joinToString("\n")
        val commented = toggle(layout_lines, 1)!!.joinToString("\n")

        // 控件声明生成器（XmlPullParser）：注释掉的控件不能再收进生成的声明里
        assertThat(editor_parse_widget_binding_tags(original).getOrThrow()).containsExactly("btn" to "Button")
        assertThat(editor_parse_widget_binding_tags(commented).getOrThrow()).isEmpty()
        // 运行时加载前会剔除注释，剔除后也不剩这个控件
        assertThat(strip_xml_comments(commented)).doesNotContain("btn")
    }

    @Test
    fun `comments a multi line selection keeping every line as is`() {
        val lines = listOf(
            "<LinearLayout orientation=\"vertical\">",
            "    <TextView id=\"tv_title\"/>",
            "\t<Button id=\"btn\" text=\"登录\"/>",
            "</LinearLayout>"
        )
        assertThat(toggle(lines, 1, 2)).containsExactly(
            "<LinearLayout orientation=\"vertical\">",
            "    <!-- <TextView id=\"tv_title\"/>",
            "\t<Button id=\"btn\" text=\"登录\"/> -->",
            "</LinearLayout>"
        ).inOrder()
    }

    @Test
    fun `blank lines at the edges of the selection stay outside the comment`() {
        val lines = listOf("", "    <Button id=\"btn\"/>", "", "    <TextView id=\"tv\"/>", "   ")
        assertThat(toggle(lines, 0, 4)).containsExactly(
            "",
            "    <!-- <Button id=\"btn\"/>",
            "",
            "    <TextView id=\"tv\"/> -->",
            "   "
        ).inOrder()
    }

    @Test
    fun `selection of only blank lines does nothing`() {
        assertThat(create_xml_block_comment_state(listOf("", "   ", "\t"), 0, 2)).isNull()
    }

    @Test
    fun `button offers uncomment when the cursor is on commented content`() {
        val commented = toggle(layout_lines, 1)!!

        assertThat(should_uncomment(layout_lines, 1)).isFalse()
        assertThat(should_uncomment(commented, 1)).isTrue()
        // 没被注释的相邻行还是「注释」
        assertThat(should_uncomment(commented, 0)).isFalse()
    }

    // ---------- 取消注释 ----------

    @Test
    fun `uncomment restores the original text byte for byte`() {
        val commented = toggle(layout_lines, 1)!!

        assertThat(toggle(commented, 1)).isEqualTo(layout_lines)
    }

    @Test
    fun `multi line comment round trips from any line inside it`() {
        val commented = toggle(layout_lines, 0, 2)!!

        for (line in commented.indices) {
            assertWithMessage("光标在第 $line 行").that(should_uncomment(commented, line)).isTrue()
            assertWithMessage("光标在第 $line 行").that(toggle(commented, line)).isEqualTo(layout_lines)
        }
    }

    @Test
    fun `selection of part of a comment uncomments the whole comment`() {
        val commented = toggle(layout_lines, 0, 2)!!

        assertThat(toggle(commented, 1, 1)).isEqualTo(layout_lines)
    }

    @Test
    fun `multi line comment is recognized from a line indented less than its open marker`() {
        val lines = listOf(
            "<LinearLayout>",
            "        <!-- <Button id=\"btn\"/>",
            "    <TextView id=\"tv\"/> -->",
            "</LinearLayout>"
        )
        val expected = listOf(
            "<LinearLayout>",
            "        <Button id=\"btn\"/>",
            "    <TextView id=\"tv\"/>",
            "</LinearLayout>"
        )

        for (line in 1..2) {
            assertWithMessage("光标在第 $line 行").that(should_uncomment(lines, line)).isTrue()
            assertWithMessage("光标在第 $line 行").that(toggle(lines, line)).isEqualTo(expected)
        }
    }

    @Test
    fun `unclosed comment with an indented open marker covers the less indented lines after it`() {
        val lines = listOf("    <!-- <Button id=\"btn\"/>", "  <TextView id=\"tv\"/>")

        assertThat(should_uncomment(lines, 1)).isTrue()
        assertThat(toggle(lines, 1)).containsExactly("    <Button id=\"btn\"/>", "  <TextView id=\"tv\"/>")
    }

    @Test
    fun `indentation and trailing whitespace survive a round trip`() {
        val lines = listOf(
            "\t\t<Button id=\"btn\" text=\"登录\"/>  ",
            "",
            "  \t<TextView text=\"a > b\"/> "
        )
        val commented = toggle(lines, 0, 2)!!
        assertThat(commented).containsExactly(
            "\t\t<!-- <Button id=\"btn\" text=\"登录\"/>  ",
            "",
            "  \t<TextView text=\"a > b\"/> --> "
        ).inOrder()

        assertThat(toggle(commented, 0, 2)).isEqualTo(lines)
        assertThat(toggle(commented, 1, 2)).isEqualTo(lines)
    }

    @Test
    fun `hand written comment without inner spaces loses only the markers`() {
        assertThat(toggle(listOf("    <!--登录按钮-->"), 0)).containsExactly("    登录按钮")
    }

    @Test
    fun `markers on their own lines are removed without touching indentation`() {
        val lines = listOf(
            "<LinearLayout>",
            "    <!--",
            "        <Button id=\"btn\"/>",
            "    -->",
            "</LinearLayout>"
        )
        val expected = listOf(
            "<LinearLayout>",
            "    ",
            "        <Button id=\"btn\"/>",
            "    ",
            "</LinearLayout>"
        )

        // 光标在 `<!--` 行、内容行、`-->` 行都一样
        assertThat(toggle(lines, 1)).isEqualTo(expected)
        assertThat(toggle(lines, 2)).isEqualTo(expected)
        assertThat(toggle(lines, 3)).isEqualTo(expected)
    }

    @Test
    fun `whitespace after the close marker is kept`() {
        assertThat(toggle(listOf("<!-- <Button id=\"btn\"/> -->  "), 0)).containsExactly("<Button id=\"btn\"/>  ")
    }

    @Test
    fun `whitespace next to a marker on its own line is kept`() {
        val lines = listOf("    <!-- ", "        <Button id=\"btn\"/>", "\t--> ")
        // 定界符单独成行时，旁边的空白是缩进或行尾空白，不是注释加的那个空格
        val expected = listOf("     ", "        <Button id=\"btn\"/>", "\t ")

        assertThat(should_uncomment(lines, 0)).isTrue()
        assertThat(toggle(lines, 0)).isEqualTo(expected)
        assertThat(toggle(lines, 2)).isEqualTo(expected)
    }

    @Test
    fun `unclosed comment only loses its open marker`() {
        val lines = listOf("    <!-- <Button id=\"btn\"/>", "    <TextView id=\"tv\"/>")

        assertThat(should_uncomment(lines, 1)).isTrue()
        assertThat(toggle(lines, 1)).containsExactly("    <Button id=\"btn\"/>", "    <TextView id=\"tv\"/>")
    }

    @Test
    fun `comment ends at its first close marker`() {
        // XML 注释不嵌套：第一个 `-->` 就结束了注释，后面的内容本来就在注释外
        assertThat(toggle(listOf("<!-- a <!-- b -->"), 0)).containsExactly("a <!-- b")
    }

    // ---------- 不处理的情况 ----------

    @Test
    fun `content with a double hyphen is skipped`() {
        val lines = listOf(
            "    <Button id=\"btn\" text=\"a--b\"/>",
            "    <TextView text=\"https://example.com/a--b\"/>",
            "---",
            "<!-- 说明 --> <Button id=\"btn\"/>",
            "<Button id=\"btn\"/> <!-- 说明 -->"
        )
        for (line in lines) {
            assertWithMessage(line).that(create_xml_block_comment_state(listOf(line), 0, 0)).isNull()
        }
    }

    @Test
    fun `double hyphen on a middle line also skips the whole selection`() {
        val lines = listOf("<LinearLayout>", "    <TextView text=\"a--b\"/>", "</LinearLayout>")

        assertThat(create_xml_block_comment_state(lines, 0, 2)).isNull()
    }

    @Test
    fun `selection containing an existing comment is never nested`() {
        val lines = listOf("<Button id=\"btn\"/>", "<!-- 说明 -->", "<TextView id=\"tv\"/>")

        assertThat(create_xml_block_comment_state(lines, 0, 2)).isNull()
        // 只选那条注释本身：取消注释
        assertThat(toggle(lines, 1)).containsExactly("<Button id=\"btn\"/>", "说明", "<TextView id=\"tv\"/>")
    }

    @Test
    fun `selection reaching past the end of a comment is skipped`() {
        val lines = listOf("<!-- a", "b -->", "c")

        assertThat(create_xml_block_comment_state(lines, 0, 2)).isNull()
        assertThat(create_xml_block_comment_state(lines, 1, 2)).isNull()
        assertThat(toggle(lines, 0, 1)).containsExactly("a", "b", "c")
    }

    @Test
    fun `stray close marker does not hide a comment started later`() {
        val lines = listOf("a -->", "<Button id=\"btn\"/>")

        assertThat(should_uncomment(lines, 1)).isFalse()
        assertThat(toggle(lines, 1)).containsExactly("a -->", "<!-- <Button id=\"btn\"/> -->")
    }

    @Test
    fun `out of range lines are clamped`() {
        assertThat(toggle(layout_lines, 5)).isEqualTo(toggle(layout_lines, 2))
        assertThat(create_xml_block_comment_state(emptyList(), 0, 0)).isNull()
    }

    // ---------- 随机抽查 ----------

    /**
     * 逐行扫描的各种边界（缩进不一样的多行注释、没闭合的注释、注释外面的 `-->`）手写用例容易漏，
     * 这里在随机文档上和朴素判定对照：把各行拼平，按 `<!--` 到第一个 `-->` 找注释，看目标内容是否整个落在一条里。
     */
    @Test
    fun `line scan agrees with a flattened text scan on random documents`() {
        val alphabet = listOf('<', '!', '-', '>', 'a', ' ', '\t')
        val random = Random(20261129)
        repeat(5_000) {
            val lines = List(1 + random.nextInt(5)) {
                buildString { repeat(random.nextInt(0, 10)) { append(alphabet[random.nextInt(alphabet.size)]) } }
            }
            val start_line = random.nextInt(lines.size)
            val end_line = start_line + random.nextInt(lines.size - start_line)
            val label = "lines=$lines range=$start_line..$end_line"

            val flat = lines.joinToString("\n")
            val target = flat_target(lines, start_line, end_line)
            val state = create_xml_block_comment_state(lines, start_line, end_line)
            if (target == null) {
                assertWithMessage(label).that(state).isNull()
                return@repeat
            }

            val inside = flat_comments(flat).any { comment -> comment.first <= target.first && target.last <= comment.last }
            val skipped = !inside && flat.substring(target.first, target.last + 1).contains("--")
            if (skipped) {
                assertWithMessage(label).that(state).isNull()
                return@repeat
            }
            assertWithMessage(label).that(state).isNotNull()
            assertWithMessage(label).that(state!!.should_uncomment).isEqualTo(inside)

            if (!state.should_uncomment) {
                // 注释之后同一范围必须判定为在注释里，再切一次逐字节还原
                val toggled = apply(lines, state)
                val back = create_xml_block_comment_state(toggled, start_line, end_line)
                assertWithMessage("$label -> $toggled").that(back?.should_uncomment).isTrue()
                assertWithMessage("$label -> $toggled").that(apply(toggled, back!!)).isEqualTo(lines)
            }
        }
    }

    /** 目标内容在拼平文本里的区间，定义与被测函数相同：首末非空行的首末非空白字符。 */
    private fun flat_target(lines: List<String>, start_line: Int, end_line: Int): IntRange? {
        val first = (start_line..end_line).firstOrNull { line -> lines[line].isNotBlank() } ?: return null
        val last = (start_line..end_line).last { line -> lines[line].isNotBlank() }
        fun line_start(line: Int) = lines.subList(0, line).sumOf { it.length + 1 }
        val start = line_start(first) + lines[first].indexOfFirst { !it.isWhitespace() }
        val end = line_start(last) + lines[last].indexOfLast { !it.isWhitespace() }
        return start..end
    }

    /** 拼平文本里的各条注释区间。没闭合的注释延伸到文末。 */
    private fun flat_comments(flat: String): List<IntRange> {
        val comments = mutableListOf<IntRange>()
        var position = 0
        while (true) {
            val open = flat.indexOf("<!--", position)
            if (open < 0) return comments
            val close = flat.indexOf("-->", open + 4)
            if (close < 0) {
                comments += open until flat.length
                return comments
            }
            comments += open until close + 3
            position = close + 3
        }
    }
}
