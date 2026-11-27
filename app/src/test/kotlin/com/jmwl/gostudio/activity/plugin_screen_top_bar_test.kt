package com.jmwl.gostudio.activity

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class plugin_screen_top_bar_test {

    @Test
    fun `清单标题为空串的全屏视图不显示顶栏`() {
        assertThat(plugin_screen_show_top_bar("")).isFalse()
    }

    @Test
    fun `清单标题非空或缺省时显示顶栏`() {
        assertThat(plugin_screen_show_top_bar("运行界面")).isTrue()
        assertThat(plugin_screen_show_top_bar(" ")).isTrue()
        assertThat(plugin_screen_show_top_bar(null)).isTrue()
    }
}
