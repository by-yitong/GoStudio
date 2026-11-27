package com.jmwl.gostudio.plugins.host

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
    fun `未 attach 时 run 不抛异常`() = runBlocking {
        editor_action_dispatcher.run("builtin/build", CommandArgs(null, null, emptyMap()))
        assertNull(null)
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
}
