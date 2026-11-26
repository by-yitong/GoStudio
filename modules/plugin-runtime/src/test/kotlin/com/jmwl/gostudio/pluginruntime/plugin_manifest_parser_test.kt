package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class plugin_manifest_parser_test {

    @Test
    fun `完整清单解析出全部贡献`() {
        val manifest = plugin_manifest_parser.parse(full_manifest())

        assertThat(manifest.id).isEqualTo("com.example.demo")
        assertThat(manifest.name).isEqualTo("示例插件")
        assertThat(manifest.version).isEqualTo("1.0.0")
        assertThat(manifest.description).isEqualTo("一句话描述")
        assertThat(manifest.author).isEqualTo("作者")
        assertThat(manifest.category).isEqualTo("plugin")
        assertThat(manifest.min_app_version).isEqualTo(0)
        assertThat(manifest.api).isEqualTo(1)
        assertThat(manifest.entry).isEqualTo("com.example.demo.Plugin")
        assertThat(manifest.load_at_startup).isFalse()
        assertThat(manifest.activation_events).containsExactly("project.opened")
        assertThat(manifest.permissions).containsExactly("processes", "files", "ui").inOrder()

        val command = manifest.commands.single()
        assertThat(command.id).isEqualTo("build")
        assertThat(command.title).isEqualTo("构建")
        assertThat(command.icon).isEqualTo("Build")

        val menu = manifest.menus.single()
        assertThat(menu.location).isEqualTo("editor.more")
        assertThat(menu.command).isEqualTo("build")
        assertThat(menu.project_kind).isEqualTo("demo")
        assertThat(menu.file_extensions).isEmpty()
        assertThat(menu.file_names).isEmpty()

        val view = manifest.views.single()
        assertThat(view.id).isEqualTo("dashboard")
        assertThat(view.title).isEqualTo("看板")
        assertThat(view.icon).isEqualTo("Dashboard")
        assertThat(view.container).isEqualTo("page")

        val tool = manifest.tools.single()
        assertThat(tool.id).isEqualTo("word-count")
        assertThat(tool.name).isEqualTo("字数统计")
        assertThat(tool.description).isEqualTo("统计字符数")
        assertThat(tool.timeout_millis).isEqualTo(30000L)
        val tool_field = tool.fields.single()
        assertThat(tool_field.id).isEqualTo("countSpaces")
        assertThat(tool_field.type).isEqualTo("boolean")
        assertThat(tool_field.default).isEqualTo("false")
        assertThat(tool_field.required).isFalse()
        assertThat(tool_field.options).isEmpty()

        val template = manifest.project_templates.single()
        assertThat(template.id).isEqualTo("demo-site")
        assertThat(template.title).isEqualTo("Demo 站点")
        assertThat(template.directory).isEqualTo("assets/site-template")
        assertThat(template.after_create).containsExactly("npm install")
        assertThat(template.config).containsExactlyEntriesIn(mapOf("demo.framework" to "{{framework}}"))
        assertThat(template.fields).hasSize(2)
        val select_field = template.fields[0]
        assertThat(select_field.type).isEqualTo("select")
        assertThat(select_field.default).isEqualTo("react")
        assertThat(select_field.options.map { it.value }).containsExactly("react", "vue").inOrder()
        assertThat(select_field.options[0].label).isEqualTo("React")
        val text_field = template.fields[1]
        assertThat(text_field.required).isTrue()
        assertThat(text_field.pattern).isEqualTo("^[a-z][a-z0-9_]*$")

        val kind = manifest.project_kinds.single()
        assertThat(kind.id).isEqualTo("demo-site")
        assertThat(kind.template).isEqualTo("demo-site")
        assertThat(kind.markers).containsExactly("demo.config.json")
        assertThat(kind.actions).containsExactlyEntriesIn(
            mapOf(
                "run" to "run", "build" to "build", "preview" to "preview",
                "pack" to "pack", "design" to "design", "futureAction" to "build",
            )
        )

        val language = manifest.languages.single()
        assertThat(language.id).isEqualTo("demo")
        assertThat(language.extensions).containsExactly(".demo", ".demox").inOrder()
        assertThat(language.file_names).containsExactly("Demofile")
        assertThat(language.grammar).isEqualTo("assets/demo.tmLanguage.json")
        assertThat(language.configuration).isEqualTo("assets/demo-language-configuration.json")
        assertThat(language.line_comment).isEqualTo("//")
        assertThat(language.block_comment).containsExactly("/*", "*/").inOrder()
        val lsp = language.lsp!!
        assertThat(lsp.command).containsExactly("demo-language-server", "--stdio").inOrder()
        assertThat(lsp.extensions).containsExactly(".demo")
        assertThat(lsp.requires_toolchain).isEqualTo("node")
        assertThat(lsp.initialization_options).contains("provideFormatter")

        val toolchain = manifest.toolchains.single()
        assertThat(toolchain.id).isEqualTo("node")
        assertThat(toolchain.category).isEqualTo("development")
        assertThat(toolchain.version).isEqualTo("22")
        assertThat(toolchain.path).containsExactly("usr/local/node/bin")
        assertThat(toolchain.env)
            .containsExactlyEntriesIn(mapOf("NODE_PATH" to "/usr/local/node/lib/node_modules"))
        assertThat(toolchain.requires).isEmpty()
        val detect = toolchain.detect!!
        assertThat(detect.file).isEqualTo("usr/local/node/bin/node")
        assertThat(detect.command).isNull()
        val install = toolchain.install as toolchain_recipe.archive
        assertThat(install.url).isEqualTo("https://example/node.tar.gz")
        assertThat(install.mirrors).containsExactly("https://mirror/node.tar.gz")
        assertThat(install.sha256).isEqualTo("abc123")
        assertThat(install.strip_components).isEqualTo(1)
        assertThat(install.target).isEqualTo("usr/local/node")
        val uninstall = toolchain.uninstall as toolchain_recipe.delete
        assertThat(uninstall.target).isEqualTo("usr/local/node")

        val configuration = manifest.configurations.single()
        assertThat(configuration.key).isEqualTo("autoFormat")
        assertThat(configuration.type).isEqualTo("boolean")
        assertThat(configuration.default).isEqualTo(true)
        assertThat(configuration.scope).isEqualTo("plugin")

        val settings_page = manifest.settings_pages.single()
        assertThat(settings_page.id).isEqualTo("settings")
        assertThat(settings_page.view).isEqualTo("dashboard")
    }

    @Test
    fun `未知键被忽略`() {
        val manifest = plugin_manifest_parser.parse(
            """
            {
              "id": "com.example.demo",
              "name": "示例插件",
              "version": "1.0.0",
              "api": 1,
              "entry": "com.example.demo.Plugin",
              "futureKey": { "nested": [1, 2, 3] },
              "commands": [ { "id": "build", "title": "构建", "futureCommandKey": true } ]
            }
            """.trimIndent()
        )
        assertThat(manifest.commands.single().id).isEqualTo("build")
        assertThat(manifest.commands.single().title).isEqualTo("构建")
    }

    @Test
    fun `无 entry 的老数据包清单解析后不是代码插件`() {
        val manifest = plugin_manifest_parser.parse(
            """
            {
              "id": "com.example.datapack",
              "name": "数据包",
              "version": "1.0.0",
              "category": "builtin",
              "unknownField": 1
            }
            """.trimIndent()
        )
        assertThat(manifest.api).isNull()
        assertThat(manifest.entry).isNull()
        assertThat(manifest.load_at_startup).isFalse()
        assertThat(manifest.commands).isEmpty()
        assertThat(manifest.menus).isEmpty()
        assertThat(manifest.views).isEmpty()
        assertThat(manifest.tools).isEmpty()
        assertThat(manifest.project_templates).isEmpty()
        assertThat(manifest.project_kinds).isEmpty()
        assertThat(manifest.languages).isEmpty()
        assertThat(manifest.toolchains).isEmpty()
        assertThat(manifest.configurations).isEmpty()
        assertThat(manifest.settings_pages).isEmpty()
    }

    @Test
    fun `loadAtStartup 与激活事件解析`() {
        val manifest = plugin_manifest_parser.parse(
            """
            {
              "id": "com.example.demo",
              "name": "示例插件",
              "version": "1.0.0",
              "api": 1,
              "entry": "com.example.demo.Plugin",
              "loadAtStartup": true,
              "activationEvents": ["project.opened", "file.saved"]
            }
            """.trimIndent()
        )
        assertThat(manifest.load_at_startup).isTrue()
        assertThat(manifest.activation_events).containsExactly("project.opened", "file.saved").inOrder()
    }

    @Test
    fun `不是 JSON 对象时给出明确原因`() {
        assertThat(parse_error("这不是 JSON")).contains("清单不是合法的 JSON 对象")
        assertThat(parse_error("[]")).contains("清单不是合法的 JSON 对象")
    }

    @Test
    fun `缺少必填字段时给出明确原因`() {
        assertThat(parse_error("{}")).contains("清单缺少 id")
        assertThat(parse_error("""{"id": "com.example.demo"}""")).contains("清单缺少 name")
        assertThat(
            parse_error("""{"id": "com.example.demo", "name": "示例"}""")
        ).contains("清单缺少 version")
    }

    @Test
    fun `必填字段为空字符串或类型不对时给出明确原因`() {
        assertThat(parse_error("""{"id": "", "name": "n", "version": "1.0.0"}""")).contains("id")
        assertThat(parse_error("""{"id": 1, "name": "n", "version": "1.0.0"}""")).contains("id")
        assertThat(
            parse_error("""{"id": "a", "name": "n", "version": "1.0.0", "commands": "build"}""")
        ).contains("commands 应为数组")
        assertThat(
            parse_error("""{"id": "a", "name": "n", "version": "1.0.0", "commands": ["build"]}""")
        ).contains("commands[0] 应为对象")
        assertThat(
            parse_error("""{"id": "a", "name": "n", "version": "1.0.0", "activationEvents": [1]}""")
        ).contains("activationEvents[0] 应为字符串")
    }

    @Test
    fun `不认识的安装配方类型给出明确原因`() {
        assertThat(
            parse_error(
                """
                {
                  "id": "a", "name": "n", "version": "1.0.0",
                  "toolchains": [ { "id": "x", "name": "X", "install": { "type": "magic" } } ]
                }
                """.trimIndent()
            )
        ).contains("配方类型不认识")
    }

    @Test
    fun `模板 config 值不是字符串或不是对象时给出带位置的原因`() {
        assertThat(
            parse_error(
                """
                {
                  "id": "a", "name": "n", "version": "1.0.0",
                  "projectTemplates": [ { "id": "demo", "title": "D",
                    "config": { "app.name": 3 } } ]
                }
                """.trimIndent()
            )
        ).contains("projectTemplates[\"demo\"].config[\"app.name\"] 应为字符串")
        assertThat(
            parse_error(
                """
                {
                  "id": "a", "name": "n", "version": "1.0.0",
                  "projectTemplates": [ { "id": "demo", "title": "D", "config": "x" } ]
                }
                """.trimIndent()
            )
        ).contains("projectTemplates[\"demo\"].config 应为对象")
    }

    @Test
    fun `工具链 env 的值不是字符串时给出带位置的原因`() {
        assertThat(
            parse_error(
                """
                {
                  "id": "a", "name": "n", "version": "1.0.0",
                  "toolchains": [ { "id": "node", "name": "Node", "env": { "NODE_PATH": 3 } } ]
                }
                """.trimIndent()
            )
        ).contains("toolchains[\"node\"].env[\"NODE_PATH\"] 应为字符串")
    }

    private fun parse_error(json: String): String {
        val error = runCatching { plugin_manifest_parser.parse(json) }.exceptionOrNull()
        assertThat(error).isNotNull()
        return error!!.message ?: ""
    }

    private fun full_manifest(): String =
        """
        {
          "id": "com.example.demo",
          "name": "示例插件",
          "version": "1.0.0",
          "description": "一句话描述",
          "author": "作者",
          "category": "plugin",
          "min_app_version": 0,
          "api": 1,
          "entry": "com.example.demo.Plugin",
          "loadAtStartup": false,
          "activationEvents": ["project.opened"],
          "permissions": ["processes", "files", "ui"],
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
              "actions": { "run": "run", "build": "build", "preview": "preview", "pack": "pack", "design": "design", "futureAction": "build" }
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
              "requires": [],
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
