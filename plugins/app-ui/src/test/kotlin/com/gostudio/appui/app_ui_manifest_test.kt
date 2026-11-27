package com.gostudio.appui

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.pluginruntime.plugin_manifest_parser
import com.jmwl.gostudio.pluginruntime.plugin_manifest_validator
import org.junit.Test
import java.io.File

class app_ui_manifest_test {

    private fun module_file(relative: String): File {
        val local = File(relative)
        check(local.isFile || local.isDirectory) { "测试工作目录不是模块根目录,找不到 $relative" }
        return local
    }

    private fun manifest_text(): String = module_file("plugin/manifest.json").readText()

    private fun manifest() = plugin_manifest_parser.parse(manifest_text())

    private val builtin_template_ids = setOf("hello", "http-request", "http", "cli", "webapi", "database", "gin", "gorm", "imported")

    @Test
    fun `manifest parses and passes the runtime validator`() {
        val parsed = manifest()
        assertThat(parsed.id).isEqualTo("com.gostudio.appui")
        assertThat(parsed.entry).isEqualTo("com.gostudio.appui.app_ui_plugin")

        val template_ids = parsed.project_templates.map { it.id }.toSet() + builtin_template_ids
        val errors = plugin_manifest_validator.validate(parsed, template_ids)
        assertThat(errors).isEmpty()
    }

    @Test
    fun `api level does not exceed the host contract`() {
        val parsed = manifest()
        assertThat(parsed.api).isNotNull()
        assertThat(parsed.api!!).isAtMost(PluginApi.LEVEL)
    }

    @Test
    fun `views contain runtime and designer in screen containers`() {
        val parsed = manifest()
        val views = parsed.views.associateBy { it.id }
        assertThat(views.keys).containsAtLeast("runtime", "designer")
        assertThat(views["runtime"]!!.container).isEqualTo("screen")
        assertThat(views["designer"]!!.container).isEqualTo("screen")
    }

    @Test
    fun `runtime view has empty title so the host hides the top bar`() {
        val views = manifest().views.associateBy { it.id }
        assertThat(views["runtime"]!!.title).isEmpty()
        assertThat(views["designer"]!!.title).isNotEmpty()
    }

    @Test
    fun `project kind wires the four actions`() {
        val parsed = manifest()
        val kind = parsed.project_kinds.single()
        assertThat(kind.id).isEqualTo("app-ui-project")
        assertThat(kind.template).isEqualTo("app-ui")
        assertThat(kind.actions).containsExactlyEntriesIn(
            mapOf("run" to "run", "build" to "build", "pack" to "pack", "design" to "design")
        )
        val command_ids = parsed.commands.map { it.id }.toSet()
        assertThat(command_ids).containsAtLeastElementsIn(kind.actions.values)
    }

    @Test
    fun `menus only reference declared commands`() {
        val parsed = manifest()
        val command_ids = parsed.commands.map { it.id }.toSet()
        for (menu in parsed.menus) {
            assertThat(menu.command).isIn(command_ids)
        }
        assertThat(parsed.menus.map { it.location }).containsAtLeast("editor.toolbar", "editor.more")
    }

    @Test
    fun `template directory carries the full app-ui template`() {
        val parsed = manifest()
        val directory = parsed.project_templates.single().directory.orEmpty()
        assertThat(directory).isEqualTo("assets/template")
        val relative = directory.removePrefix("assets/")
        val template_root = module_file("plugin-assets/$relative")
        assertThat(File(template_root, "main.go").isFile).isTrue()
        assertThat(File(template_root, "layout.xml").isFile).isTrue()
        assertThat(File(template_root, "floats/note.xml").isFile).isTrue()
        val go_mod = File(template_root, "go.mod").readText()
        assertThat(go_mod).contains("{{projectName}}")
        assertThat(go_mod).contains("replace gostudio/appsdk => ./gostudio")
        assertThat(File(template_root, "gostudio/gostudio.go").isFile).isTrue()
        assertThat(File(template_root, "gostudio/sdk_version.txt").isFile).isTrue()
    }

    @Test
    fun `apkpack assets are present and sysroot sha256 matches`() {
        val parsed = manifest()
        val sysroot = parsed.toolchains.first { it.id == "ndk-sysroot" }
        val install = sysroot.install as com.jmwl.gostudio.pluginruntime.toolchain_recipe.archive
        assertThat(install.asset).isEqualTo("assets/apkpack/ndk-sysroot.tar.gz")
        assertThat(install.target).isEqualTo("/home/gostudio/.ndk-sysroot")
        val asset = module_file("plugin-assets/apkpack/ndk-sysroot.tar.gz")
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(asset.readBytes())
            .joinToString("") { "%02x".format(it) }
        assertThat(install.sha256).isEqualTo(digest)

        assertThat(module_file("plugin-assets/apkpack/shell-template.apk").isFile).isTrue()
        assertThat(module_file("plugin-assets/apkpack/pack.crt").isFile).isTrue()
        assertThat(module_file("plugin-assets/apkpack/pack.key").isFile).isTrue()
    }

    @Test
    fun `zig toolchain uses the apk recipe`() {
        val parsed = manifest()
        val zig = parsed.toolchains.first { it.id == "zig" }
        val install = zig.install as com.jmwl.gostudio.pluginruntime.toolchain_recipe.apk
        assertThat(install.packages).contains("zig")
    }

    @Test
    fun `pack auto install setting is a plugin-scoped boolean defaulting to true`() {
        val setting = manifest().configurations.single { it.key == SETTING_PACK_AUTO_INSTALL }
        assertThat(setting.type).isEqualTo("boolean")
        assertThat(setting.scope).isEqualTo("plugin")
        assertThat(setting.default).isEqualTo(true)
    }
}
