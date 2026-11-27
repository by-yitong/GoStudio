package com.jmwl.gostudio.plugins.host

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class screen_view_title_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Before
    fun setUp() {
        plugin_host.reset()
        plugin_host.install_runtime(tmp.newFolder("plugins"), tmp.newFolder("data"), tmp.newFolder("cache"), ContextWrapper(null))
    }

    @After
    fun tearDown() {
        plugin_host.reset()
    }

    @Test
    fun `打开 screen 时按 owner 与视图 id 从注册表取标题`() {
        plugin_host.runtime.registry.add_builtin("com.example.app") {
            view("runtime", "", "Play", "screen") { }
            view("settings", "设置", "Settings", "screen") { }
        }

        assertThat(screen_view_title_of("com.example.app", "runtime")).isEqualTo("")
        assertThat(screen_view_title_of("com.example.app", "settings")).isEqualTo("设置")
    }

    @Test
    fun `注册表里没有的视图返回 null 走插件名兜底`() {
        assertThat(screen_view_title_of("com.example.app", "missing")).isNull()
    }
}
