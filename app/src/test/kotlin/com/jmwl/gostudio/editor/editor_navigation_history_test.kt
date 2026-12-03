package com.jmwl.gostudio.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class editor_navigation_history_test {

    @Test
    fun `going back walks through the places the cursor was before each jump`() {
        val history = editor_navigation_history()
        assertThat(history.can_go_back).isFalse()

        history.record(editor_navigation_location("a.go", 10, 5))
        history.record(editor_navigation_location("b.go", 3, 1))
        assertThat(history.can_go_back).isTrue()

        assertThat(history.back()).isEqualTo(editor_navigation_location("b.go", 3, 1))
        assertThat(history.back()).isEqualTo(editor_navigation_location("a.go", 10, 5))
        assertThat(history.back()).isNull()
        assertThat(history.can_go_back).isFalse()
    }

    @Test
    fun `jumping to the same place twice in a row is remembered once`() {
        val history = editor_navigation_history()
        val here = editor_navigation_location("a.go", 1, 1)

        history.record(here)
        history.record(here)

        assertThat(history.back()).isEqualTo(here)
        assertThat(history.back()).isNull()
    }

    @Test
    fun `the oldest places are dropped when there are too many`() {
        val history = editor_navigation_history(limit = 3)
        (0 until 10).forEach { history.record(editor_navigation_location("a.go", it, 0)) }

        assertThat(history.back()).isEqualTo(editor_navigation_location("a.go", 9, 0))
        assertThat(history.back()).isEqualTo(editor_navigation_location("a.go", 8, 0))
        assertThat(history.back()).isEqualTo(editor_navigation_location("a.go", 7, 0))
        assertThat(history.back()).isNull()
    }
}
