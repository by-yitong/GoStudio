package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.PluginApi
import org.junit.Test
import java.io.File

class demo_everything_manifest_test {

    private val builtin_template_ids = setOf("hello", "http-request", "http", "cli", "webapi", "database", "gin", "gorm", "imported")

    private fun manifest_text(): String {
        val local = File("plugin/manifest.json")
        val demo = File("../../examples/plugins-kotlin/demo-everything/plugin/manifest.json")
        val file = listOf(local, demo).firstOrNull { it.isFile }
            ?: error("找不到 demo-everything 的 manifest.json,尝试过:${local.absolutePath} 与 ${demo.absolutePath}")
        return file.readText()
    }

    private fun parse() = plugin_manifest_parser.parse(manifest_text())

    @Test
    fun `manifest parses and passes the runtime validator`() {
        val parsed = parse()
        assertThat(parsed.id).isEqualTo("com.gostudio.demo.everything")
        assertThat(parsed.entry).isEqualTo("com.gostudio.demo.everything.DemoEverythingPlugin")
        val errors = plugin_manifest_validator.validate(parsed, parsed.project_templates.map { it.id }.toSet() + builtin_template_ids)
        assertThat(errors).isEmpty()
    }

    @Test
    fun `the tutorial points at a markdown file shipped with the plugin`() {
        val parsed = parse()
        val tutorial = parsed.tutorials.single()

        assertThat(tutorial.id).isEqualTo("demo-basics")
        assertThat(tutorial.lessons.single().file).isEqualTo("tutorials/demo-basics/01-tour.md")
        val file = File("../../examples/plugins-kotlin/demo-everything/plugin-assets/${tutorial.lessons.single().file}")
        assertThat(file.isFile).isTrue()
        assertThat(file.readText()).contains("# 这个示例插件是什么")
    }

    @Test
    fun `api level does not exceed the host contract`() {
        val parsed = parse()
        assertThat(parsed.api).isNotNull()
        assertThat(parsed.api!!).isAtMost(PluginApi.LEVEL)
    }

    @Test
    fun `menus cover all six locations and demonstrate when conditions`() {
        val parsed = parse()
        val command_ids = parsed.commands.map { it.id }.toSet()
        for (menu in parsed.menus) {
            assertThat(menu.command).isIn(command_ids)
        }
        assertThat(parsed.menus.map { it.location }.toSet()).containsExactlyElementsIn(
            setOf("editor.more", "editor.toolbar", "fileTree.context", "project.actions", "tools.page", "settings.main")
        )
        val conditional = parsed.menus.filter { it.project_kind != null || it.file_extensions.isNotEmpty() || it.file_names.isNotEmpty() }
        assertThat(conditional.map { it.location }).containsAtLeast(
            "editor.more", "editor.toolbar", "fileTree.context", "project.actions"
        )
        assertThat(parsed.menus.first { it.location == "editor.toolbar" }.file_extensions).contains(".demo")
        assertThat(parsed.menus.first { it.location == "fileTree.context" }.file_names).contains("demo.config.json")
    }

    @Test
    fun `views cover all five containers`() {
        val parsed = parse()
        val containers = parsed.views.associate { it.id to it.container }
        assertThat(containers.values).containsAtLeast("sheet", "page", "screen", "editor.panel", "editor.output")
        assertThat(containers.values.count { it == "editor.panel" }).isAtMost(2)
        assertThat(containers.values.count { it == "editor.output" }).isAtMost(2)
    }

    @Test
    fun `tool covers text with pattern select and boolean fields`() {
        val tool = parse().tools.single()
        assertThat(tool.id).isEqualTo("echo-options")
        val types = tool.fields.associateBy { it.id }
        assertThat(types["nickname"]!!.type).isEqualTo("text")
        assertThat(types["nickname"]!!.pattern).isNotEmpty()
        assertThat(types["nickname"]!!.required).isTrue()
        assertThat(types["framework"]!!.type).isEqualTo("select")
        assertThat(types["framework"]!!.options.size).isGreaterThan(6)
        assertThat(types["verbose"]!!.type).isEqualTo("boolean")
        assertThat(tool.show_in).containsExactly("toolbar", "more")
    }

    @Test
    fun `project template carries fields config and afterCreate`() {
        val template = parse().project_templates.single()
        assertThat(template.id).isEqualTo("demo-app")
        assertThat(template.directory).isEqualTo("assets/demo-template")
        assertThat(template.fields.size).isAtLeast(2)
        assertThat(template.config).containsKey("app.app_name")
        assertThat(template.after_create).isNotEmpty()
        val directory = File("../../examples/plugins-kotlin/demo-everything/plugin-assets/demo-template")
        assertThat(File(directory, "README-{{projectName}}.txt").isFile).isTrue()
        assertThat(File(directory, "demo.config.json").isFile).isTrue()
        assertThat(File(directory, "main.demo").isFile).isTrue()
        val binary = File(directory, "assets/logo-{{projectName}}.png")
        assertThat(binary.isFile).isTrue()
        assertThat(binary.length()).isGreaterThan(0)
        assertThat(File(directory, "README-{{projectName}}.txt").readText()).contains("{{author}}")
    }

    @Test
    fun `project kind wires run and preview actions to the template`() {
        val parsed = parse()
        val kind = parsed.project_kinds.single()
        assertThat(kind.id).isEqualTo("demo-everything")
        assertThat(kind.template).isEqualTo("demo-app")
        assertThat(kind.markers).contains("demo.config.json")
        assertThat(kind.actions).containsAtLeast("run", "run", "preview", "preview")
        val command_ids = parsed.commands.map { it.id }.toSet()
        assertThat(command_ids).containsAtLeastElementsIn(kind.actions.values)
    }

    @Test
    fun `language declares grammar and both comment styles`() {
        val language = parse().languages.single()
        assertThat(language.id).isEqualTo("demo")
        assertThat(language.extensions).contains(".demo")
        assertThat(language.grammar).isEqualTo("assets/demo-language/demo.tmLanguage.json")
        assertThat(language.line_comment).isEqualTo("//")
        assertThat(language.block_comment).containsExactly("/*", "*/").inOrder()
        assertThat(language.lsp).isNull()
        val grammar = File("../../examples/plugins-kotlin/demo-everything/plugin-assets/demo-language/demo.tmLanguage.json")
        assertThat(grammar.isFile).isTrue()
        val scope = org.json.JSONObject(grammar.readText())
        assertThat(scope.getString("scopeName")).isEqualTo("source.demo")
    }

    @Test
    fun `toolchain uses script recipe with detect and uninstall`() {
        val toolchain = parse().toolchains.single()
        assertThat(toolchain.id).isEqualTo("demo-kit")
        assertThat(toolchain.category).isEqualTo("development")
        assertThat(toolchain.path).isNotEmpty()
        val install = toolchain.install as toolchain_recipe.script
        assertThat(install.command).contains("demo-kit")
        val uninstall = toolchain.uninstall as toolchain_recipe.delete
        assertThat(uninstall.target).isEqualTo("/home/gostudio/.demo-kit")
        assertThat(toolchain.detect!!.command).isNotEmpty()
        assertThat(toolchain.detect!!.output_pattern).isNotEmpty()
    }

    @Test
    fun `configuration covers all three scopes and settings page points to a view`() {
        val parsed = parse()
        val scopes = parsed.configurations.associate { it.key to it.scope }
        assertThat(scopes.values).containsAtLeast("plugin", "editor", "project")
        val view_ids = parsed.views.map { it.id }.toSet()
        val page = parsed.settings_pages.single()
        assertThat(page.view).isIn(view_ids)
    }

    @Test
    fun `acceptance hooks are declared as commands`() {
        val titles = parse().commands.map { it.title }
        assertThat(titles).containsAtLeast(
            "演示:下次加载时故意失败",
            "演示:命令里抛错",
            "演示:超长输出 400 行",
            "演示:持续输出 30 秒",
            "演示:启动后台进程",
            "演示:停止后台进程",
            "演示:列出我的进程"
        )
    }

    @Test
    fun `activation events cover the seven published events`() {
        val parsed = parse()
        assertThat(parsed.activation_events).containsExactlyElementsIn(
            setOf(
                "app.started", "project.opened", "project.closed",
                "file.saved", "files.changed", "editor.file.opened", "editor.file.closed"
            )
        )
    }
}
