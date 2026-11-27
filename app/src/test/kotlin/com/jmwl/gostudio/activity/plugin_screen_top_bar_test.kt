package com.jmwl.gostudio.activity

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class plugin_screen_top_bar_test {

    @Test
    fun `空标题不显示顶栏`() {
        assertThat(plugin_screen_show_top_bar("")).isFalse()
    }

    @Test
    fun `非空标题显示顶栏`() {
        assertThat(plugin_screen_show_top_bar("运行界面")).isTrue()
        assertThat(plugin_screen_show_top_bar(" ")).isTrue()
    }
}
