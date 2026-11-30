package com.jmwl.gostudio.ui.screens.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class editor_tab_order_test {

    private val tabs = listOf("a.go", "b.go", "c.go", "d.go")
    private val widths = listOf(100, 120, 90, 80)

    @Test
    fun `a tab stays put until its middle passes the neighbour's middle`() {
        val still = tab_drag_shift(tabs, widths, "b.go", 109f, 4)

        assertThat(still.order).isEqualTo(tabs)
        assertThat(still.offset).isEqualTo(109f)

        val past = tab_drag_shift(tabs, widths, "b.go", 110f, 4)
        assertThat(past.order).containsExactly("a.go", "c.go", "b.go", "d.go").inOrder()
        assertThat(past.offset).isEqualTo(16f)
    }

    @Test
    fun `the lifted tab follows the finger across several tabs in both directions`() {
        val right = tab_drag_shift(tabs, widths, "b.go", 250f, 4)
        assertThat(right.order).containsExactly("a.go", "c.go", "d.go", "b.go").inOrder()
        assertThat(right.offset).isEqualTo(72f)
        assertThat(tab_slot_x(right.order, tabs.zip(widths).toMap(), "b.go", 4, 10) + right.offset)
            .isEqualTo(tab_slot_x(tabs, tabs.zip(widths).toMap(), "b.go", 4, 10) + 250f)

        val left = tab_drag_shift(tabs, widths, "c.go", -230f, 4)
        assertThat(left.order).containsExactly("c.go", "a.go", "b.go", "d.go").inOrder()
        assertThat(left.offset).isEqualTo(-2f)
        assertThat(tab_slot_x(left.order, tabs.zip(widths).toMap(), "c.go", 4, 10) + left.offset)
            .isEqualTo(tab_slot_x(tabs, tabs.zip(widths).toMap(), "c.go", 4, 10) - 230f)
    }

    @Test
    fun `the first tab cannot be dragged off the left and the last not off the right`() {
        assertThat(tab_drag_shift(tabs, widths, "a.go", -500f, 4).order).isEqualTo(tabs)
        assertThat(tab_drag_shift(tabs, widths, "a.go", -500f, 4).offset).isEqualTo(-500f)
        assertThat(tab_drag_shift(tabs, widths, "d.go", 500f, 4).order).isEqualTo(tabs)
        assertThat(tab_drag_shift(tabs, widths, "d.go", 500f, 4).offset).isEqualTo(500f)
    }

    @Test
    fun `a tab's slot is the widths and gaps of everything before it`() {
        val measured = tabs.zip(widths).toMap()

        assertThat(tab_slot_x(tabs, measured, "a.go", 4, 10)).isEqualTo(10f)
        assertThat(tab_slot_x(tabs, measured, "c.go", 4, 10)).isEqualTo(10f + 104 + 124)
        assertThat(tab_slot_x(tabs, measured, "missing", 4, 10)).isEqualTo(10f + 104 + 124 + 94 + 84)
    }

    @Test
    fun `the open tabs are re-ordered to match the dropped order`() {
        assertThat(order_tabs_like(tabs, listOf("c.go", "a.go", "d.go", "b.go")) { it })
            .containsExactly("c.go", "a.go", "d.go", "b.go").inOrder()
        assertThat(order_tabs_like(tabs, tabs) { it }).isNull()
        assertThat(order_tabs_like(tabs, listOf("c.go", "a.go")) { it }).isNull()
        assertThat(order_tabs_like(tabs, listOf("c.go", "x.go", "a.go", "d.go", "b.go")) { it })
            .containsExactly("c.go", "a.go", "d.go", "b.go").inOrder()
        assertThat(order_tabs_like(emptyList<String>(), emptyList()) { it }).isNull()
    }
}
