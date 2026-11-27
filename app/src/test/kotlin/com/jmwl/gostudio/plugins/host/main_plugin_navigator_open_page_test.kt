package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.PluginSelf
import com.jmwl.gostudio.plugins.await_until
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class main_plugin_navigator_open_page_test {

    private val executor = Executors.newSingleThreadExecutor()
    private val default_dispatcher = main_plugin_navigator.page_dispatcher
    private val default_bind_timeout = main_plugin_navigator.page_bind_timeout_millis

    private fun fake_self(): PluginSelf = PluginSelf(
        id = "com.test.page",
        version = "1.0.0",
        dir = java.io.File("/tmp"),
        assetsDir = java.io.File("/tmp"),
        dataDir = java.io.File("/tmp")
    )

    @Test
    fun `调用方被取消后整页请求保留,等绑定超时才清理`() = runBlocking {
        main_plugin_navigator.page_dispatcher = executor.asCoroutineDispatcher()
        main_plugin_navigator.page_bind_timeout_millis = 300
        val default_poster = plugin_dialog_overlay.main_poster
        val pending_posts = mutableListOf<Runnable>()
        plugin_dialog_overlay.main_poster = { runnable -> pending_posts.add(runnable) }
        val token = plugin_view_transfers.put(
            plugin_view_request("com.test.page", "settings", null, null, fake_self())
        )
        try {
            val caller = launch(Dispatchers.Default) {
                main_plugin_navigator.open_page_in_navigator_scope(token)
            }
            withTimeout(2000) {
                while (pending_posts.isEmpty()) delay(10)
            }
            caller.cancel()
            caller.join()

            assertThat(plugin_view_transfers.peek(token)).isNotNull()

            pending_posts.forEach { it.run() }
            await_until { plugin_view_transfers.peek(token) == null }
        } finally {
            plugin_view_transfers.clear(token)
            plugin_dialog_overlay.main_poster = default_poster
            main_plugin_navigator.page_dispatcher = default_dispatcher
            main_plugin_navigator.page_bind_timeout_millis = default_bind_timeout
        }
    }

    @Test
    fun `页面完成结果后导航协程清理请求`() = runBlocking {
        main_plugin_navigator.page_dispatcher = executor.asCoroutineDispatcher()
        main_plugin_navigator.page_bind_timeout_millis = 400
        val default_poster = plugin_dialog_overlay.main_poster
        val pending_posts = mutableListOf<Runnable>()
        plugin_dialog_overlay.main_poster = { runnable -> pending_posts.add(runnable) }
        val token = plugin_view_transfers.put(
            plugin_view_request("com.test.page", "settings", null, null, fake_self())
        )
        try {
            val caller = launch(Dispatchers.Default) {
                main_plugin_navigator.open_page_in_navigator_scope(token)
            }
            withTimeout(2000) {
                while (pending_posts.isEmpty()) delay(10)
            }
            assertThat(plugin_view_transfers.peek(token)).isNotNull()
            pending_posts.forEach { it.run() }
            delay(50)
            assertThat(plugin_view_transfers.peek(token)).isNotNull()
            plugin_view_transfers.complete_result(token, "页面结果")
            await_until { plugin_view_transfers.peek(token) == null }
            caller.cancel()
        } finally {
            plugin_view_transfers.clear(token)
            plugin_dialog_overlay.main_poster = default_poster
            main_plugin_navigator.page_dispatcher = default_dispatcher
            main_plugin_navigator.page_bind_timeout_millis = default_bind_timeout
        }
    }

    @org.junit.After
    fun tearDown() {
        executor.shutdownNow()
    }
}
