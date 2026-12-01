package io.github.rosemoe.sora.text

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ContentTextEqualsTest {

    @Test
    fun `formatting that changes nothing leaves the text equal to its source`() {
        val text = Content("package main\n\nfunc main() {\n\tprintln(1)\n}\n", false)
        val formatted = text.copyText(false)

        formatted.setUndoEnabled(false)

        assertThat(Content.textEquals(text, formatted)).isTrue()
        assertThat(Content.textEquals(text, "package main\n\nfunc main() {\n\tprintln(1)\n}\n")).isTrue()
        assertThat(Content.textEquals("a\nb", StringBuilder("a\nb"))).isTrue()
    }

    @Test
    fun `any real change makes the text differ`() {
        val text = Content("a\nb\n", false)
        val formatted = text.copyText(false)

        formatted.insert(0, 1, "\n")

        assertThat(Content.textEquals(text, formatted)).isFalse()
        assertThat(Content.textEquals(text, Content("a\nb", false))).isFalse()
        assertThat(Content.textEquals(Content("", false), Content("\n", false))).isFalse()
        assertThat(Content.textEquals("ab", "abc")).isFalse()
        assertThat(Content.textEquals("ab", "ba")).isFalse()
    }
}
