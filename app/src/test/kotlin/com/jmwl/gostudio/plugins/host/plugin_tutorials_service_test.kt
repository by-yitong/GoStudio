package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.tutorial_def
import com.jmwl.gostudio.pluginruntime.tutorial_lesson_def
import com.jmwl.gostudio.plugins.plugin_instance
import com.jmwl.gostudio.plugins.plugin_manifest
import java.io.File
import org.junit.Test

class plugin_tutorials_service_test {

    private val definition = tutorial_def(
        owner = "com.example.notes", id = "basics", title = "笔记入门", summary = "记下第一条笔记", category = "示例",
        lessons = listOf(tutorial_lesson_def("first", "第一条笔记", "tutorials/basics/01.md"))
    )

    @Test
    fun `a tutorial carries its plugin name and the plugin assets directory`() {
        val instance = plugin_instance(
            manifest = plugin_manifest(id = "com.example.notes", name = "随手记", version = "1.0.0"),
            dir = File("/data/plugins/notes"),
            enabled = true,
            compatible = true
        )

        val tutorial = tutorial_api_of(definition) { owner -> instance.takeIf { owner == it.id } }

        assertThat(tutorial.key).isEqualTo("com.example.notes/basics")
        assertThat(tutorial.owner_name).isEqualTo("随手记")
        assertThat(tutorial.category).isEqualTo("示例")
        assertThat(tutorial.assets_dir).isEqualTo(File("/data/plugins/notes/assets"))
        assertThat(tutorial.lessons.single().file).isEqualTo("tutorials/basics/01.md")
    }

    @Test
    fun `without a category or a plugin record the plugin id stands in`() {
        val plain = definition.copy(category = null)

        val tutorial = tutorial_api_of(plain) { null }

        assertThat(tutorial.category).isEmpty()
        assertThat(tutorial.owner_name).isEqualTo("com.example.notes")
        assertThat(tutorial.assets_dir).isNull()
    }
}
