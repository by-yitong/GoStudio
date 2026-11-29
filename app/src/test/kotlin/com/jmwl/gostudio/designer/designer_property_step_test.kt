package com.jmwl.gostudio.designer

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** 属性面板里步进键（− / +）按一下之后的值。算错了用户会看到「没设字号，按一下加号字变得只有 1sp」。 */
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
        // 打了一半的值读不出数字：也按 0 起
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
}
