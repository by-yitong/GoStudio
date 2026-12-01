package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import com.jmwl.gostudio.pluginruntime.project_template_def
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class project_config_merge_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun template(
        config: Map<String, String>,
        after_create: List<String> = emptyList()
    ) = project_template_def(
        owner = "plug", id = "demo", title = "Demo", icon = "", description = "",
        fields = emptyList(), directory = null, after_create = after_create, config = config
    )

    private fun root_json(root: com.google.gson.JsonObject) =
        JsonParser.parseString(root.toString()).asJsonObject

    @Test
    fun `template config dotted keys beyond app section are written into project config`() {
        val root = project_manager.build_new_project_config_root(
            template = template(
                config = mapOf(
                    "app.app_name" to "我的应用",
                    "app.package_name" to "",
                    "demo.framework" to "vue",
                    "tool.server.port" to "8080"
                )
            ),
            values = mapOf("projectName" to "my_site"),
            project_name = "my_site",
            go_version = "1.21"
        )

        assertThat(root_json(root).get("demo").asJsonObject.get("framework").asString).isEqualTo("vue")
        assertThat(root_json(root).get("tool").asJsonObject.get("server").asJsonObject.get("port").asString)
            .isEqualTo("8080")
        assertThat(root_json(root).get("app").asJsonObject.get("app_name").asString).isEqualTo("我的应用")
        assertThat(root_json(root).get("app").asJsonObject.get("package_name").asString).isEqualTo("com.gs.my_site")
        assertThat(root_json(root).get("template").asString).isEqualTo("demo")
        assertThat(root_json(root).get("name").asString).isEqualTo("my_site")
    }

    @Test
    fun `saving ide config keeps template and plugin keys`() {
        val root = project_manager.build_new_project_config_root(
            template = template(config = mapOf("demo.framework" to "vue", "keep.note" to "别删我")),
            values = emptyMap(),
            project_name = "my_site",
            go_version = "1.21"
        )

        project_manager.overwrite_ide_config(
            root,
            project_ide_config(
                go_version = "1.22",
                build = project_build_config(goos = "android", goarch = "arm64")
            )
        )

        val merged = root_json(root)
        assertThat(merged.get("demo").asJsonObject.get("framework").asString).isEqualTo("vue")
        assertThat(merged.get("keep").asJsonObject.get("note").asString).isEqualTo("别删我")
        assertThat(merged.get("go_version").asString).isEqualTo("1.22")
        assertThat(merged.get("build").asJsonObject.get("goos").asString).isEqualTo("android")
        assertThat(merged.get("template").asString).isEqualTo("demo")
        assertThat(merged.get("created").asLong).isGreaterThan(0)
    }

    @Test
    fun `save_project_ide_config preserves plugin keys on disk`() {
        val project = tmp.newFolder("proj")
        val config_file = File(File(project, ".gostudio"), ".gostudio-project.json")
        config_file.parentFile?.mkdirs()
        config_file.writeText(
            """
            {
              "name": "proj",
              "template": "demo",
              "go_version": "1.21",
              "created": 123,
              "demo": {"framework": "vue"},
              "keep": {"note": "别删我"}
            }
            """.trimIndent()
        )

        val result = project_manager.save_project_ide_config(
            project.absolutePath,
            project_ide_config(go_version = "1.22")
        )

        assertThat(result.isSuccess).isTrue()
        val saved = JsonParser.parseString(config_file.readText()).asJsonObject
        assertThat(saved.get("demo").asJsonObject.get("framework").asString).isEqualTo("vue")
        assertThat(saved.get("keep").asJsonObject.get("note").asString).isEqualTo("别删我")
        assertThat(saved.get("go_version").asString).isEqualTo("1.22")
        assertThat(saved.get("build").asJsonObject.get("goos").asString).isEqualTo("linux")
        assertThat(saved.get("template").asString).isEqualTo("demo")
        assertThat(saved.get("name").asString).isEqualTo("proj")
        assertThat(File(project, ".gostudio").listFiles()?.none { it.name.endsWith(".tmp") }).isTrue()
    }

    @Test
    fun `save_project_ide_config fails on corrupt config`() {
        val project = tmp.newFolder("broken")
        val config_file = File(File(project, ".gostudio"), ".gostudio-project.json")
        config_file.parentFile?.mkdirs()
        config_file.writeText("{ 不是 json")

        val result = project_manager.save_project_ide_config(
            project.absolutePath,
            project_ide_config()
        )

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
        assertThat(config_file.readText()).contains("不是 json")
    }

    @Test
    fun `ide config round trip normalizes version code`() {
        val root = project_manager.build_new_project_config_root(
            template = template(config = mapOf("app.version_code" to "7")),
            values = emptyMap(),
            project_name = "my_site",
            go_version = ""
        )
        assertThat(root_json(root).get("app").asJsonObject.get("version_code").asInt).isEqualTo(7)

        project_manager.overwrite_ide_config(
            root,
            project_ide_config(app = project_app_config(version_code = -5))
        )

        val merged = root_json(root)
        assertThat(merged.get("app").asJsonObject.get("version_code").asInt).isEqualTo(1)
    }

    @Test
    fun `permissions round trip and configs without them get the shell defaults`() {
        val project = tmp.newFolder("perms")
        val config_file = File(File(project, ".gostudio"), ".gostudio-project.json")
        config_file.parentFile?.mkdirs()
        config_file.writeText(
            """
            {"name": "perms", "template": "app-ui", "go_version": "1.22", "created": 1, "app": {"app_name": "权限应用"}}
            """.trimIndent()
        )

        val old = project_manager.read_project_ide_config(project.absolutePath)
        assertThat(old.app.permissions).containsExactlyElementsIn(app_permissions.default_permissions)

        val picked = old.copy(
            app = old.app.copy(
                permissions = listOf("android.permission.CAMERA", "带空格 的权限", "android.permission.CAMERA")
            )
        )
        assertThat(project_manager.save_project_ide_config(project.absolutePath, picked).isSuccess).isTrue()
        val saved = JsonParser.parseString(config_file.readText()).asJsonObject.get("app").asJsonObject
        assertThat(saved.getAsJsonArray("permissions").map { it.asString })
            .containsExactly("android.permission.CAMERA")
        assertThat(project_manager.read_project_ide_config(project.absolutePath).app.permissions)
            .containsExactly("android.permission.CAMERA")

        val cleared = old.copy(app = old.app.copy(permissions = emptyList()))
        assertThat(project_manager.save_project_ide_config(project.absolutePath, cleared).isSuccess).isTrue()
        assertThat(project_manager.read_project_ide_config(project.absolutePath).app.permissions).isEmpty()
    }

    @Test
    fun `ide config reports the go version that go dot mod holds right now`() {
        val project = tmp.newFolder("goversion")
        File(project, "go.mod").writeText("module goversion\n\ngo 1.26\n")
        val config_file = File(File(project, ".gostudio"), ".gostudio-project.json")
        config_file.parentFile?.mkdirs()
        config_file.writeText(
            """
            {"name": "goversion", "template": "app-ui", "go_version": "1.21", "created": 1}
            """.trimIndent()
        )

        assertThat(project_manager.read_project_ide_config(project.absolutePath).go_version).isEqualTo("1.26")

        File(project, "go.mod").writeText("module goversion\n\ngo 1.25\n")
        assertThat(project_manager.read_project_ide_config(project.absolutePath).go_version).isEqualTo("1.25")

        File(project, "go.mod").writeText("module goversion\n")
        assertThat(project_manager.read_project_ide_config(project.absolutePath).go_version).isEqualTo("1.21")
    }

    @Test
    fun `engine reports generation failure separately from after_create failure`() {        val project = tmp.newFolder("proj")
        val failed = runBlocking {
            project_template_engine.create(
                project_dir = project,
                def = template(config = emptyMap()),
                values = emptyMap(),
                factory = { _, _ -> error("boom") },
                log = {}
            )
        }
        assertThat(failed.generation_ok).isFalse()
        assertThat(failed.after_create_ok).isFalse()

        val project2 = tmp.newFolder("proj2")
        val after_create_failed = runBlocking {
            project_template_engine.create(
                project_dir = project2,
                def = template(config = emptyMap(), after_create = listOf("go build")),
                values = emptyMap(),
                factory = { dir, _ -> File(dir, "main.go").writeText("package main") },
                log = {},
                run_command = { _, _, _ -> false }
            )
        }
        assertThat(after_create_failed.generation_ok).isTrue()
        assertThat(after_create_failed.after_create_ok).isFalse()
    }

    @Test
    fun `project icon resolves from app icon_path without template special case`() {
        val project = tmp.newFolder("iconproj")
        File(project, "go.mod").writeText("module iconproj\n\ngo 1.21\n")
        File(project, "icon.png").writeBytes(byteArrayOf(1, 2, 3))
        val config_file = File(File(project, ".gostudio"), ".gostudio-project.json")
        config_file.parentFile?.mkdirs()
        config_file.writeText(
            """
            {"name": "iconproj", "template": "demo", "go_version": "1.21", "created": 1,
             "app": {"app_name": "图标应用", "icon_path": "icon.png"}}
            """.trimIndent()
        )

        val info = project_manager.get_project_info(project.absolutePath)

        assertThat(info).isNotNull()
        assertThat(info!!.app_icon_path).isEqualTo(File(project, "icon.png").absolutePath)
    }
}
