package com.jmwl.gostudio.ui.screens.main

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class plugin_page_dispose_test {

    @Test
    fun `Activity 真正结束时以 null 收尾`() {
        assertThat(plugin_page_should_complete_on_dispose(is_finishing = true, is_changing_configurations = false)).isTrue()
        assertThat(plugin_page_should_complete_on_dispose(is_finishing = true, is_changing_configurations = true)).isTrue()
    }

    @Test
    fun `配置重建时不收尾也不清令牌`() {
        assertThat(plugin_page_should_complete_on_dispose(is_finishing = false, is_changing_configurations = true)).isFalse()
    }

    @Test
    fun `Activity 被系统销毁且不是配置重建时仍以 null 收尾`() {
        assertThat(plugin_page_should_complete_on_dispose(is_finishing = false, is_changing_configurations = false)).isTrue()
    }
}
