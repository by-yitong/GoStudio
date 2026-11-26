package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.TaskSpec
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class editor_task_store_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Before
    fun setUp() {
        editor_task_store.scope.cancel()
        editor_task_store.scope = kotlinx.coroutines.CoroutineScope(SupervisorJob() + Dispatchers.Default)
        editor_task_store.stop_timeout_millis = 500
        editor_task_store.clear()
    }

    private fun spec(stop: suspend () -> Unit = {}, project_root: File? = null): TaskSpec = TaskSpec(
        title = "构建",
        project = project_root?.let { ProjectHandle(it, it.name, null) },
        stop = stop
    )

    private suspend fun await_active_count(count: Int) {
        withTimeout(5000) {
            while (editor_task_store.active.value.size != count) delay(10)
        }
    }

    @Test
    fun `register 后任务进入列表并带全部信息`() = runBlocking {
        val root = tmp.newFolder("demo")
        val handle = editor_task_store.register(spec(project_root = root), "pid", "演示插件")
        await_active_count(1)
        val task = editor_task_store.active.value.single()
        assertThat(task.id).isEqualTo(handle.internal_id)
        assertThat(task.plugin_id).isEqualTo("pid")
        assertThat(task.plugin_name).isEqualTo("演示插件")
        assertThat(task.title).isEqualTo("构建")
        assertThat(task.project_root).isEqualTo(root.absolutePath)
        assertThat(task.running).isTrue()
    }

    @Test
    fun `finish 让任务离开列表`() = runBlocking {
        val handle = editor_task_store.register(spec(), "pid", "演示插件")
        await_active_count(1)
        handle.finish(true)
        await_active_count(0)
    }

    @Test
    fun `启动任务的协程被取消时任务离开列表`() = runBlocking {
        val job = launch(Dispatchers.Default) {
            editor_task_store.register(spec(), "pid", "演示插件")
            awaitCancellation()
        }
        await_active_count(1)
        job.cancel()
        await_active_count(0)
    }

    @Test
    fun `stop_all_of 先调用插件的 stop 再等待 finish`() = runBlocking {
        var stop_called = false
        lateinit var handle: plugin_task_handle
        handle = editor_task_store.register(
            spec(stop = {
                stop_called = true
                delay(100)
                handle.finish(true)
            }),
            "pid",
            "演示插件"
        )
        await_active_count(1)
        val start = System.nanoTime()
        editor_task_store.stop_all_of("pid")
        val elapsed = (System.nanoTime() - start) / 1_000_000
        assertThat(stop_called).isTrue()
        assertThat(elapsed).isAtLeast(100)
        assertThat(elapsed).isLessThan(500)
        await_active_count(0)
        assertThat(handle.completion.isCompleted).isTrue()
    }

    @Test
    fun `stop 超时后强制移除任务`() = runBlocking {
        var stop_called = false
        val handle = editor_task_store.register(
            spec(stop = {
                stop_called = true
                awaitCancellation()
            }),
            "pid",
            "演示插件"
        )
        await_active_count(1)
        val start = System.nanoTime()
        editor_task_store.stop_all_of("pid")
        val elapsed = (System.nanoTime() - start) / 1_000_000
        assertThat(stop_called).isTrue()
        assertThat(elapsed).isAtLeast(500)
        await_active_count(0)
        assertThat(handle.completion.isCompleted).isTrue()
    }

    @Test
    fun `stop_all_of 只影响指定插件`() = runBlocking {
        lateinit var handle_a: plugin_task_handle
        handle_a = editor_task_store.register(spec(stop = { handle_a.finish(false) }), "pid-a", "A")
        val handle_b = editor_task_store.register(spec(), "pid-b", "B")
        await_active_count(2)
        editor_task_store.stop_all_of("pid-a")
        await_active_count(1)
        assertThat(editor_task_store.active.value.single().plugin_id).isEqualTo("pid-b")
        handle_b.finish(false)
        await_active_count(0)
    }

    @Test
    fun `stop_all_of_project 只影响指定项目`() = runBlocking {
        val root_a = tmp.newFolder("a")
        val root_b = tmp.newFolder("b")
        lateinit var handle_a: plugin_task_handle
        handle_a = editor_task_store.register(
            spec(stop = { handle_a.finish(true) }, project_root = root_a),
            "pid",
            "P"
        )
        editor_task_store.register(spec(project_root = root_b), "pid", "P")
        await_active_count(2)
        editor_task_store.stop_all_of_project(root_a.absolutePath)
        await_active_count(1)
        assertThat(editor_task_store.active.value.single().project_root).isEqualTo(root_b.absolutePath)
        editor_task_store.stop_all()
        await_active_count(0)
    }

    @Test
    fun `stop_all 停掉全部任务`() = runBlocking {
        lateinit var handle_a: plugin_task_handle
        lateinit var handle_b: plugin_task_handle
        handle_a = editor_task_store.register(spec(stop = { handle_a.finish(false) }), "pid-a", "A")
        handle_b = editor_task_store.register(spec(stop = { handle_b.finish(true) }), "pid-b", "B")
        await_active_count(2)
        editor_task_store.stop_all()
        await_active_count(0)
    }

    @Test
    fun `任务句柄 log 经任务通道带插件名前缀`() = runBlocking {
        val handle = editor_task_store.register(spec(), "pid-log", "日志插件")
        handle.log("行一")
        handle.error("行二")
        handle.finish(true)
        handle.log("结束后的行不写入")
        val channels = plugin_output_channels.channels.value
        val tasks_channel = channels.first { it.key == "pid-log/tasks" }
        assertThat(tasks_channel.lines).containsExactly("[日志插件] 行一", "[日志插件] 行二").inOrder()
    }
}
