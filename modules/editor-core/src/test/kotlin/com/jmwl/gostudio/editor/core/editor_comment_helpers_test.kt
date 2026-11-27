package com.jmwl.gostudio.editor.core

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class editor_comment_helpers_test {

    @Test
    fun `block comment range requires close token at the end`() {
        val range = block_comment_range_of("/* 注释 */", "/*", "*/")
        assertThat(range).isEqualTo(editor_block_comment_range(0, 8))
    }

    @Test
    fun `block comment range allows surrounding whitespace`() {
        val range = block_comment_range_of("  /* 注释 */  ", "/*", "*/")
        assertThat(range).isEqualTo(editor_block_comment_range(2, 10))
    }

    @Test
    fun `selection with code after the close token is not treated as commented`() {
        assertThat(block_comment_range_of("/* 注释 */ + 1", "/*", "*/")).isNull()
    }

    @Test
    fun `selection with code before the open token is not treated as commented`() {
        assertThat(block_comment_range_of("x /* 注释 */", "/*", "*/")).isNull()
    }

    @Test
    fun `close token inside the middle does not count`() {
        assertThat(block_comment_range_of("/* a */ b */", "/*", "*/")).isNull()
        assertThat(block_comment_range_of("/* a */ b /* c */", "/*", "*/")).isNull()
    }

    @Test
    fun `uncommented selection returns null`() {
        assertThat(block_comment_range_of("val x = 1", "/*", "*/")).isNull()
    }

    @Test
    fun `empty tokens return null`() {
        assertThat(block_comment_range_of("/* x */", "", "*/")).isNull()
        assertThat(block_comment_range_of("/* x */", "/*", "")).isNull()
    }

    @Test
    fun `hash line comments are toggleable only once`() {
        assertThat(is_toggleable_line_comment("# note", "#")).isTrue()
        assertThat(is_toggleable_line_comment("## note", "#")).isFalse()
        assertThat(is_toggleable_line_comment("#note", "#")).isTrue()
    }

    @Test
    fun `dash line comments are toggleable only once`() {
        assertThat(is_toggleable_line_comment("-- note", "--")).isTrue()
        assertThat(is_toggleable_line_comment("---- note", "--")).isFalse()
        assertThat(is_toggleable_line_comment("--- note", "--")).isFalse()
    }

    @Test
    fun `slash slash comments reject shebang style markers`() {
        assertThat(is_toggleable_line_comment("// note", "//")).isTrue()
        assertThat(is_toggleable_line_comment("//! note", "//")).isFalse()
        assertThat(is_toggleable_line_comment("/// note", "//")).isFalse()
    }

    @Test
    fun `line comment state decides comment or uncomment for mixed selection`() {
        val state = create_line_comment_state(
            lines = listOf(0 to "// done", 1 to "val x = 1"),
            comment_token = "//"
        )
        assertThat(state).isNotNull()
        assertThat(state!!.should_uncomment).isFalse()

        val all_commented = create_line_comment_state(
            lines = listOf(0 to "// done", 1 to "// also"),
            comment_token = "//"
        )
        assertThat(all_commented!!.should_uncomment).isTrue()
    }
}
