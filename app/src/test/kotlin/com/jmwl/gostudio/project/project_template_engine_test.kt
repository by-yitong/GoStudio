package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.form_field_def
import com.jmwl.gostudio.pluginruntime.form_field_option
import com.jmwl.gostudio.pluginruntime.project_template_def
import com.jmwl.gostudio.pluginruntime.template_form_rules
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class project_template_engine_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun template(
        directory: File? = null,
        fields: List<form_field_def> = emptyList(),
        after_create: List<String> = emptyList(),
        config: Map<String, String> = emptyMap()
    ) = project_template_def(
        owner = "builtin", id = "demo", title = "Demo", icon = "", description = "",
        fields = fields, directory = directory, after_create = after_create, config = config
    )

    @Test
    fun `render_values prefers user values and falls back to field defaults`() {
        val def = template(
            fields = listOf(
                form_field_def("framework", "框架", "select", "react", null, false, null,
                    listOf(form_field_option("react", "React"), form_field_option("vue", "Vue"))),
                form_field_def("module", "模块", "text", "demo_mod", null, false, null, emptyList())
            )
        )
        val values = project_template_engine.render_values("my_site", def, mapOf("framework" to "vue"))
        assertThat(values["projectName"]).isEqualTo("my_site")
        assertThat(values["framework"]).isEqualTo("vue")
        assertThat(values["module"]).isEqualTo("demo_mod")
    }

    @Test
    fun `placeholders in file names and content are replaced`() {
        val source = tmp.newFolder("source")
        File(source, "README_{{projectName}}.txt").writeText("项目 {{projectName}} 框架 {{framework}}")
        File(source, "src").mkdirs()
        File(source, "src/{{framework}}.config").writeText("name={{projectName}}")
        val project = tmp.newFolder("project")

        val result = runBlocking {
            project_template_engine.create(
                project_dir = project,
                def = template(directory = source),
                values = mapOf("projectName" to "my_site", "framework" to "vue"),
                factory = null,
                log = {}
            )
        }

        assertThat(result.created_files).isEqualTo(2)
        assertThat(File(project, "README_my_site.txt").readText()).isEqualTo("项目 my_site 框架 vue")
        assertThat(File(project, "src/vue.config").readText()).isEqualTo("name=my_site")
        assertThat(result.after_create_ok).isTrue()
    }

    @Test
    fun `应用名称当项目名时中文和空格都能建项目且占位符照常替换`() {
        val source = tmp.newFolder("source-app")
        File(source, "go.mod").writeText("module app\n\ngo 1.21\n")
        File(source, "README-{{projectName}}.txt").writeText("项目 {{projectName}} 应用 {{appName}}")
        val project = File(tmp.newFolder("projects"), "我的应用")
        val def = template(
            directory = source,
            fields = listOf(
                form_field_def("appName", "应用名称", "text", null, null, true, null, emptyList()),
                form_field_def("packageName", "包名", "text", null, null, false, null, emptyList()),
                form_field_def("icon", "应用图标", "image", "icon.png", null, false, null, emptyList())
            ),
            config = mapOf("app.app_name" to "{{appName}}", "app.package_name" to "{{packageName}}")
        ).copy(project_name_field = "appName")

        val values = project_template_engine.render_values("我的应用", def, mapOf("appName" to "我的应用"))
        val result = runBlocking {
            project_template_engine.create(project_dir = project, def = def, values = values, factory = null, log = {})
        }
        val config = project_manager.build_new_project_config_root(def, values, project_name = "我的应用", go_version = "")

        assertThat(template_form_rules.project_name_error("我的应用", def)).isNull()
        assertThat(template_form_rules.project_name_error("Todo List", def)).isNull()
        assertThat(template_form_rules.project_name_error("我的/应用", def)).isNotNull()
        assertThat(template_form_rules.project_name_error("我的应用", template())).isNotNull()
        assertThat(result.generation_ok).isTrue()
        assertThat(File(project, "README-我的应用.txt").readText()).isEqualTo("项目 我的应用 应用 我的应用")
        assertThat(File(project, "go.mod").readText()).startsWith("module app")
        assertThat(config.getAsJsonObject("app").get("app_name").asString).isEqualTo("我的应用")
        assertThat(config.getAsJsonObject("app").get("package_name").asString).matches("com\\.gs\\.app[0-9a-f]{5}")
    }

    @Test
    fun `binary files are copied unchanged`() {
        val source = tmp.newFolder("source")
        val binary = byteArrayOf(0, 1, 2, 0, 3, 4, 10)
        File(source, "logo.png").writeBytes(binary)
        val huge = StringBuilder()
        while (huge.length < 1024 * 1024 + 100) huge.append("{{projectName}} line\n")
        File(source, "huge.txt").writeText(huge.toString())
        val project = tmp.newFolder("project")

        val result = runBlocking {
            project_template_engine.create(
                project_dir = project, def = template(directory = source),
                values = mapOf("projectName" to "demo"), factory = null, log = {}
            )
        }

        assertThat(result.created_files).isEqualTo(2)
        assertThat(File(project, "logo.png").readBytes()).isEqualTo(binary)
        assertThat(File(project, "huge.txt").readText()).isEqualTo(huge.toString())
    }

    @Test
    fun `after_create failure reports reason and keeps project`() {
        val source = tmp.newFolder("source")
        File(source, "main.txt").writeText("hello")
        val project = tmp.newFolder("project")
        val executed = mutableListOf<Pair<String, String>>()

        val result = runBlocking {
            project_template_engine.create(
                project_dir = project,
                def = template(directory = source, after_create = listOf("go mod tidy", "go build ./...")),
                values = emptyMap(),
                factory = null,
                log = {},
                run_command = { command, working_dir, _ ->
                    executed.add(command to working_dir.name)
                    command == "go mod tidy"
                }
            )
        }

        assertThat(executed).isEqualTo(listOf("go mod tidy" to project.name, "go build ./..." to project.name))
        assertThat(result.after_create_ok).isFalse()
        assertThat(result.message).contains("go build ./...")
        assertThat(File(project, "main.txt").isFile).isTrue()
    }

    @Test
    fun `factory failure reports reason`() {
        val project = tmp.newFolder("project")
        val result = runBlocking {
            project_template_engine.create(
                project_dir = project,
                def = template(),
                values = emptyMap(),
                factory = { _, _ -> error("生成失败") },
                log = {}
            )
        }
        assertThat(result.created_files).isEqualTo(0)
        assertThat(result.after_create_ok).isFalse()
        assertThat(result.message).contains("生成失败")
    }

    @Test
    fun `validate_fields checks required pattern and select options`() {
        val def = template(
            fields = listOf(
                form_field_def("app_name", "名称", "text", null, null, true, "[a-z]+", emptyList()),
                form_field_def("framework", "框架", "select", null, null, false, null,
                    listOf(form_field_option("react", "React"), form_field_option("vue", "Vue"))),
                form_field_def("use_ts", "TS", "boolean", "false", null, false, null, emptyList())
            )
        )

        val errors = project_template_engine.validate_fields(
            def,
            mapOf("app_name" to "", "framework" to "svelte", "use_ts" to "true")
        )
        assertThat(errors.keys).containsExactly("app_name", "framework")

        val pattern_errors = project_template_engine.validate_fields(
            def,
            mapOf("app_name" to "1BAD", "framework" to "react", "use_ts" to "true")
        )
        assertThat(pattern_errors.keys).containsExactly("app_name")

        val boolean_errors = project_template_engine.validate_fields(
            def,
            mapOf("app_name" to "good", "framework" to "vue", "use_ts" to "maybe")
        )
        assertThat(boolean_errors.keys).containsExactly("use_ts")

        val ok = project_template_engine.validate_fields(
            def,
            mapOf("app_name" to "good", "framework" to "react", "use_ts" to "false")
        )
        assertThat(ok).isEmpty()
    }

    @Test
    fun `render_text leaves unknown placeholders intact`() {
        val rendered = project_template_engine.render_text("a {{projectName}} b {{unknown}} c", mapOf("projectName" to "x"))
        assertThat(rendered).isEqualTo("a x b {{unknown}} c")
    }

    @Test
    fun `invalid field pattern is ignored instead of crashing`() {
        val def = template(
            fields = listOf(
                form_field_def("name", "名称", "text", null, null, false, "[unclosed(", emptyList())
            )
        )
        val errors = project_template_engine.validate_fields(def, mapOf("name" to "任意值"))
        assertThat(errors).isEmpty()
    }

    @Test
    fun `valid field pattern still rejects bad values`() {
        val def = template(
            fields = listOf(
                form_field_def("name", "名称", "text", null, null, false, "[a-z]+", emptyList())
            )
        )
        assertThat(project_template_engine.validate_fields(def, mapOf("name" to "BAD")))
            .containsKey("name")
        assertThat(project_template_engine.validate_fields(def, mapOf("name" to "good"))).isEmpty()
    }

    @Test
    fun `non utf8 bytes without null are copied unchanged`() {
        val source = tmp.newFolder("source")
        val gbk_bytes = byteArrayOf(0xE9.toByte(), 0x41, 0xD6.toByte(), 0xD0.toByte(), 0x0A)
        File(source, "legacy.txt").writeBytes(gbk_bytes)
        val project = tmp.newFolder("project")

        val result = runBlocking {
            project_template_engine.create(
                project_dir = project, def = template(directory = source),
                values = mapOf("projectName" to "demo"), factory = null, log = {}
            )
        }

        assertThat(result.created_files).isEqualTo(1)
        assertThat(File(project, "legacy.txt").readBytes()).isEqualTo(gbk_bytes)
    }

    @Test
    fun `utf8 multibyte content is still rendered`() {
        val source = tmp.newFolder("source2")
        File(source, "note.md").writeText("你好 {{projectName}}")
        val project = tmp.newFolder("project2")

        runBlocking {
            project_template_engine.create(
                project_dir = project, def = template(directory = source),
                values = mapOf("projectName" to "站点"), factory = null, log = {}
            )
        }

        assertThat(File(project, "note.md").readText()).isEqualTo("你好 站点")
    }

    @Test
    fun `directory names with placeholders are rendered`() {
        val source = tmp.newFolder("source3")
        File(source, "{{projectName}}").mkdirs()
        File(source, "{{projectName}}/main.go").writeText("package {{projectName}}")
        File(source, "src/{{framework}}").mkdirs()
        File(source, "src/{{framework}}/keep.txt").writeText("x")
        val project = tmp.newFolder("project3")

        val result = runBlocking {
            project_template_engine.create(
                project_dir = project, def = template(directory = source),
                values = mapOf("projectName" to "my_app", "framework" to "vue"), factory = null, log = {}
            )
        }

        assertThat(result.created_files).isEqualTo(2)
        assertThat(File(project, "my_app/main.go").isFile).isTrue()
        assertThat(File(project, "src/vue/keep.txt").isFile).isTrue()
        assertThat(File(project, "{{projectName}}").exists()).isFalse()
    }

    @Test
    fun `field values escaping the project directory are rejected`() {
        val source = tmp.newFolder("source4")
        File(source, "{{framework}}.txt").writeText("x")
        val project = tmp.newFolder("project4")

        val result = runBlocking {
            project_template_engine.create(
                project_dir = project, def = template(directory = source),
                values = mapOf("framework" to "../../evil"), factory = null, log = {}
            )
        }

        assertThat(result.generation_ok).isFalse()
        assertThat(result.message).contains("越界")
        assertThat(File(project.parentFile, "evil.txt").exists()).isFalse()
        assertThat(File(project.parentFile.parentFile, "evil.txt").exists()).isFalse()
    }

    @Test
    fun `symbolic links are not followed`() {
        val source = tmp.newFolder("source5")
        val outside = tmp.newFolder("outside5")
        File(outside, "secret.txt").writeText("top secret")
        val linked = File(source, "link")
        java.nio.file.Files.createSymbolicLink(
            linked.toPath(),
            outside.toPath()
        )
        val project = tmp.newFolder("project5")

        val result = runBlocking {
            project_template_engine.create(
                project_dir = project, def = template(directory = source),
                values = emptyMap(), factory = null, log = {}
            )
        }

        assertThat(result.created_files).isEqualTo(0)
        assertThat(File(project, "link").exists()).isFalse()
        assertThat(File(project, "link/secret.txt").exists()).isFalse()
    }

    @Test
    fun `after_create command that hangs hits the timeout and fails`() {
        val previous_timeout = project_template_engine.after_create_timeout_millis
        project_template_engine.after_create_timeout_millis = 100
        try {
            val source = tmp.newFolder("source6")
            File(source, "main.txt").writeText("hello")
            val project = tmp.newFolder("project6")

            val result = runBlocking {
                project_template_engine.create(
                    project_dir = project,
                    def = template(directory = source, after_create = listOf("npm install")),
                    values = emptyMap(),
                    factory = null,
                    log = {},
                    run_command = { _, _, _ ->
                        kotlinx.coroutines.delay(5_000)
                        true
                    }
                )
            }

            assertThat(result.after_create_ok).isFalse()
            assertThat(result.message).contains("npm install")
            assertThat(File(project, "main.txt").isFile).isTrue()
        } finally {
            project_template_engine.after_create_timeout_millis = previous_timeout
        }
    }

    @Test
    fun `go mod is raised to the given toolchain version before after_create runs`() {
        val source = tmp.newFolder("source-go")
        File(source, "go.mod").writeText("module app\n\ngo 1.21\n")
        val project = tmp.newFolder("project-go")
        val logs = mutableListOf<String>()
        var version_when_tidying: String? = null

        val result = runBlocking {
            project_template_engine.create(
                project_dir = project,
                def = template(directory = source, after_create = listOf("go mod tidy")),
                values = emptyMap(),
                factory = null,
                log = { logs.add(it) },
                run_command = { _, dir, _ ->
                    version_when_tidying = go_directive_version(File(dir, "go.mod").readText())
                    true
                },
                go_version = "1.26.4"
            )
        }

        assertThat(result.after_create_ok).isTrue()
        assertThat(File(project, "go.mod").readText()).isEqualTo("module app\n\ngo 1.26\n")
        assertThat(version_when_tidying).isEqualTo("1.26")
        assertThat(logs).contains("go.mod 的 Go 版本按已装工具链调整为 1.26")
    }

    @Test
    fun `go mod stays as the template wrote it without a newer toolchain version`() {
        var attempt = 0
        fun created_with(go_version: String?): String {
            attempt++
            val source = tmp.newFolder("source-go-plain-$attempt")
            File(source, "go.mod").writeText("module app\n\ngo 1.21\n")
            val project = tmp.newFolder("project-go-plain-$attempt")
            val logs = mutableListOf<String>()
            val result = runBlocking {
                project_template_engine.create(
                    project_dir = project,
                    def = template(directory = source),
                    values = emptyMap(),
                    factory = null,
                    log = { logs.add(it) },
                    go_version = go_version
                )
            }
            assertThat(result.generation_ok).isTrue()
            assertThat(logs.none { it.contains("已装工具链") }).isTrue()
            return File(project, "go.mod").readText()
        }

        assertThat(created_with(null)).isEqualTo("module app\n\ngo 1.21\n")
        assertThat(created_with("")).isEqualTo("module app\n\ngo 1.21\n")
        assertThat(created_with("1.21.13")).isEqualTo("module app\n\ngo 1.21\n")
        assertThat(created_with("1.20")).isEqualTo("module app\n\ngo 1.21\n")
    }
}
