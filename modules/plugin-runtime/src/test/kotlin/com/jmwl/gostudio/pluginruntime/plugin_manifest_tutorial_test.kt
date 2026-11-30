package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class plugin_manifest_tutorial_test {

    private val tutorials_json = """
        "tutorials": [
          {
            "id": "designer-basics",
            "title": "可视化设计器入门",
            "summary": "拖组件、改属性、接事件",
            "category": "App 界面",
            "lessons": [
              { "id": "first-layout", "title": "搭出第一个界面", "file": "tutorials/designer/01-first-layout.md" },
              { "id": "properties", "title": "改属性", "file": "tutorials/designer/02-properties.md" }
            ]
          }
        ]"""

    private val one_tutorial = """"tutorials": [ { "id": "a", "title": "教程", "lessons": [ { "id": "l", "title": "课", "file": "a.md" } ] } ]"""

    private fun json(extra: String, api: Int = 3, name: String = "App 界面", id: String = "com.example.appui"): String = """
        {
          "id": "$id", "name": "$name", "version": "1.0.0", "api": $api, "entry": "com.example.Entry"${if (extra.isBlank()) "" else ",$extra"}
        }""".trimIndent()

    private fun manifest(extra: String = tutorials_json, api: Int = 3): plugin_manifest_v2 =
        plugin_manifest_parser.parse(json(extra, api))

    private fun reasons(extra: String = tutorials_json, api: Int = 3): List<String> =
        plugin_manifest_validator.validate(manifest(extra, api), emptySet())

    private fun with(id: String, lessons: String = """[ { "id": "l", "title": "课", "file": "a.md" } ]""", title: String = "教程") =
        """"tutorials": [ { "id": "$id", "title": "$title", "lessons": $lessons } ]"""

    @Test
    fun `tutorials and their lessons are parsed`() {
        val tutorial = manifest().tutorials.single()

        assertThat(tutorial.id).isEqualTo("designer-basics")
        assertThat(tutorial.title).isEqualTo("可视化设计器入门")
        assertThat(tutorial.summary).isEqualTo("拖组件、改属性、接事件")
        assertThat(tutorial.category).isEqualTo("App 界面")
        assertThat(tutorial.lessons.map { it.id }).containsExactly("first-layout", "properties").inOrder()
        assertThat(tutorial.lessons.last().file).isEqualTo("tutorials/designer/02-properties.md")
    }

    @Test
    fun `no tutorials and a blank category are fine`() {
        assertThat(manifest(extra = "").tutorials).isEmpty()
        assertThat(reasons(extra = "")).isEmpty()
        assertThat(manifest(extra = one_tutorial).tutorials.single().category).isNull()
        assertThat(manifest(extra = one_tutorial).tutorials.single().summary).isEmpty()
        assertThat(reasons(extra = one_tutorial)).isEmpty()
    }

    @Test
    fun `tutorials need api 3`() {
        assertThat(reasons()).isEmpty()
        assertThat(reasons(api = 2)).containsExactly("tutorials 需要 api ≥ 3")
    }

    @Test
    fun `ids files and sizes are checked`() {
        assertThat(reasons(with("Bad_Id"))).contains("教程「Bad_Id」的 id 只能用小写字母、数字、短横线")
        assertThat(reasons(with("a", lessons = "[]"))).contains("教程「a」至少要有一课")
        assertThat(reasons(with("a", title = "一二三四五六七八九十一二三四五六七八九十多"))).contains("教程「a」的 title 最多 20 个字")
        assertThat(
            reasons(with("a", lessons = """[ { "id": "l", "title": "课", "file": "a.md" }, { "id": "l", "title": "课", "file": "b.md" } ]"""))
        ).contains("教程「a」里课程 id「l」重复")
        assertThat(reasons(with("a", lessons = """[ { "id": "l", "title": "课", "file": "../secret.md" } ]""")))
            .containsExactly("教程「a」的课程「l」的 file 要是 assets 目录里的相对路径")
        assertThat(reasons(with("a", lessons = """[ { "id": "l", "title": "课", "file": "/etc/passwd" } ]""")))
            .containsExactly("教程「a」的课程「l」的 file 要是 assets 目录里的相对路径")
        assertThat(reasons(with("a", lessons = """[ { "id": "l", "title": "课", "file": "lesson.txt" } ]""")))
            .containsExactly("教程「a」的课程「l」的 file 要是 .md 文件")
        assertThat(reasons(with("a", lessons = """[ { "id": "Bad", "title": "课", "file": "a.md" } ]""")))
            .containsExactly("教程「a」的课程「Bad」的 id 只能用小写字母、数字、短横线")
    }

    @Test
    fun `at most five tutorials per plugin`() {
        val many = (1..6).joinToString(",", prefix = """"tutorials": [ """, postfix = " ]") { index ->
            """{ "id": "t$index", "title": "教程 $index", "lessons": [ { "id": "l", "title": "课", "file": "a.md" } ] }"""
        }

        assertThat(reasons(many)).contains("tutorials 每个插件最多声明 5 个")
    }

    @Test
    fun `the registry lists tutorials from every plugin and forgets a withdrawn one`() {
        val registry = extension_registry()
        fun publish(id: String, name: String) {
            val text = json(one_tutorial, name = name, id = id)
            val source = plugin_source(id, name, "1.0.0", File("/tmp/plugins/$id"), text)
            registry.publish(registry_publication_of(source, plugin_manifest_parser.parse(text)))
        }

        publish("com.example.first", "第一个")
        publish("com.example.second", "第二个")

        assertThat(registry.tutorials.value.map { it.key }).containsExactly("com.example.first/a", "com.example.second/a").inOrder()
        assertThat(registry.tutorials.value.first().lessons.single().title).isEqualTo("课")

        registry.remove("com.example.first")
        assertThat(registry.tutorials.value.map { it.key }).containsExactly("com.example.second/a")
    }

    @Test
    fun `a blank title is a manifest error before validation`() {
        val thrown = runCatching { manifest(with("a", title = " ")) }.exceptionOrNull()

        assertThat(thrown).isInstanceOf(plugin_manifest_error::class.java)
        assertThat(thrown!!.message).contains("title")
    }
}
