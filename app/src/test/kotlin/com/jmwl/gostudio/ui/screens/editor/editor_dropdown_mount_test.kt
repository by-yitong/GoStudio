package com.jmwl.gostudio.ui.screens.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 下拉菜单（顶栏「更多」、长按文件标签）的挂载规则：收起状态下不挂在组合树里，
 * 一展开就要挂上，否则永远走不到画浮层的代码——真机上表现为菜单点不开。
 */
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
