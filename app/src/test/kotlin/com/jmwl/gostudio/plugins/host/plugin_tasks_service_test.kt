package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.TaskSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test

class plugin_tasks_service_test {

    @Before
    fun setUp() {
        editor_task_store.scope.cancel()
        editor_task_store.scope = kotlinx.coroutines.CoroutineScope(SupervisorJob() + Dispatchers.Default)
        editor_task_store.stop_launcher = editor_task_store.default_stop_launcher
        editor_task_store.clear()
    }

    @Test
    fun `tasks start 登记到编辑器任务列表`() = runBlocking {
        val service = plugin_tasks_service("com.example.tasks", "任务插件")
        val handle = service.start(TaskSpec(title = "打包", project = null, stop = {}))
        assertThat(handle).isInstanceOf(plugin_task_handle::class.java)
        val task = editor_task_store.active.value.single()
        assertThat(task.plugin_id).isEqualTo("com.example.tasks")
        assertThat(task.plugin_name).isEqualTo("任务插件")
        assertThat(task.title).isEqualTo("打包")
        handle.finish(true)
        assertThat(editor_task_store.active.value).isEmpty()
    }

    @Test
    fun `句柄的 log error 经任务通道输出`() = runBlocking {
        val service = plugin_tasks_service("com.example.tasks", "任务插件")
        val handle = service.start(TaskSpec(title = "打包", project = null, stop = {}))
        handle.log("第 1 步")
        handle.error("第 2 步失败")
        handle.finish(false)
        val channel = plugin_output_channels.channels.value.first { it.plugin_id == "com.example.tasks" }
        assertThat(channel.lines.map { it.text })
            .containsExactly("[任务插件] 第 1 步", "[任务插件] 第 2 步失败")
            .inOrder()
    }
}
