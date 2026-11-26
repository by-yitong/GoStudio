package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import org.junit.Test
import kotlin.coroutines.resume

class plugin_dialog_overlay_test {

    private fun install_test_poster(pending_posts: MutableList<Runnable>) {
        plugin_dialog_overlay.main_poster = { runnable -> pending_posts.add(runnable) }
    }

    private suspend fun claim_via_post(continuation_got: CompletableDeferred<Unit>? = null): progress_dialog_handle? =
        suspendCancellableCoroutine { continuation ->
            plugin_dialog_overlay.post {
                if (continuation.isActive) {
                    continuation.resume(null)
                    continuation_got?.complete(Unit)
                }
            }
        }

    @Test
    fun `调用方在进度弹窗落地前被取消时释放进度槽`() = runBlocking<Unit> {
        val pending_posts = mutableListOf<Runnable>()
        val default_poster = plugin_dialog_overlay.main_poster
        install_test_poster(pending_posts)
        try {
            val job = launch(Dispatchers.Default) {
                plugin_dialog_overlay.run_with_progress_dialog(
                    claim = { claim_via_post() },
                    block = { awaitCancellation() }
                )
            }
            withTimeout(5000) {
                while (pending_posts.isEmpty()) delay(10)
            }
            assertThat(plugin_dialog_overlay.is_progress_slot_busy()).isTrue()
            job.cancel()
            job.join()
            assertThat(plugin_dialog_overlay.is_progress_slot_busy()).isFalse()
        } finally {
            plugin_dialog_overlay.main_poster = default_poster
        }
    }

    @Test
    fun `落地前已取消的投递执行时不建视图且槽保持空闲`() = runBlocking<Unit> {
        val pending_posts = mutableListOf<Runnable>()
        val default_poster = plugin_dialog_overlay.main_poster
        install_test_poster(pending_posts)
        try {
            val job = launch(Dispatchers.Default) {
                plugin_dialog_overlay.run_with_progress_dialog(
                    claim = { claim_via_post() },
                    block = { awaitCancellation() }
                )
            }
            withTimeout(5000) {
                while (pending_posts.isEmpty()) delay(10)
            }
            job.cancel()
            job.join()
            pending_posts.forEach { it.run() }
            assertThat(plugin_dialog_overlay.is_progress_slot_busy()).isFalse()
        } finally {
            plugin_dialog_overlay.main_poster = default_poster
        }
    }

    @Test
    fun `进度槽释放后可以再次占位`() = runBlocking<Unit> {
        val pending_posts = mutableListOf<Runnable>()
        val default_poster = plugin_dialog_overlay.main_poster
        install_test_poster(pending_posts)
        try {
            val first_done = CompletableDeferred<Unit>()
            val first = launch(Dispatchers.Default) {
                plugin_dialog_overlay.run_with_progress_dialog<Unit>(
                    claim = { claim_via_post() },
                    block = { first_done.complete(Unit) }
                )
            }
            withTimeout(5000) {
                while (pending_posts.isEmpty()) delay(10)
            }
            assertThat(plugin_dialog_overlay.is_progress_slot_busy()).isTrue()
            pending_posts.removeAt(0).run()
            first.join()
            assertThat(plugin_dialog_overlay.is_progress_slot_busy()).isFalse()

            val second = launch(Dispatchers.Default) {
                plugin_dialog_overlay.run_with_progress_dialog<Unit>(
                    claim = { claim_via_post() },
                    block = { }
                )
            }
            withTimeout(5000) {
                while (pending_posts.isEmpty()) delay(10)
            }
            pending_posts.removeAt(0).run()
            second.join()
            assertThat(plugin_dialog_overlay.is_progress_slot_busy()).isFalse()
        } finally {
            plugin_dialog_overlay.main_poster = default_poster
        }
    }
}
