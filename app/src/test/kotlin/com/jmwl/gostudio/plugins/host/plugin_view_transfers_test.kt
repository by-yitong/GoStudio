package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test

class plugin_view_transfers_test {

    @Test
    fun `存取一次后清空`() {
        val token = plugin_view_transfers.put("输入")
        assertThat(plugin_view_transfers.take(token)).isEqualTo("输入")
        assertThat(plugin_view_transfers.take(token)).isNull()
    }

    @Test
    fun `未知 token 取不到值`() {
        assertThat(plugin_view_transfers.take("不存在的 token")).isNull()
    }

    @Test
    fun `每次存放得到不同 token`() {
        val first = plugin_view_transfers.put(1)
        val second = plugin_view_transfers.put(2)
        assertThat(first).isNotEqualTo(second)
        assertThat(plugin_view_transfers.take(first)).isEqualTo(1)
        assertThat(plugin_view_transfers.take(second)).isEqualTo(2)
    }

    @Test
    fun `结果等待能被完成`() = runBlocking<Unit> {
        val token = plugin_view_transfers.put(null)
        val deferred = plugin_view_transfers.await_result(token)
        plugin_view_transfers.complete_result(token, "关闭结果")
        assertThat(deferred.await()).isEqualTo("关闭结果")
    }

    @Test
    fun `先等待后完成也能拿到结果`() = runBlocking<Unit> {
        val token = plugin_view_transfers.put(null)
        val deferred = plugin_view_transfers.await_result(token)
        launch {
            plugin_view_transfers.complete_result(token, 42)
        }
        assertThat(deferred.await()).isEqualTo(42)
    }

    @Test
    fun `重复完成结果只有第一次生效`() = runBlocking<Unit> {
        val token = plugin_view_transfers.put(null)
        val deferred = plugin_view_transfers.await_result(token)
        plugin_view_transfers.complete_result(token, "第一次")
        plugin_view_transfers.complete_result(token, "第二次")
        assertThat(deferred.await()).isEqualTo("第一次")
    }

    @Test
    fun `对未知 token 完成结果不报错`() {
        plugin_view_transfers.complete_result("不存在的 token", 1)
    }

    @Test
    fun `peek 只读不清空`() {
        val token = plugin_view_transfers.put("请求")
        assertThat(plugin_view_transfers.peek(token)).isEqualTo("请求")
        assertThat(plugin_view_transfers.peek(token)).isEqualTo("请求")
        assertThat(plugin_view_transfers.take(token)).isEqualTo("请求")
        assertThat(plugin_view_transfers.peek(token)).isNull()
    }

    @Test
    fun `clear 后取不到值且等待结果是新的`() = runBlocking<Unit> {
        val token = plugin_view_transfers.put("请求")
        val first = plugin_view_transfers.await_result(token)
        plugin_view_transfers.complete_result(token, 1)
        plugin_view_transfers.clear(token)
        assertThat(plugin_view_transfers.peek(token)).isNull()
        assertThat(plugin_view_transfers.take(token)).isNull()
        val second = plugin_view_transfers.await_result(token)
        assertThat(second).isNotSameInstanceAs(first)
        assertThat(first.isCompleted).isTrue()
        assertThat(second.isCompleted).isFalse()
    }
}
