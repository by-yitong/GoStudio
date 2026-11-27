package com.jmwl.gostudio.ui.dialogs.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class tool_dialog_state_test {

    private fun temp_dir(): File = File(System.getProperty("java.io.tmpdir"), "tool_state_test_${System.nanoTime()}")
        .apply { mkdirs() }

    @Test
    fun `读写互不干扰`() {
        val dir = temp_dir()
        try {
            val file_a = File(dir, "com.a__tool1.json")
            val file_b = File(dir, "com.b__tool2.json")
            assertTrue(write_tool_dialog_state(file_a, "input-a", mapOf("struct_name" to "Alpha")))
            assertTrue(write_tool_dialog_state(file_b, "input-b", mapOf("struct_name" to "Beta")))

            val state_a = read_tool_dialog_state(file_a, null)!!
            val state_b = read_tool_dialog_state(file_b, null)!!
            assertEquals("input-a", state_a.last_input)
            assertEquals("Alpha", state_a.options["struct_name"])
            assertEquals("input-b", state_b.last_input)
            assertEquals("Beta", state_b.options["struct_name"])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `首次读取兼容旧 config_json 的值`() {
        val dir = temp_dir()
        try {
            val plugin_dir = File(dir, "com.example.demo")
            plugin_dir.mkdirs()
            val legacy = File(plugin_dir, "config.json")
            legacy.writeText("""{"struct_name":"AutoGen","last_input":"legacy input"}""")

            val state = read_tool_dialog_state(
                state_file = File(dir, "tool-state/com.example.demo__json-to-go.json"),
                legacy_config = legacy
            )!!
            assertEquals("legacy input", state.last_input)
            assertEquals("AutoGen", state.options["struct_name"])

            legacy.delete()
            assertNull(read_tool_dialog_state(null, legacy))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `状态文件优先于旧 config_json 且不再写回 config_json`() {
        val dir = temp_dir()
        try {
            val plugin_dir = File(dir, "com.example.demo")
            plugin_dir.mkdirs()
            val legacy = File(plugin_dir, "config.json")
            legacy.writeText("""{"struct_name":"OldFromConfig","last_input":"old"}""")
            val state_file = File(dir, "tool-state")
            val target = File(state_file, "com.example.demo__json-to-go.json")
            assertTrue(write_tool_dialog_state(target, "new input", mapOf("struct_name" to "NewStruct")))

            val state = read_tool_dialog_state(target, legacy)!!
            assertEquals("new input", state.last_input)
            assertEquals("NewStruct", state.options["struct_name"])
            assertEquals("""{"struct_name":"OldFromConfig","last_input":"old"}""", legacy.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `没有任何状态文件时返回 null`() {
        val dir = temp_dir()
        try {
            assertNull(read_tool_dialog_state(File(dir, "missing.json"), File(dir, "missing2.json")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `损坏的状态文件返回 null 不抛异常`() {
        val dir = temp_dir()
        try {
            val broken = File(dir, "broken.json")
            broken.writeText("not json {")
            assertNull(read_tool_dialog_state(broken, null))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `写入在缺失目录时自动创建`() {
        val dir = temp_dir()
        try {
            val target = File(dir, "tool-state/com.example.demo__json-to-go.json")
            assertTrue(write_tool_dialog_state(target, "input", emptyMap()))
            assertTrue(target.isFile)
            assertFalse(File(dir, "com.example.demo/config.json").exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
