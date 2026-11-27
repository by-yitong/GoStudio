package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.form_field_def
import com.jmwl.gostudio.pluginruntime.form_field_option
import com.jmwl.gostudio.pluginruntime.project_template_def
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
}
