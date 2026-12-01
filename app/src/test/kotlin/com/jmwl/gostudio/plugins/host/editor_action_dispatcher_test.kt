package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.CommandArgs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class editor_action_dispatcher_test {

    @Test
    fun `attach 后 run 到达宿主`() = runBlocking {
        val received = mutableListOf<String>()
        editor_action_dispatcher.attach { key, _ -> received.add(key) }
        try {
            editor_action_dispatcher.run("builtin/build", CommandArgs(null, null, emptyMap()))
            assertEquals(listOf("builtin/build"), received)
        } finally {
            editor_action_dispatcher.detach()
        }
    }

    @Test
    fun `detach 后 run 不抛异常也不调用宿主`() = runBlocking {
        var called = false
        editor_action_dispatcher.attach { _, _ -> called = true }
        editor_action_dispatcher.detach()
        editor_action_dispatcher.run("builtin/build", CommandArgs(null, null, emptyMap()))
        assertTrue(!called)
    }

    @Test
    fun `未 attach 时 run 不抛异常且保存钩子放行`() = runBlocking {
        var called = false
        editor_action_dispatcher.attach { _, _ -> called = true }
        editor_action_dispatcher.detach()
        editor_action_dispatcher.run("builtin/build", CommandArgs(null, null, emptyMap()))
        assertTrue(!called)
        assertTrue(editor_action_dispatcher.save_open_files_before_plugin_command())
    }

    @Test
    fun `run_menu_command 内置命令转发到派发器`() = runBlocking {
        val received = mutableListOf<Pair<String, String?>>()
        editor_action_dispatcher.attach { key, args -> received.add(key to args.file) }
        try {
            run_menu_command(
                com.jmwl.gostudio.pluginruntime.command_def("builtin", "build", "构建 (go build)", "Build"),
                CommandArgs(null, "main.go", emptyMap())
            )
            assertEquals(listOf("builtin/build" to "main.go"), received)
        } finally {
            editor_action_dispatcher.detach()
        }
    }

    @Test
    fun `只有项目类型声明为打包动作的那个命令算打包命令`() {
        val kind = com.jmwl.gostudio.pluginruntime.project_kind_def(
            owner = "com.gostudio.appui",
            id = "app-ui-project",
            title = "App 界面",
            template = null,
            icon = null,
            markers = emptyList(),
            actions = mapOf("run" to "run", "pack" to "pack")
        )
        fun command(owner: String, id: String) =
            com.jmwl.gostudio.pluginruntime.command_def(owner, id, id, "")

        assertThat(is_project_pack_command(command("com.gostudio.appui", "pack"), listOf(kind))).isTrue()
        assertThat(is_project_pack_command(command("com.gostudio.appui", "run"), listOf(kind))).isFalse()
        assertThat(is_project_pack_command(command("com.gostudio.appui", "share"), listOf(kind))).isFalse()
        assertThat(is_project_pack_command(command("com.example.other", "pack"), listOf(kind))).isFalse()
        assertThat(is_project_pack_command(command("com.gostudio.appui", "pack"), emptyList())).isFalse()
    }

    @Test
    fun `插件命令保存失败时中止且不执行命令`() = runBlocking {
        var executed = false
        editor_action_dispatcher.attach { _, _ -> executed = true }
        editor_action_dispatcher.attach_save_open_files { false }
        try {
            run_menu_command(
                com.jmwl.gostudio.pluginruntime.command_def("com.example.p", "cmd", "插件命令", "Notes"),
                CommandArgs(null, null, emptyMap())
            )
            assertTrue(!executed)
        } finally {
            editor_action_dispatcher.detach()
            editor_action_dispatcher.attach_save_open_files { true }
        }
    }

    @Test
    fun `内置命令不触发统一保存`() = runBlocking {
        var saved = false
        editor_action_dispatcher.attach { _, _ -> }
        editor_action_dispatcher.attach_save_open_files { saved = true; true }
        try {
            run_menu_command(
                com.jmwl.gostudio.pluginruntime.command_def("builtin", "build", "构建 (go build)", "Build"),
                CommandArgs(null, null, emptyMap())
            )
            assertTrue(!saved)
        } finally {
            editor_action_dispatcher.detach()
            editor_action_dispatcher.attach_save_open_files { true }
        }
    }
}
