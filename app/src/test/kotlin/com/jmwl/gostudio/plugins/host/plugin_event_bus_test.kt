package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.PluginEvent
import kotlinx.coroutines.runBlocking
import org.junit.Test

class plugin_event_bus_test {

    @Test
    fun `默认分发器为空时 publish 直接返回`() = runBlocking {
        plugin_event_bus.dispatcher = {}
        plugin_event_bus.publish(PluginEvent("app.started", null, emptyMap()))
    }

    @Test
    fun `publish 转给设置的分发器`() = runBlocking {
        val received = mutableListOf<PluginEvent>()
        plugin_event_bus.dispatcher = { event -> received.add(event) }
        val event = PluginEvent("project.opened", null, mapOf("file" to "/home/a"))
        plugin_event_bus.publish(event)
        assertThat(received).containsExactly(event)
        plugin_event_bus.dispatcher = {}
    }
}

class plugin_ui_navigator_holder_test {

    private class fake_navigator : plugin_ui_navigator {
        override suspend fun open_sheet(owner: String, view_id: String, title: String?, input: Any?): Any? = "sheet"
        override suspend fun open_page(owner: String, view_id: String, input: Any?): Any? = "page"
        override suspend fun open_screen(owner: String, view_id: String, input: Any?): Any? = "screen"
        override suspend fun open_side(owner: String, view_id: String, input: Any?): Any? = "side"
        override suspend fun open_web(url: String, title: String?) {}
        override fun open_file(file: String, symbol: String?) {}
        override suspend fun import_project(path: String): Boolean = true
        override fun show_floating(owner: String, view_id: String, input: Any?): com.jmwl.gostudio.pluginapi.FloatingHandle =
            closed_floating_handle
    }

    @Test
    fun `navigator 未接线时为 null 接线后可取回`() {
        val previous = plugin_ui_navigator_holder.navigator
        try {
            assertThat(plugin_ui_navigator_holder.navigator).isNull()
            val navigator = fake_navigator()
            plugin_ui_navigator_holder.navigator = navigator
            assertThat(plugin_ui_navigator_holder.navigator).isSameInstanceAs(navigator)
        } finally {
            plugin_ui_navigator_holder.navigator = previous
        }
    }
}
