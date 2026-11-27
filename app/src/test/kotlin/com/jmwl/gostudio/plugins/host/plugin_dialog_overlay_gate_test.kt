package com.jmwl.gostudio.plugins.host

import android.app.Activity
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test

class plugin_dialog_overlay_gate_test {

    private val pending_posts = mutableListOf<Runnable>()
    private val default_poster = plugin_dialog_overlay.main_poster

    private fun bare_activity(): Activity {
        val unsafe_class = Class.forName("sun.misc.Unsafe")
        val the_unsafe = unsafe_class.getDeclaredField("theUnsafe")
        the_unsafe.isAccessible = true
        val allocate = unsafe_class.getMethod("allocateInstance", Class::class.java)
        return allocate.invoke(the_unsafe.get(null), Activity::class.java) as Activity
    }

    @After
    fun restore() {
        plugin_dialog_overlay.main_poster = default_poster
    }

    private fun install_test_poster() {
        plugin_dialog_overlay.main_poster = { runnable -> pending_posts.add(runnable) }
    }

    private suspend fun run_all_posts() {
        while (pending_posts.isNotEmpty()) {
            pending_posts.removeAt(0).run()
        }
    }

    @Test
    fun `互斥闸被占住时 stacked 弹层不被阻塞仍能返回`() = runBlocking {
        install_test_poster()
        val activity = bare_activity()
        val gate_locker = launch(Dispatchers.Default) { plugin_dialog_overlay.gate_for_test.lock() }
        withTimeout(5000) { gate_locker.join() }
        try {
            val stacked_result = CompletableDeferred<String>()
            val stacked_call = launch(Dispatchers.Default) {
                stacked_result.complete(
                    plugin_dialog_overlay.show_stacked_overlay(activity, "stacked默认") { }
                )
            }
            withTimeout(5000) {
                while (pending_posts.isEmpty()) delay(10)
            }
            run_all_posts()
            val result = withTimeout(5000) { stacked_result.await() }
            assertThat(result).isEqualTo("stacked默认")
            stacked_call.cancel()
        } finally {
            plugin_dialog_overlay.gate_for_test.unlock()
        }
    }

    @Test
    fun `互斥闸被占住时 exclusive 弹层被阻塞(对照用例)`() = runBlocking {
        install_test_poster()
        val activity = bare_activity()
        val gate_locker = launch(Dispatchers.Default) { plugin_dialog_overlay.gate_for_test.lock() }
        withTimeout(5000) { gate_locker.join() }
        try {
            val exclusive_result = CompletableDeferred<String>()
            val exclusive_call = launch(Dispatchers.Default) {
                exclusive_result.complete(
                    plugin_dialog_overlay.show_exclusive_overlay(activity, "exclusive默认") { }
                )
            }
            try {
                withTimeout(300) { exclusive_result.await() }
                throw AssertionError("exclusive 不应在闸释放前返回")
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                assertThat(pending_posts).isEmpty()
            } finally {
                exclusive_call.cancel()
            }
        } finally {
            plugin_dialog_overlay.gate_for_test.unlock()
        }
    }
}
