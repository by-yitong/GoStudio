package com.jmwl.gostudio.ui.dialogs.editor

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.form_field_def
import com.jmwl.gostudio.pluginruntime.form_field_option
import com.jmwl.gostudio.ui.components.select_uses_sheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private fun tool_field(
    id: String,
    type: String = "text",
    required: Boolean = false,
    pattern: String? = null,
    options: List<form_field_option> = emptyList()
) = form_field_def(
    id = id,
    title = "字段-$id",
    type = type,
    default = null,
    placeholder = null,
    required = required,
    pattern = pattern,
    options = options
)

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
    fun `required 为空与 pattern 不匹配时报错且合法输入不报`() {
        val fields = listOf(
            tool_field("name", required = true, pattern = "^[a-z]+$"),
            tool_field("ratio", required = false)
        )
        assertThat(tool_field_errors(fields, mapOf("name" to "", "ratio" to "x")))
            .containsKey("name")
        assertThat(tool_field_errors(fields, mapOf("name" to "Name", "ratio" to "x")))
            .containsKey("name")
        assertThat(tool_field_errors(fields, mapOf("name" to "good", "ratio" to "x"))).isEmpty()
    }

    @Test
    fun `select 选项外的值报错且 boolean 非法值报错`() {
        val fields = listOf(
            tool_field(
                "mode",
                type = "select",
                options = listOf(form_field_option("a", "甲"), form_field_option("b", "乙"))
            ),
            tool_field("flag", type = "boolean")
        )
        assertThat(tool_field_errors(fields, mapOf("mode" to "c", "flag" to "true"))).containsKey("mode")
        assertThat(tool_field_errors(fields, mapOf("mode" to "a", "flag" to "yes"))).containsKey("flag")
        assertThat(tool_field_errors(fields, mapOf("mode" to "a", "flag" to "false"))).isEmpty()
    }

    @Test
    fun `合并选项时声明字段补默认且已存值优先`() {
        val fields = listOf(
            tool_field("name"),
            tool_field("mode", type = "select", options = listOf(form_field_option("a", "甲"))),
            tool_field("flag", type = "boolean")
        )
        val defaults = merged_tool_options(fields, null)
        assertThat(defaults).containsExactly("name", "", "mode", "a", "flag", "").inOrder()
        val restored = merged_tool_options(fields, mapOf("name" to "填过的"))
        assertThat(restored["name"]).isEqualTo("填过的")
        assertThat(restored["mode"]).isEqualTo("a")
    }

    @Test
    fun `select 超过六个选项走底部弹层`() {
        assertThat(select_uses_sheet(6)).isFalse()
        assertThat(select_uses_sheet(7)).isTrue()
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
