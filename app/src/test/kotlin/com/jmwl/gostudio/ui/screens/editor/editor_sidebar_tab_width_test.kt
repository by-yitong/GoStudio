package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class editor_sidebar_tab_width_test {

    @Test
    fun `tabs share the width of the drawer when they fit`() {
        assertThat(sidebar_tab_width(276.dp, 4).value).isWithin(0.01f).of(69f)
        assertThat(sidebar_tab_width(276.dp, 5).value).isWithin(0.01f).of(55.2f)
    }

    @Test
    fun `tabs keep at least the width a two character label needs`() {
        assertThat(sidebar_tab_width(276.dp, 6).value).isWithin(0.01f).of(54f)
        assertThat(sidebar_tab_width(200.dp, 8).value).isWithin(0.01f).of(54f)
    }

    @Test
    fun `a wide drawer does not stretch the tabs past their old width`() {
        assertThat(sidebar_tab_width(600.dp, 4).value).isWithin(0.01f).of(78f)
        assertThat(sidebar_tab_width(276.dp, 3).value).isWithin(0.01f).of(78f)
        assertThat(sidebar_tab_width(276.dp, 0).value).isWithin(0.01f).of(78f)
    }
}
