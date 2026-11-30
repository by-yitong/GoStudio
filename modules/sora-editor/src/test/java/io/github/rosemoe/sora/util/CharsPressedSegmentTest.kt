package io.github.rosemoe.sora.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CharsPressedSegmentTest {

    private fun segment(text: String, pressedAt: String): Pair<Int, Int>? {
        return Chars.pressedSegment(text, 0, text.length, text.indexOf(pressedAt))
    }

    @Test
    fun `dotted word narrows to the segment under the pressed position`() {
        assertThat(segment("app.Log", "Log")).isEqualTo(4 to 7)
        assertThat(segment("app.Log", "app")).isEqualTo(0 to 3)
        assertThat(segment("fmt.Println(", "Print")).isEqualTo(4 to 11)
        assertThat(segment("a.b.C.d", "C")).isEqualTo(4 to 5)
        assertThat(Chars.pressedSegment("app.Log(", 0, 7, 7)).isEqualTo(4 to 7)
    }

    @Test
    fun `word without separators and non-identifier positions are left alone`() {
        assertThat(Chars.pressedSegment("Log(", 0, 3, 1)).isNull()
        assertThat(segment("Log(", "Log")).isEqualTo(0 to 3)
        assertThat(segment("app.Log", ".")).isNull()
        assertThat(segment("args ...any", "...")).isNull()
        assertThat(segment("a..b", "a")).isEqualTo(0 to 1)
        assertThat(segment("a..b", "b")).isEqualTo(3 to 4)
    }

    @Test
    fun `decimal point inside a number does not split it`() {
        assertThat(segment("3.14", "14")).isNull()
        assertThat(segment("v1.2x", "2x")).isNull()
        assertThat(segment("x1.2", "2")).isNull()
    }

    @Test
    fun `only the given range is considered`() {
        val text = "x := app.Log()"
        val start = text.indexOf("app.Log")
        val end = start + "app.Log".length

        assertThat(Chars.pressedSegment(text, start, end, text.indexOf("Log"))).isEqualTo(9 to 12)
        assertThat(Chars.pressedSegment(text, start, end, end)).isEqualTo(9 to 12)
        assertThat(Chars.pressedSegment(text, start, end, start - 1)).isNull()
        assertThat(Chars.pressedSegment(text, start, start, start)).isNull()
    }
}
