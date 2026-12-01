package com.gostudio.jsontogo

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.pluginruntime.plugin_manifest_parser
import com.jmwl.gostudio.pluginruntime.plugin_manifest_validator
import com.jmwl.gostudio.pluginruntime.tool_placements
import org.junit.Test
import java.io.File

class json_to_go_manifest_test {

    private fun module_file(relative: String): File {
        val local = File(relative)
        check(local.isFile) { "测试工作目录不是模块根目录,找不到 $relative" }
        return local
    }

    private fun manifest() = plugin_manifest_parser.parse(module_file("plugin/manifest.json").readText())

    @Test
    fun `清单通过运行时校验`() {
        val parsed = manifest()
        assertThat(parsed.id).isEqualTo("com.gostudio.jsontogo")
        assertThat(parsed.entry).isEqualTo("com.gostudio.jsontogo.json_to_go_plugin")
        assertThat(plugin_manifest_validator.validate(parsed, emptySet())).isEmpty()
    }

    @Test
    fun `接口等级跟着宿主走`() {
        assertThat(manifest().api).isEqualTo(PluginApi.LEVEL)
    }

    @Test
    fun `工具叫 json2go 只放在编辑工具栏`() {
        val tool = manifest().tools.single()
        assertThat(tool.id).isEqualTo("json-to-go")
        assertThat(tool.name).isEqualTo("json2go")
        assertThat(tool.show_in).containsExactly(tool_placements.TOOLBAR)
    }

    @Test
    fun `教程课文里的工具名和入口跟清单一致`() {
        val parsed = manifest()
        val tool = parsed.tools.single()
        val lesson = parsed.tutorials.single().lessons.single()
        val text = module_file("plugin-assets/${lesson.file}").readText()

        assertThat(text).contains("「${tool.name}」")
        assertThat(text).contains("工具栏")
        assertThat(text).doesNotContain("json2code")
        assertThat(text).doesNotContain("工具页")
    }
}
