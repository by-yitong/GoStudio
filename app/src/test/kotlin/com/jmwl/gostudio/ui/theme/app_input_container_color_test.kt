package com.jmwl.gostudio.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class app_input_container_color_test {

    @Test
    fun `an input on an equally dark surface is lifted off it`() {
        val base = Color(50f / 255, 58f / 255, 65f / 255)
        val surface = Color(49f / 255, 57f / 255, 63f / 255)

        val container = app_input_container_color(base, surface)

        assertThat(container.luminance()).isGreaterThan(surface.luminance() + 0.02f)
        assertThat(container.red).isGreaterThan(base.red)
        assertThat(container.green).isGreaterThan(base.green)
        assertThat(container.blue).isGreaterThan(base.blue)
    }

    @Test
    fun `an input that already stands out from its surface is left alone`() {
        val base = Color(228f / 255, 234f / 255, 233f / 255)
        val surface = Color(240f / 255, 243f / 255, 242f / 255)

        assertThat(app_input_container_color(base, surface)).isEqualTo(base)
    }

    @Test
    fun `an input on an equally light surface is darkened instead`() {
        val base = Color(240f / 255, 243f / 255, 242f / 255)

        val container = app_input_container_color(base, base)

        assertThat(container.luminance()).isLessThan(base.luminance() - 0.02f)
    }
}
