package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class plugin_contributions_test {

    @Test
    fun `清单的全部贡献逐项映射进注册表`() {
        val source = plugin_source(
            id = "com.example.demo",
            name = "示例插件",
            version = "1.0.0",
            dir = File("/tmp/plugins/com.example.demo"),
            manifest = FULL_MANIFEST,
        )
        val manifest = plugin_manifest_parser.parse(source.manifest)
        val registry = extension_registry()
        registry.publish(registry_publication_of(source, manifest))

        assertThat(registry.commands.value).hasSize(1)
        val command = registry.commands.value.single()
        assertThat(command.owner).isEqualTo("com.example.demo")
        assertThat(command.id).isEqualTo("build")
        assertThat(command.title).isEqualTo("构建")
        assertThat(command.key).isEqualTo("com.example.demo/build")

        val view = registry.views.value.single()
        assertThat(view.id).isEqualTo("dashboard")
        assertThat(view.title).isEqualTo("看板")
        assertThat(view.container).isEqualTo("page")
        assertThat(view.key).isEqualTo("com.example.demo/dashboard")

        val tool = registry.tools.value.single()
        assertThat(tool.id).isEqualTo("word-count")
        assertThat(tool.name).isEqualTo("字数统计")
        assertThat(tool.description).isEqualTo("统计字符数")
        assertThat(tool.timeout_millis).isEqualTo(30000L)
        assertThat(tool.fields.single().id).isEqualTo("countSpaces")
        assertThat(tool.fields.single().default).isEqualTo("false")
        assertThat(tool.key).isEqualTo("com.example.demo/word-count")

        val menu = registry.menu("editor.more", menu_context(project_kind = "demo"))
        assertThat(menu.map { it.id }).containsExactly("build")
        assertThat(registry.menu("editor.more", menu_context())).isEmpty()

        val template = registry.project_templates.value.single()
        assertThat(template.id).isEqualTo("demo-site")
        assertThat(template.title).isEqualTo("Demo 站点")
        assertThat(template.directory).isEqualTo(File("/tmp/plugins/com.example.demo/assets/site-template"))
        assertThat(template.after_create).containsExactly("npm install")
        assertThat(template.config).containsExactlyEntriesIn(mapOf("demo.framework" to "{{framework}}"))
        assertThat(template.fields).hasSize(2)
        assertThat(template.fields[0].options.map { it.value }).containsExactly("react", "vue").inOrder()
        assertThat(template.key).isEqualTo("com.example.demo/demo-site")
        assertThat(registry.builtin_template_factory(template.key)).isNull()

        val kind = registry.project_kinds.value.single()
        assertThat(kind.id).isEqualTo("demo-site")
        assertThat(kind.title).isEqualTo("Demo 站点")
        assertThat(kind.template).isEqualTo("demo-site")
        assertThat(kind.markers).containsExactly("demo.config.json")
        assertThat(kind.actions).containsExactlyEntriesIn(mapOf("run" to "run", "build" to "build"))

        val language = registry.languages.value.single()
        assertThat(language.id).isEqualTo("demo")
        assertThat(language.name).isEqualTo("Demo")
        assertThat(language.extensions).containsExactly(".demo", ".demox").inOrder()
        assertThat(language.file_names).containsExactly("Demofile")
        assertThat(language.grammar_path).isEqualTo("assets/demo.tmLanguage.json")
        assertThat(language.configuration_path).isEqualTo("assets/demo-language-configuration.json")
        assertThat(language.line_comment).isEqualTo("//")
        assertThat(language.block_comment).containsExactly("/*", "*/").inOrder()
        val lsp = language.lsp!!
        assertThat(lsp.extensions).containsExactly(".demo")
        assertThat(lsp.command_provider()).containsExactly("demo-language-server", "--stdio").inOrder()
        assertThat(lsp.initialization_options).contains("provideFormatter")
        assertThat(lsp.requires_toolchain).isEqualTo("node")

        val toolchain = registry.toolchains.value.single()
        assertThat(toolchain.id).isEqualTo("node")
        assertThat(toolchain.owner).isEqualTo("com.example.demo")
        assertThat(toolchain.category).isEqualTo("development")
        assertThat(toolchain.version).isEqualTo("22")
        assertThat(toolchain.path).containsExactly("usr/local/node/bin")
        assertThat(toolchain.env).containsExactlyEntriesIn(mapOf("NODE_PATH" to "/usr/local/node/lib/node_modules"))
        assertThat(toolchain.install).isNull()
        assertThat(toolchain.uninstall).isNull()
        val install = toolchain.install_recipe as toolchain_recipe.archive
        assertThat(install.url).isEqualTo("https://example/node.tar.gz")
        assertThat(install.mirrors).containsExactly("https://mirror/node.tar.gz")
        assertThat(install.strip_components).isEqualTo(1)
        assertThat(install.target).isEqualTo("usr/local/node")
        val uninstall = toolchain.uninstall_recipe as toolchain_recipe.delete
        assertThat(uninstall.target).isEqualTo("usr/local/node")
        val detect_recipe = toolchain.detect_recipe as toolchain_detect_recipe.guest_file
        assertThat(detect_recipe.file).isEqualTo("usr/local/node/bin/node")
        assertThat(toolchain.detect()).isNull()

        val configuration = registry.configurations.value.single()
        assertThat(configuration.owner).isEqualTo("com.example.demo")
        assertThat(configuration.key).isEqualTo("autoFormat")
        assertThat(configuration.type).isEqualTo("boolean")
        assertThat(configuration.default).isEqualTo(true)
        assertThat(configuration.scope).isEqualTo("plugin")

        val settings_page = registry.settings_pages.value.single()
        assertThat(settings_page.owner).isEqualTo("com.example.demo")
        assertThat(settings_page.id).isEqualTo("settings")
        assertThat(settings_page.title).isEqualTo("Demo 设置")
        assertThat(settings_page.view).isEqualTo("dashboard")
    }

    @Test
    fun `命令检测配方映射为 guest_command`() {
        val source = plugin_source(
            id = "com.example.demo",
            name = "示例插件",
            version = "1.0.0",
            dir = File("/tmp/plugins/com.example.demo"),
            manifest = """
                {
                  "id": "com.example.demo",
                  "name": "示例插件",
                  "version": "1.0.0",
                  "toolchains": [ { "id": "node", "name": "Node",
                    "detect": { "command": ["node", "--version"], "outputPattern": "v([0-9.]+)" } } ]
                }
            """.trimIndent(),
        )
        val manifest = plugin_manifest_parser.parse(source.manifest)
        val registry = extension_registry()
        registry.publish(registry_publication_of(source, manifest))

        val detect_recipe = registry.toolchains.value.single().detect_recipe as toolchain_detect_recipe.guest_command
        assertThat(detect_recipe.argv).containsExactly("node", "--version").inOrder()
        assertThat(detect_recipe.output_pattern).isEqualTo("v([0-9.]+)")
    }

    @Test
    fun `没写 config 的模板是空映射、内置登记的 config 进入注册表`() {
        val plugin_source_manifest = """
            {
              "id": "com.example.demo",
              "name": "示例插件",
              "version": "1.0.0",
              "projectTemplates": [ { "id": "plain", "title": "普通模板" } ]
            }
        """.trimIndent()
        val source = plugin_source("com.example.demo", "示例插件", "1.0.0", File("/tmp/plugins/com.example.demo"), plugin_source_manifest)
        val registry = extension_registry()
        registry.publish(registry_publication_of(source, plugin_manifest_parser.parse(source.manifest)))
        assertThat(registry.project_templates.value.single().config).isEmpty()

        registry.add_builtin("builtin") {
            project_template(
                "go-basic", "Go 项目", "Go", "基本模板",
                config = mapOf("go.module" to "{{projectName}}"),
            ) { _, _ -> }
        }
        assertThat(registry.project_templates.value.single { it.owner == "builtin" }.config)
            .containsExactlyEntriesIn(mapOf("go.module" to "{{projectName}}"))
    }

    @Test
    fun `升级发布替换同插件全部贡献`() {
        val registry = extension_registry()
        val source = plugin_source(
            id = "com.example.demo",
            name = "示例插件",
            version = "1.0.0",
            dir = File("/tmp/plugins/com.example.demo"),
            manifest = """{"id":"com.example.demo","name":"示例插件","version":"1.0.0","commands":[{"id":"a","title":"A"}]}""",
        )
        registry.publish(registry_publication_of(source, plugin_manifest_parser.parse(source.manifest)))
        val new_source = plugin_source(
            id = "com.example.demo",
            name = "示例插件",
            version = "2.0.0",
            dir = source.dir,
            manifest = """{"id":"com.example.demo","name":"示例插件","version":"2.0.0","commands":[{"id":"b","title":"B"}]}""",
        )
        registry.publish(registry_publication_of(new_source, plugin_manifest_parser.parse(new_source.manifest)))

        assertThat(registry.commands.value.map { it.id }).containsExactly("b")
    }

    private companion object {
        val FULL_MANIFEST = """
            {
              "id": "com.example.demo",
              "name": "示例插件",
              "version": "1.0.0",
              "api": 1,
              "entry": "com.example.demo.Plugin",
              "commands": [
                { "id": "build", "title": "构建", "icon": "Build" }
              ],
              "menus": [
                { "location": "editor.more", "command": "build", "when": { "projectKind": "demo" } }
              ],
              "views": [
                { "id": "dashboard", "title": "看板", "icon": "Dashboard", "container": "page" }
              ],
              "tools": [
                {
                  "id": "word-count", "name": "字数统计", "icon": "Notes", "description": "统计字符数",
                  "fields": [
                    { "id": "countSpaces", "title": "统计空格", "type": "boolean", "default": false }
                  ],
                  "timeoutMs": 30000
                }
              ],
              "projectTemplates": [
                {
                  "id": "demo-site", "title": "Demo 站点", "icon": "Web", "description": "一句话描述",
                  "directory": "assets/site-template",
      "config": { "demo.framework": "{{framework}}" },
                  "fields": [
                    { "id": "framework", "title": "框架", "type": "select", "default": "react",
                      "options": [ { "value": "react", "label": "React" }, { "value": "vue", "label": "Vue" } ] },
                    { "id": "appName", "title": "应用名称", "type": "text", "required": true, "pattern": "^[a-z][a-z0-9_]*$" }
                  ],
                  "afterCreate": ["npm install"]
                }
              ],
              "projectKinds": [
                {
                  "id": "demo-site", "title": "Demo 站点", "template": "demo-site", "icon": "Web",
                  "markers": ["demo.config.json"],
                  "actions": { "run": "run", "build": "build" }
                }
              ],
              "languages": [
                {
                  "id": "demo", "name": "Demo", "extensions": [".demo", ".demox"], "fileNames": ["Demofile"],
                  "grammar": "assets/demo.tmLanguage.json",
                  "configuration": "assets/demo-language-configuration.json",
                  "lineComment": "//", "blockComment": ["/*", "*/"],
                  "lsp": {
                    "command": ["demo-language-server", "--stdio"],
                    "extensions": [".demo"],
                    "requiresToolchain": "node",
                    "initializationOptions": { "provideFormatter": true }
                  }
                }
              ],
              "toolchains": [
                {
                  "id": "node", "name": "Node.js", "category": "development", "description": "JavaScript 运行环境",
                  "version": "22", "path": ["usr/local/node/bin"], "env": { "NODE_PATH": "/usr/local/node/lib/node_modules" },
                  "detect": { "file": "usr/local/node/bin/node" },
                  "install": {
                    "type": "archive", "url": "https://example/node.tar.gz", "mirrors": ["https://mirror/node.tar.gz"],
                    "sha256": "abc123", "stripComponents": 1, "target": "usr/local/node"
                  },
                  "uninstall": { "type": "delete", "target": "usr/local/node" }
                }
              ],
              "configuration": [
                { "key": "autoFormat", "title": "自动格式化", "description": "保存时格式化", "type": "boolean", "default": true, "scope": "plugin" }
              ],
              "settingsPages": [
                { "id": "settings", "title": "Demo 设置", "view": "dashboard" }
              ]
            }
        """.trimIndent()
    }
}
