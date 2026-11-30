package com.jmwl.gostudio.ui.screens.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class editor_dropdown_mount_test {

    @Test
    fun `a menu that starts closed is not mounted until it expands`() {
        assertThat(editor_dropdown_mounted(previously_mounted = false, expanded = false)).isFalse()
        assertThat(editor_dropdown_mounted(previously_mounted = false, expanded = true)).isTrue()
    }

    @Test
    fun `an open menu stays mounted while it collapses`() {
        assertThat(editor_dropdown_mounted(previously_mounted = true, expanded = false)).isTrue()
        assertThat(editor_dropdown_mounted(previously_mounted = true, expanded = true)).isTrue()
    }
}
