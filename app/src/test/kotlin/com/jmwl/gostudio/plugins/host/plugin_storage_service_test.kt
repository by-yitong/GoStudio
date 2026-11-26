package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_storage_service_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun storage_file(): File = File(tmp.root, "storage.json")

    @Test
    fun `新服务从空存储开始`() {
        val service = plugin_storage_service(tmp.root)
        assertThat(service.get("a")).isNull()
        assertThat(service.keys()).isEmpty()
    }

    @Test
    fun `设值后可读取并持久化到 storage json`() {
        val service = plugin_storage_service(tmp.root)
        service.set("name", "gostudio")
        assertThat(service.get("name")).isEqualTo("gostudio")
        assertThat(storage_file().readText()).contains("gostudio")
        val reloaded = plugin_storage_service(tmp.root)
        assertThat(reloaded.get("name")).isEqualTo("gostudio")
    }

    @Test
    fun `remove 与 keys 正确维护键集合`() {
        val service = plugin_storage_service(tmp.root)
        service.set("a", "1")
        service.set("b", "2")
        service.remove("a")
        assertThat(service.keys()).containsExactly("b")
        assertThat(service.get("a")).isNull()
        val reloaded = plugin_storage_service(tmp.root)
        assertThat(reloaded.keys()).containsExactly("b")
    }

    @Test
    fun `并发 8 线程各写 25 个键全部落盘`() {
        val service = plugin_storage_service(tmp.root)
        val threads = 8
        val keys_per_thread = 25
        val pool = Executors.newFixedThreadPool(threads)
        val done = CountDownLatch(threads)
        repeat(threads) { thread_index ->
            pool.execute {
                try {
                    repeat(keys_per_thread) { key_index ->
                        service.set("t$thread_index-k$key_index", "v$thread_index-$key_index")
                    }
                } finally {
                    done.countDown()
                }
            }
        }
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue()
        pool.shutdown()
        val reloaded = plugin_storage_service(tmp.root)
        assertThat(reloaded.keys()).hasSize(threads * keys_per_thread)
        repeat(threads) { thread_index ->
            repeat(keys_per_thread) { key_index ->
                assertThat(reloaded.get("t$thread_index-k$key_index")).isEqualTo("v$thread_index-$key_index")
            }
        }
    }

    @Test
    fun `文件损坏时写入被放弃且文件保持原样`() {
        val broken_content = "{ 这不是合法的 JSON"
        storage_file().writeText(broken_content)
        val service = plugin_storage_service(tmp.root)
        assertThat(service.keys()).isEmpty()
        service.set("a", "1")
        service.remove("a")
        assertThat(storage_file().readText()).isEqualTo(broken_content)
        assertThat(service.get("a")).isNull()
    }

    @Test
    fun `同一实例内并发读写互不干扰`() {
        val service = plugin_storage_service(tmp.root)
        service.set("stable", "yes")
        val pool = Executors.newFixedThreadPool(4)
        val done = CountDownLatch(4)
        var reader_error: Throwable? = null
        repeat(4) { index ->
            pool.execute {
                try {
                    repeat(50) { key_index ->
                        service.set("k$index-$key_index", "v")
                        service.get("stable")
                        service.keys()
                    }
                } catch (error: Throwable) {
                    reader_error = error
                } finally {
                    done.countDown()
                }
            }
        }
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue()
        pool.shutdown()
        assertThat(reader_error).isNull()
        val reloaded = plugin_storage_service(tmp.root)
        assertThat(reloaded.get("stable")).isEqualTo("yes")
        assertThat(reloaded.keys()).hasSize(1 + 4 * 50)
    }
}
