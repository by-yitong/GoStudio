package io.github.rosemoe.sora.lsp.client

import com.google.common.truth.Truth.assertThat
import io.github.rosemoe.sora.lsp.editor.LspProject
import io.github.rosemoe.sora.lsp.events.getByClass
import org.eclipse.lsp4j.ApplyWorkspaceEditParams
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.WorkspaceEdit
import org.junit.After
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class ApplyEditContextTest {

    @After
    fun restore_thread_hooks() {
        main_thread_wait_seconds = 5L
        on_main_thread = { android.os.Looper.myLooper() == android.os.Looper.getMainLooper() }
        post_to_main_thread = { block -> android.os.Handler(android.os.Looper.getMainLooper()).post(block) }
    }

    @Test
    fun `the listener finds the params of an edit sent by the server`() {
        val params = ApplyWorkspaceEditParams().apply {
            edit = WorkspaceEdit(mapOf("file:///a.go" to listOf(TextEdit())))
        }

        val context = apply_edit_context(params, LspProject("/probe"))

        assertThat(context.getByClass<ApplyWorkspaceEditParams>()).isSameInstanceAs(params)
        assertThat(context.get<WorkspaceEdit>("arg-0")).isSameInstanceAs(params.edit)
        assertThat(context.get<LspProject>("lsp-project")).isNotNull()
    }

    @Test
    fun `a block already on the main thread runs in place`() {
        on_main_thread = { true }
        var posted = false
        post_to_main_thread = { posted = true; true }
        val thread = AtomicReference<String>()

        run_on_main_thread { thread.set(Thread.currentThread().name) }

        assertThat(thread.get()).isEqualTo(Thread.currentThread().name)
        assertThat(posted).isFalse()
    }

    @Test
    fun `a block on another thread runs on the main thread and its failure is passed back`() {
        on_main_thread = { false }
        val ran_on = AtomicReference<String>()
        post_to_main_thread = { block ->
            Thread {
                ran_on.set(Thread.currentThread().name)
                block()
            }.start()
            true
        }

        run_on_main_thread { check(ran_on.get() != null) }

        assertThat(ran_on.get()).isNotEqualTo(Thread.currentThread().name)
        on_main_thread = { false }
        post_to_main_thread = { block ->
            Thread { block() }.start()
            true
        }
        val failure = runCatching { run_on_main_thread { error("edit refused") } }.exceptionOrNull()

        assertThat(failure).isInstanceOf(IllegalStateException::class.java)
        assertThat(failure?.message).isEqualTo("edit refused")
    }

    @Test
    fun `a block that never reaches the main thread is reported`() {
        on_main_thread = { false }
        post_to_main_thread = { false }

        assertThat(runCatching { run_on_main_thread { error("must not run") } }.exceptionOrNull())
            .isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `a slow main thread does not hang the caller forever`() {
        main_thread_wait_seconds = 1L
        on_main_thread = { false }
        val release = CountDownLatch(1)
        post_to_main_thread = { block ->
            Thread {
                release.await(30, TimeUnit.SECONDS)
                block()
            }.start()
            true
        }

        val failure = runCatching { run_on_main_thread { error("must not run yet") } }.exceptionOrNull()

        assertThat(failure?.message).contains("timed out")
        release.countDown()
    }
}
