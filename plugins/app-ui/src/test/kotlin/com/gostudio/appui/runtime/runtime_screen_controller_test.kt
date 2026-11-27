package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class runtime_screen_controller_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `用户取消选图也回传空路径`() {
        val reply = file_picked_reply_of(picked = false, copied_path = null)
        assertThat(reply.path).isEmpty()
        assertThat(reply.warn_copy_failed).isFalse()
    }

    @Test
    fun `选图拷贝失败回传空路径并记警告`() {
        val reply = file_picked_reply_of(picked = true, copied_path = null)
        assertThat(reply.path).isEmpty()
        assertThat(reply.warn_copy_failed).isTrue()
    }

    @Test
    fun `选图成功回传拷贝后的路径`() {
        val reply = file_picked_reply_of(picked = true, copied_path = "/data/picked/a.png")
        assertThat(reply.path).isEqualTo("/data/picked/a.png")
        assertThat(reply.warn_copy_failed).isFalse()
    }

    @Test
    fun `运行时标题只改活动标题与任务标签`() {
        val calls = mutableListOf<String>()
        apply_runtime_title(
            title = "我的应用",
            set_activity_title = { calls += "activity:$it" },
            set_task_label = { calls += "task:$it" }
        )
        assertThat(calls).containsExactly("activity:我的应用", "task:我的应用").inOrder()
    }

    @Test
    fun `空标题不改任务标签`() {
        val calls = mutableListOf<String>()
        apply_runtime_title(
            title = "",
            set_activity_title = { calls += "activity:$it" },
            set_task_label = { calls += "task:$it" }
        )
        assertThat(calls).containsExactly("activity:")
    }

    @Test
    fun `保存到相册时文件不存在同步报错`() {
        val error = runCatching { resolve_gallery_image("missing.png", tmp.root) }.exceptionOrNull()
        assertThat(error).isNotNull()
        assertThat(error?.message).contains("文件不存在")
    }

    @Test
    fun `退出时等待读协程有上限`() = runBlocking {
        val never = Job()
        val started = System.nanoTime()
        await_reader_jobs(never, Job(), timeout_millis = 50)
        val elapsed_millis = (System.nanoTime() - started) / 1_000_000
        assertThat(elapsed_millis).isLessThan(1_500)
    }

    @Test
    fun `退出时等待读协程会被调用方取消`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        var finished = false
        val job = launch {
            entered.complete(Unit)
            await_reader_jobs(Job(), Job(), timeout_millis = 60_000)
            finished = true
        }
        entered.await()
        job.cancel()
        job.join()
        assertThat(finished).isFalse()
    }
}
