package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test

class plugin_manifest_level2_test {

    @Test
    fun `assistant 的五个字段全部解析出来`() {
        val manifest = parse(
            extra = ""","assistant": { "name": "小助手", "open": "open", "explain": "explain", "fix": "fix", "settings": "settings" }"""
        )
        val assistant = manifest.assistant!!
        assertThat(assistant.name).isEqualTo("小助手")
        assertThat(assistant.open).isEqualTo("open")
        assertThat(assistant.explain).isEqualTo("explain")
        assertThat(assistant.fix).isEqualTo("fix")
        assertThat(assistant.settings).isEqualTo("settings")
    }

    @Test
    fun `没写 assistant 首页标签和首页卡片时都是空`() {
        val manifest = parse(extra = "")
        assertThat(manifest.assistant).isNull()
        assertThat(manifest.home_tabs).isEmpty()
        assertThat(manifest.home_cards).isEmpty()
    }

    @Test
    fun `assistant 缺 open 直接报清单错误`() {
        val error = assertThrows(plugin_manifest_error::class.java) {
            parse(extra = ""","assistant": { "name": "小助手" }""")
        }
        assertThat(error.message).contains("open")
    }

    @Test
    fun `assistant 引用的命令必须都存在`() {
        val reasons = validate(
            extra = ""","assistant": { "open": "ghost-open", "explain": "ghost-explain", "fix": "fix", "settings": "settings" }"""
        )
        assertThat(reasons).containsExactly(
            "assistant 的 open「ghost-open」引用了不存在的命令",
            "assistant 的 explain「ghost-explain」引用了不存在的命令"
        )
    }

    @Test
    fun `assistant 名称空白或过长返回原因`() {
        assertThat(validate(extra = ""","assistant": { "name": "  ", "open": "open" }"""))
            .containsExactly("assistant 的 name 不能是空白")
        assertThat(validate(extra = ""","assistant": { "name": "一二三四五六七八九十一二三四五六七八九十壹", "open": "open" }"""))
            .containsExactly("assistant 的 name 最多 20 个字")
    }

    @Test
    fun `assistant 的可选命令写成空白返回原因`() {
        assertThat(validate(extra = ""","assistant": { "open": "open", "fix": " " }"""))
            .containsExactly("assistant 的 fix 不能是空白(不提供就删掉这个字段)")
    }

    @Test
    fun `api 低于 2 时助手 首页标签 首页卡片 侧边面板都不通过`() {
        val reasons = validate(
            api = 1,
            extra = ""","assistant": { "open": "open" },
                "homeTabs": [ { "id": "learn", "title": "学习", "view": "home" } ],
                "homeCards": [ { "id": "clone", "title": "克隆项目", "command": "clone" } ]"""
        )
        assertThat(reasons).containsExactly(
            "视图「chat」的 container「editor.side」需要 api ≥ 2",
            "assistant 需要 api ≥ 2",
            "homeTabs 需要 api ≥ 2",
            "homeCards 需要 api ≥ 2"
        )
    }

    @Test
    fun `合法的助手 标签 卡片 侧边面板在 api 2 下没有原因`() {
        val reasons = validate(
            extra = ""","assistant": { "open": "open", "explain": "explain", "fix": "fix", "settings": "settings" },
                "homeTabs": [ { "id": "learn", "title": "学习", "icon": "School", "view": "home" } ],
                "homeCards": [ { "id": "clone", "title": "克隆 Git 项目", "description": "从仓库地址导入", "icon": "CloudDownload", "command": "clone" } ]"""
        )
        assertThat(reasons).isEmpty()
    }

    @Test
    fun `首页标签的解析与引用校验`() {
        val parsed = parse(
            extra = ""","homeTabs": [ { "id": "learn", "title": "学习", "icon": "School", "view": "home" } ]"""
        )
        assertThat(parsed.home_tabs.single()).isEqualTo(manifest_home_tab("learn", "学习", "School", "home"))

        assertThat(validate(extra = ""","homeTabs": [ { "id": "a", "title": "甲", "view": "ghost" } ]"""))
            .containsExactly("首页标签「a」引用了不存在的视图「ghost」")
        assertThat(validate(extra = ""","homeTabs": [ { "id": "a", "title": "甲", "view": "panel" } ]"""))
            .containsExactly("首页标签「a」引用的视图「panel」必须是 page 容器")
        assertThat(validate(extra = ""","homeTabs": [ { "id": "a", "title": "一二三四五六七", "view": "home" } ]"""))
            .containsExactly("首页标签「a」的 title 最多 6 个字")
        assertThat(validate(extra = ""","homeTabs": [ { "id": "a", "title": "甲", "view": "home" }, { "id": "b", "title": "乙", "view": "home" } ]"""))
            .containsExactly("homeTabs 每个插件最多声明 1 个")
    }

    @Test
    fun `首页卡片的解析与校验`() {
        val parsed = parse(
            extra = ""","homeCards": [ { "id": "clone", "title": "克隆 Git 项目", "description": "从仓库地址导入", "icon": "CloudDownload", "command": "clone" } ]"""
        )
        val card = parsed.home_cards.single()
        assertThat(card.id).isEqualTo("clone")
        assertThat(card.title).isEqualTo("克隆 Git 项目")
        assertThat(card.description).isEqualTo("从仓库地址导入")
        assertThat(card.icon).isEqualTo("CloudDownload")
        assertThat(card.command).isEqualTo("clone")

        assertThat(validate(extra = ""","homeCards": [ { "id": "c", "title": "卡片", "command": "ghost" } ]"""))
            .containsExactly("首页卡片「c」引用了不存在的命令「ghost」")
        assertThat(validate(extra = ""","homeCards": [ { "id": "c", "title": "一二三四五六七八九十一二三", "command": "clone" } ]"""))
            .containsExactly("首页卡片「c」的 title 最多 12 个字")
        assertThat(validate(extra = ""","homeCards": [ { "id": "c", "title": "卡片", "description": "${"长".repeat(41)}", "command": "clone" } ]"""))
            .containsExactly("首页卡片「c」的 description 最多 40 个字")
        assertThat(
            validate(
                extra = ""","homeCards": [
                    { "id": "c1", "title": "一", "command": "clone" }, { "id": "c2", "title": "二", "command": "clone" },
                    { "id": "c1", "title": "三", "command": "clone" }, { "id": "c4", "title": "四", "command": "clone" }
                ]"""
            )
        ).containsExactly("homeCards 每个插件最多声明 3 个", "首页卡片 id「c1」重复")
    }

    @Test
    fun `注册表按插件顺序汇总助手 标签 卡片 撤下后清空`() {
        val registry = extension_registry()
        val zeta = assistant_def("com.zeta", "Zeta 助手", "open", null, null, null)
        val alpha = assistant_def("com.alpha", "Alpha 助手", "open", "explain", null, "settings")
        registry.publish(
            registry_publication("com.zeta", "zeta 插件").apply {
                assistant += zeta
                home_cards += home_card_def("com.zeta", "c1", "一", "", "Add", "clone")
            }
        )
        registry.publish(
            registry_publication("com.alpha", "alpha 插件").apply {
                assistant += alpha
                home_tabs += home_tab_def("com.alpha", "learn", "学习", "School", "home")
            }
        )

        assertThat(registry.assistants.value).containsExactly(alpha, zeta).inOrder()
        assertThat(registry.home_tabs.value.single().key).isEqualTo("com.alpha/learn")
        assertThat(registry.home_cards.value.single().key).isEqualTo("com.zeta/c1")

        registry.publish(registry_publication("com.zeta", "zeta 插件").apply { assistant += zeta.copy(name = "新名字") })
        assertThat(registry.assistants.value.first { it.owner == "com.zeta" }.name).isEqualTo("新名字")
        assertThat(registry.home_cards.value).isEmpty()

        registry.remove("com.alpha")
        assertThat(registry.assistants.value.map { it.owner }).containsExactly("com.zeta")
        assertThat(registry.home_tabs.value).isEmpty()
    }

    @Test
    fun `助手名称缺省用插件名`() {
        val source = plugin_source(
            id = "com.example.demo",
            name = "示例插件",
            version = "1.0.0",
            dir = File("/tmp/plugins/com.example.demo"),
            manifest = manifest_json(extra = ""","assistant": { "open": "open" }"""),
        )
        val publication = registry_publication_of(source, plugin_manifest_parser.parse(source.manifest))
        assertThat(publication.assistant.single().name).isEqualTo("示例插件")
    }

    private fun manifest_json(api: Int = 2, extra: String = ""): String = """
        {
          "id": "com.example.demo",
          "name": "示例插件",
          "version": "1.0.0",
          "api": $api,
          "entry": "com.example.demo.Plugin",
          "commands": [
            { "id": "open", "title": "打开" },
            { "id": "explain", "title": "解释" },
            { "id": "fix", "title": "修复" },
            { "id": "settings", "title": "设置" },
            { "id": "clone", "title": "克隆" }
          ],
          "views": [
            { "id": "chat", "title": "对话", "container": "editor.side" },
            { "id": "home", "title": "首页", "container": "page" },
            { "id": "panel", "title": "弹层" }
          ]$extra
        }
    """.trimIndent()

    private fun parse(api: Int = 2, extra: String = ""): plugin_manifest_v2 =
        plugin_manifest_parser.parse(manifest_json(api, extra).also { JSONObject(it) })

    private fun validate(api: Int = 2, extra: String = ""): List<String> =
        plugin_manifest_validator.validate(parse(api, extra), all_template_ids = emptySet())
}
