package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ProjectHandle
import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_workspace_service_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val plugin_id = "com.example.demo"

    private fun service(): plugin_workspace_service = plugin_workspace_service(plugin_id)

    private fun project(): ProjectHandle {
        val root = tmp.newFolder("proj")
        File(File(root, ".gostudio"), ".gostudio-project.json").let { config ->
            config.parentFile?.mkdirs()
            config.writeText("""{"app": {"app_name": "GoApp", "package": "com.demo"}, "keep": {"note": "别删我"}}""")
        }
        return ProjectHandle(root, "proj", null)
    }

    @Test
    fun `readFile 写入后可读回`() {
        val workspace = service()
        val project = project()
        assertThat(workspace.writeFile(project, "src/main.txt", "你好")).isTrue()
        assertThat(workspace.readFile(project, "src/main.txt")).isEqualTo("你好")
    }

    @Test
    fun `不存在或读取失败的文件返回 null`() {
        val workspace = service()
        assertThat(workspace.readFile(project(), "missing.txt")).isNull()
    }

    @Test
    fun `读写 list 都拒绝越出项目根`() {
        val workspace = service()
        val project = project()
        assertThat(workspace.writeFile(project, "../evil.txt", "x")).isFalse()
        assertThat(workspace.readFile(project, "../evil.txt")).isNull()
        assertThat(workspace.readFile(project, "a/../../evil.txt")).isNull()
        assertThat(workspace.list(project, "..")).isEmpty()
        assertThat(workspace.list(project, "sub/..")).isNotEmpty()
        val outside = File(project.root.parentFile, "evil.txt")
        assertThat(outside.exists()).isFalse()
    }

    @Test
    fun `list 返回项目根内的条目`() {
        val workspace = service()
        val project = project()
        workspace.writeFile(project, "a.txt", "1")
        workspace.writeFile(project, "dir/b.txt", "2")
        val entries = workspace.list(project, "")
        assertThat(entries.map { it.name }).containsExactly(".gostudio", "a.txt", "dir")
        val dir_entry = entries.first { it.name == "dir" }
        assertThat(dir_entry.isDirectory).isTrue()
        assertThat(dir_entry.relativePath).isEqualTo("dir")
        val nested = workspace.list(project, "dir")
        assertThat(nested.single().relativePath).isEqualTo("dir/b.txt")
    }

    @Test
    fun `projectFile 位于项目 gostudio 插件目录`() {
        val project = project()
        val file = service().projectFile(project, "cache.json")
        val expected = File(File(File(project.root, ".gostudio"), "plugins"), "$plugin_id/cache.json")
        assertThat(file.absolutePath).isEqualTo(expected.absolutePath)
        assertThat(file.parentFile).isNotNull()
        assertThat(file.parentFile!!.exists()).isTrue()
        assertThrows(IllegalArgumentException::class.java) { service().projectFile(project, "../x") }
        assertThrows(IllegalArgumentException::class.java) { service().projectFile(project, "a/b") }
    }

    @Test
    fun `config 按点路径读取已有配置`() {
        val workspace = service()
        val project = project()
        val config = workspace.config(project)
        assertThat(config.get("app.app_name")).isEqualTo("GoApp")
        assertThat(config.get("app")).isEqualTo(mapOf("app_name" to "GoApp", "package" to "com.demo"))
        assertThat(config.get("missing.key")).isNull()
    }

    @Test
    fun `config 里的数组和对象读成普通 List 和 Map 设值时也照原样写回`() {
        val workspace = service()
        val project = project()
        val config = workspace.config(project)

        config.set("app.permissions", listOf("android.permission.CAMERA", "android.permission.INTERNET"))
        config.set("app.owner", mapOf("name" to "小明", "flags" to listOf(1L, 2L)))
        config.set("keep.note", null)

        assertThat(config.get("app.permissions"))
            .isEqualTo(listOf("android.permission.CAMERA", "android.permission.INTERNET"))
        assertThat(config.get("app.owner")).isEqualTo(mapOf("name" to "小明", "flags" to listOf(1L, 2L)))
        assertThat(config.get("keep.note")).isNull()
        val raw = com.google.gson.JsonParser.parseString(
            File(File(project.root, ".gostudio"), ".gostudio-project.json").readText()
        ).asJsonObject
        val app = raw.getAsJsonObject("app")
        assertThat(app.getAsJsonArray("permissions").map { it.asString })
            .containsExactly("android.permission.CAMERA", "android.permission.INTERNET")
        assertThat(app.getAsJsonObject("owner").get("name").asString).isEqualTo("小明")
        assertThat(app.getAsJsonObject("owner").getAsJsonArray("flags").map { it.asInt }).containsExactly(1, 2)
        assertThat(raw.getAsJsonObject("keep").has("note")).isFalse()
    }

    @Test
    fun `config 设值只改动目标路径并保留未知字段`() {
        val workspace = service()
        val project = project()
        val config = workspace.config(project)
        config.set("app.app_name", "改名了")
        config.set("app.version", 2)
        config.set("new.root", true)
        assertThat(config.get("app.app_name")).isEqualTo("改名了")
        assertThat(config.get("app.version")).isEqualTo(2L)
        assertThat(config.get("new.root")).isEqualTo(true)
        assertThat(config.save()).isTrue()

        val raw = File(File(project.root, ".gostudio"), ".gostudio-project.json").readText()
        val root = com.google.gson.JsonParser.parseString(raw).asJsonObject
        assertThat(root.getAsJsonObject("app").get("package").asString).isEqualTo("com.demo")
        assertThat(root.getAsJsonObject("keep").get("note").asString).isEqualTo("别删我")
        assertThat(root.getAsJsonObject("app").get("version").asDouble).isEqualTo(2.0)
        assertThat(root.getAsJsonObject("new").get("root").asBoolean).isTrue()
    }

    @Test
    fun `writeFile 目标是已存在目录时返回 false 且目录不被删`() {
        val workspace = service()
        val project = project()
        val dir = File(project.root, "subdir").apply { mkdirs() }
        assertThat(workspace.writeFile(project, "subdir", "内容")).isFalse()
        assertThat(dir.isDirectory).isTrue()
        assertThat(dir.exists()).isTrue()
    }

    @Test
    fun `符号链接指向项目外时读写被拒`() {
        val workspace = service()
        val project = project()
        val outside = tmp.newFolder("outside")
        val outside_file = File(outside, "secret.txt").apply { writeText("机密") }
        val link = File(project.root, "link.txt")
        try {
            java.nio.file.Files.createSymbolicLink(link.toPath(), outside_file.toPath())
        } catch (_: UnsupportedOperationException) {
            return
        } catch (_: java.io.IOException) {
            return
        }
        assertThat(workspace.readFile(project, "link.txt")).isNull()
        assertThat(workspace.writeFile(project, "link.txt", "覆盖")).isFalse()
        assertThat(outside_file.readText()).isEqualTo("机密")
    }

    @Test
    fun `项目配置损坏时 set 与 save 拒绝且文件保持原样`() {
        val workspace = service()
        val project = project()
        val config_file = File(File(project.root, ".gostudio"), ".gostudio-project.json")
        val broken = "{ 损坏的配置"
        config_file.writeText(broken)
        val config = workspace.config(project)
        assertThrows(IllegalStateException::class.java) { config.set("app.app_name", "x") }
        assertThrows(IllegalStateException::class.java) { config.save() }
        assertThat(config_file.readText()).isEqualTo(broken)
        assertThat(config.get("app.app_name")).isNull()
    }

    @Test
    fun `项目配置整数值读取为 Long`() {
        val workspace = service()
        val project = project()
        val config = workspace.config(project)
        config.set("app.parallel", 4)
        assertThat(config.get("app.parallel")).isInstanceOf(Long::class.java)
        assertThat(config.get("app.parallel")).isEqualTo(4L)
        config.set("app.ratio", 0.5)
        assertThat(config.get("app.ratio")).isEqualTo(0.5)
    }

    @Test
    fun `currentProject 取自 editor_project_holder`() {
        val workspace = service()
        val project = project()
        val previous = editor_project_holder.current
        try {
            assertThat(workspace.currentProject).isNull()
            editor_project_holder.current = project
            assertThat(workspace.currentProject).isSameInstanceAs(project)
        } finally {
            editor_project_holder.current = previous
        }
    }
}
