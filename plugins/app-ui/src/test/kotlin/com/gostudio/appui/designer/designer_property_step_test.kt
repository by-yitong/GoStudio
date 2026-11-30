package com.gostudio.appui.designer

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class designer_property_step_test {
    @Test
    fun `stepping an unset text size starts from the control's default`() {
        val text_size = property_spec_for("textSize")

        assertThat(stepped_number("", text_size, +1f)).isEqualTo("17")
        assertThat(stepped_number("", text_size, -1f)).isEqualTo("15")
    }

    @Test
    fun `stepping a set text size moves by one`() {
        val text_size = property_spec_for("textSize")

        assertThat(stepped_number("20sp", text_size, +1f)).isEqualTo("21")
        assertThat(stepped_number("20sp", text_size, -1f)).isEqualTo("19")
        assertThat(stepped_number("20.5sp", text_size, +1f)).isEqualTo("21.5")
    }

    @Test
    fun `text size stays inside its range`() {
        val text_size = property_spec_for("textSize")

        assertThat(stepped_number("72sp", text_size, +1f)).isEqualTo("72")
        assertThat(stepped_number("8sp", text_size, -1f)).isEqualTo("8")
    }

    @Test
    fun `values without a default still start from zero`() {
        val margin = property_spec_for("layout_marginTop")

        assertThat(stepped_number("", margin, +4f)).isEqualTo("4")
        assertThat(stepped_number("", margin, -4f)).isEqualTo("0")
        assertThat(stepped_number("12dp", margin, +4f)).isEqualTo("16")

        assertThat(stepped_number(".", margin, +4f)).isEqualTo("4")
    }

    @Test
    fun `plain numbers step from their own minimum`() {
        val lines = property_spec_for("lines")

        assertThat(lines.fallback).isNull()
        assertThat(stepped_number("", lines, +1f)).isEqualTo("1")
        assertThat(stepped_number("", lines, -1f)).isEqualTo("1")
        assertThat(stepped_number("3", lines, +1f)).isEqualTo("4")
    }

    @Test
    fun `stepping a margin that reaches far into the screen does not yank it back`() {
        val margin = property_spec_for("layout_marginTop")

        assertThat(stepped_number("300dp", margin, +4f)).isEqualTo("304")
        assertThat(stepped_number("300dp", margin, -4f)).isEqualTo("296")
        assertThat(stepped_number("0.3", property_spec_for("alpha"), +0.1f)).isEqualTo("0.4")
    }
}
