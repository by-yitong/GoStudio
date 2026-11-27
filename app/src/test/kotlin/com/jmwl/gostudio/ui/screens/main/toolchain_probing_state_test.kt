package com.jmwl.gostudio.ui.screens.main

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class toolchain_probing_state_test {

    @Test
    fun `尚未刷新时卡片显示检测中而不是未安装`() {
        assertThat(toolchain_cards_probing(has_toolchains = true, probed = false)).isTrue()
    }

    @Test
    fun `已刷新且一个都没有时不再显示检测中`() {
        assertThat(toolchain_cards_probing(has_toolchains = true, probed = true)).isFalse()
    }

    @Test
    fun `没有工具链时不显示检测中`() {
        assertThat(toolchain_cards_probing(has_toolchains = false, probed = false)).isFalse()
        assertThat(toolchain_cards_probing(has_toolchains = false, probed = true)).isFalse()
    }
}
