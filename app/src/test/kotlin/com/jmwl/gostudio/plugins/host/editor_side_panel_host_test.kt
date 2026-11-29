package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.PluginSelf
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test

class editor_side_panel_host_test {

    @After
    fun restore() {
        editor_side_panel_host.reset()
    }

    @Test
    fun `打开后当前请求可见 关闭时把结果交还调用方`() = runBlocking {
        val self = fake_self("com.test.side")
        editor_side_panel_host.resolver = { self }
        editor_side_panel_host.attach()

        val opened = async(Dispatchers.Unconfined) { editor_side_panel_host.open("com.test.side", "chat", "输入") }
        withTimeout(2000) { while (editor_side_panel_host.current.value == null) kotlinx.coroutines.delay(10) }

        val request = editor_side_panel_host.current.value!!
        assertThat(request.owner).isEqualTo("com.test.side")
        assertThat(request.view_id).isEqualTo("chat")
        assertThat(request.input).isEqualTo("输入")
        assertThat(request.plugin).isEqualTo(self)
        assertThat(plugin_view_transfers.peek(request.token)).isInstanceOf(plugin_view_request::class.java)
        assertThat(opened.isCompleted).isFalse()

        editor_side_panel_host.close("结果")

        assertThat(withTimeout(2000) { opened.await() }).isEqualTo("结果")
        assertThat(editor_side_panel_host.current.value).isNull()
        assertThat(plugin_view_transfers.peek(request.token)).isNull()
    }

    @Test
    fun `插件不存在时返回空且不产生请求`() = runBlocking {
        editor_side_panel_host.resolver = { null }
        editor_side_panel_host.attach()

        assertThat(editor_side_panel_host.open("com.ghost", "chat", null)).isNull()
        assertThat(editor_side_panel_host.current.value).isNull()
    }

    @Test
    fun `面板没打开时 detach 会把挂起的打开以空结果收尾`() = runBlocking {
        editor_side_panel_host.resolver = { fake_self("com.test.side") }
        editor_side_panel_host.attach()

        val opened = async(Dispatchers.Unconfined) { editor_side_panel_host.open("com.test.side", "chat", null) }
        withTimeout(2000) { while (editor_side_panel_host.current.value == null) kotlinx.coroutines.delay(10) }
        assertThat(editor_side_panel_host.attached.value).isTrue()

        editor_side_panel_host.detach()

        assertThat(opened.await()).isNull()
        assertThat(editor_side_panel_host.attached.value).isFalse()
        assertThat(editor_side_panel_host.current.value).isNull()
    }

    @Test
    fun `请求登记之后才 detach 打开调用立即以空结果收尾且不留请求`() = runBlocking {
        editor_side_panel_host.resolver = { fake_self("com.test.side") }
        editor_side_panel_host.attach()
        editor_side_panel_host.before_attached_check_hook = { editor_side_panel_host.detach() }

        val opened = async(Dispatchers.Unconfined) { editor_side_panel_host.open("com.test.side", "chat", null) }

        assertThat(opened.await()).isNull()
        assertThat(editor_side_panel_host.attached.value).isFalse()
        assertThat(editor_side_panel_host.current.value).isNull()
    }

    @Test
    fun `面板已经打开时再次打开会替换 并把前一次调用以空结果收尾`() = runBlocking {
        editor_side_panel_host.resolver = { fake_self("com.test.side") }
        editor_side_panel_host.attach()

        val first = async(Dispatchers.Unconfined) { editor_side_panel_host.open("com.test.side", "chat", 1) }
        withTimeout(2000) { while (editor_side_panel_host.current.value == null) kotlinx.coroutines.delay(10) }
        val first_token = editor_side_panel_host.current.value!!.token

        val second = async(Dispatchers.Unconfined) { editor_side_panel_host.open("com.test.side", "chat", 2) }
        withTimeout(2000) { while (editor_side_panel_host.current.value?.input != 2) kotlinx.coroutines.delay(10) }

        assertThat(first.await()).isNull()
        assertThat(plugin_view_transfers.peek(first_token)).isNull()
        assertThat(editor_side_panel_host.current.value!!.input).isEqualTo(2)

        editor_side_panel_host.close("第二次的结果")
        assertThat(second.await()).isEqualTo("第二次的结果")
    }

    @Test
    fun `没有请求时关闭什么都不做`() {
        editor_side_panel_host.close("ignored")
        assertThat(editor_side_panel_host.current.value).isNull()
    }

    @Test
    fun `调用方被取消后不留下请求`() = runBlocking {
        editor_side_panel_host.resolver = { fake_self("com.test.side") }
        editor_side_panel_host.attach()

        val caller = launch(Dispatchers.Unconfined) { editor_side_panel_host.open("com.test.side", "chat", null) }
        withTimeout(2000) { while (editor_side_panel_host.current.value == null) kotlinx.coroutines.delay(10) }
        val token = editor_side_panel_host.current.value!!.token

        caller.cancel()
        caller.join()

        assertThat(editor_side_panel_host.current.value).isNull()
        assertThat(plugin_view_transfers.peek(token)).isNull()
    }

    private fun fake_self(id: String): PluginSelf = PluginSelf(
        id = id,
        version = "1.0.0",
        dir = File("/tmp"),
        assetsDir = File("/tmp"),
        dataDir = File("/tmp")
    )
}
