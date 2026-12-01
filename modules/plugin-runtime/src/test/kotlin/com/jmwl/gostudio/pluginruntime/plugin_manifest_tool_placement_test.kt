package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Test

class plugin_manifest_tool_placement_test {

    private val plain_tools = """
        "tools": [
          { "id": "convert", "name": "转换", "description": "一句话", "timeoutMs": 30000 }
        ]"""

    private fun json(id: String = "com.example.demo", tools: String = plain_tools, api: Int = 4): String = """
        {
          "id": "$id", "name": "示例插件", "version": "1.0.0", "api": $api, "entry": "com.example.Entry"${if (tools.isBlank()) "" else ",$tools"}
        }""".trimIndent()

    private fun manifest(tools: String = plain_tools, api: Int = 4): plugin_manifest_v2 =
        plugin_manifest_parser.parse(json(tools = tools, api = api))

    private fun reasons(tools: String = plain_tools, api: Int = 4): List<String> =
        plugin_manifest_validator.validate(manifest(tools, api), emptySet())

    private fun show_in(value: String) = ", \"showIn\": $value"

    private fun one_tool(extra: String) = " \"tools\": [ { \"id\": \"convert\", \"name\": \"转换\"$extra } ]"

    private fun single_tool(extra: String, api: Int = 4): manifest_tool = manifest(one_tool(extra), api).tools.single()

    private fun single_tool_reasons(extra: String, api: Int = 4): List<String> = reasons(one_tool(extra), api)

    @Test
    fun `不写 showIn 时解析成 null`() {
        assertThat(single_tool("").show_in).isNull()
        assertThat(single_tool(", \"timeoutMs\": 20000").show_in).isNull()
    }

    @Test
    fun `showIn 按书写顺序解析`() {
        assertThat(single_tool(show_in("[\"toolbar\", \"more\"]")).show_in).containsExactly("toolbar", "more").inOrder()
        assertThat(single_tool(show_in("[]")).show_in).isEmpty()
    }

    @Test
    fun `showIn 不是字符串数组时报清单错误`() {
        val not_array = assertThrows(plugin_manifest_error::class.java) { single_tool(show_in("\"toolbar\"")) }
        assertThat(not_array.message).isEqualTo("清单的 showIn 应为字符串数组")
        val not_string = assertThrows(plugin_manifest_error::class.java) { single_tool(show_in("[1]")) }
        assertThat(not_string.message).isEqualTo("清单的 showIn[0] 应为字符串")
    }

    @Test
    fun `写了 showIn 的工具需要 api 4`() {
        assertThat(reasons(api = 1)).isEmpty()
        assertThat(single_tool_reasons(show_in("[\"toolbar\"]"), api = 4)).isEmpty()
        assertThat(single_tool_reasons(show_in("[\"toolbar\"]"), api = 3))
            .containsExactly("工具「convert」的 showIn 需要 api ≥ 4")
        assertThat(single_tool_reasons(show_in("[]"), api = 3))
            .containsExactly("工具「convert」的 showIn 需要 api ≥ 4", "工具「convert」的 showIn 不能为空")
    }

    @Test
    fun `不认识的取值和空数组返回原因`() {
        assertThat(single_tool_reasons(show_in("[\"toolbar\", \"toolbr\"]")))
            .containsExactly("工具「convert」的 showIn 取值「toolbr」无法识别")
        assertThat(single_tool_reasons(show_in("[\"more\"]"))).isEmpty()
        assertThat(single_tool_reasons(show_in("[]"))).containsExactly("工具「convert」的 showIn 不能为空")
    }

    @Test
    fun `注册表保存声明的位置 不声明时只有更多菜单`() {
        val registry = extension_registry()
        fun publish(id: String, tools: String) {
            val text = json(id = id, tools = tools)
            val source = plugin_source(id, "示例插件", "1.0.0", File("/tmp/plugins/$id"), text)
            registry.publish(registry_publication_of(source, plugin_manifest_parser.parse(text)))
        }
        publish("com.example.plain", plain_tools)
        publish(
            "com.example.picked",
            " \"tools\": [ { \"id\": \"convert\", \"name\": \"转换\", \"showIn\": [\"toolbar\"] } ]"
        )

        val by_owner = registry.tools.value.associateBy { it.owner }
        assertThat(by_owner["com.example.plain"]!!.show_in).containsExactly(tool_placements.MORE)
        assertThat(by_owner["com.example.picked"]!!.show_in).containsExactly(tool_placements.TOOLBAR)

        registry.add_builtin(builtin_owner) { tool("format", "格式化", "Format", "") { input, _ -> input } }
        assertThat(registry.tools.value.single { it.owner == builtin_owner }.show_in).containsExactly(tool_placements.MORE)
    }
}
