package com.gostudio.learn

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class learn_assignment_test {

    // ---- code_regions ----

    @Test
    fun code_regions_plain_code_covers_whole_line() {
        assertThat(code_regions("x := 1")).containsExactly(0..5)
    }

    @Test
    fun code_regions_excludes_string_literals_with_quotes() {
        assertThat(code_regions("\"key:=v\"")).isEmpty()
        assertThat(code_regions("`raw:=v`")).isEmpty()
        assertThat(code_regions("'c'")).isEmpty()
    }

    @Test
    fun code_regions_excludes_comments() {
        assertThat(code_regions("// x:=1")).isEmpty()
        assertThat(code_regions("/* x:=1 */")).isEmpty()
        assertThat(code_regions("a := 1 // note := 2")).containsExactly(0..6)
    }

    @Test
    fun code_regions_splits_code_around_block_comment() {
        assertThat(code_regions("a /* x:=1 */ b")).containsExactly(0..1, 12..13).inOrder()
    }

    @Test
    fun code_regions_handles_escaped_quote_inside_string() {
        assertThat(code_regions("\"a\\\"b\" := 1")).containsExactly(6..10)
    }

    @Test
    fun code_regions_unterminated_string_ends_at_line_end() {
        assertThat(code_regions("x := \"abc")).containsExactly(0..4)
    }

    // ---- find_assignment_match ----

    @Test
    fun finds_assignment_in_plain_code() {
        val match = find_assignment_match("x:=1")

        assertThat(match).isNotNull()
        assertThat(match!!.value).isEqualTo("x:=")
    }

    @Test
    fun skips_assignment_inside_string() {
        assertThat(find_assignment_match("\"key:=v\"")).isNull()
    }

    @Test
    fun skips_assignment_inside_comment() {
        assertThat(find_assignment_match("// x:=1")).isNull()
        assertThat(find_assignment_match("/* x:=1 */")).isNull()
    }

    @Test
    fun double_equals_is_not_an_assignment() {
        assertThat(find_assignment_match("if a == b {}")).isNull()
    }

    @Test
    fun finds_code_match_even_when_earlier_match_sits_in_string() {
        val match = find_assignment_match("s := \"a:=b\"")

        assertThat(match).isNotNull()
        assertThat(match!!.range).isEqualTo(0..3)
        assertThat(match.value).isEqualTo("s :=")
    }
}
