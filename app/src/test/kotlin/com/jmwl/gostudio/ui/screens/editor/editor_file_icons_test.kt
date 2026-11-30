package com.jmwl.gostudio.ui.screens.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class editor_file_icons_test {

    @Test
    fun `a file picks its icon by extension and special files by name`() {
        assertThat(file_icon_key("main.go", dark = true)).isEqualTo("go")
        assertThat(file_icon_key("go.mod", dark = true)).isEqualTo("go_package")
        assertThat(file_icon_key("go.work", dark = true)).isEqualTo("go_work")
        assertThat(file_icon_key("go.sum", dark = true)).isEqualTo("go")
        assertThat(file_icon_key("layout.XML", dark = true)).isEqualTo("xml")
        assertThat(file_icon_key("notes.md", dark = true)).isEqualTo("markdown")
        assertThat(file_icon_key("logo.png", dark = true)).isEqualTo("image")
        assertThat(file_icon_key("vector.svg", dark = true)).isEqualTo("svg")
        assertThat(file_icon_key(".gitignore", dark = true)).isEqualTo("git")
        assertThat(file_icon_key(".env.production", dark = true)).isEqualTo("dotenv")
        assertThat(file_icon_key(".editorconfig", dark = true)).isEqualTo("editorconfig")
        assertThat(file_icon_key(".bashrc", dark = true)).isEqualTo("config")
        assertThat(file_icon_key("Dockerfile", dark = true)).isEqualTo("docker")
        assertThat(file_icon_key("LICENSE", dark = true)).isEqualTo("license")
        assertThat(file_icon_key("CMakeLists.txt", dark = true)).isEqualTo("cmake")
        assertThat(file_icon_key("Makefile", dark = true)).isEqualTo("text")
        assertThat(file_icon_key("signing.jks", dark = true)).isEqualTo("key")
        assertThat(file_icon_key("lib.so", dark = true)).isEqualTo("binary")
        assertThat(file_icon_key("README", dark = true)).isEqualTo("text")
        assertThat(file_icon_key("noext", dark = true)).isEqualTo("default_file")
        assertThat(file_icon_key("weird.unknownext", dark = true)).isEqualTo("default_file")
    }

    @Test
    fun `pale icons switch to their light-theme variants on a light background`() {
        assertThat(file_icon_key("app.js", dark = true)).isEqualTo("js")
        assertThat(file_icon_key("app.js", dark = false)).isEqualTo("light_js")
        assertThat(file_icon_key("data.json", dark = false)).isEqualTo("light_json")
        assertThat(file_icon_key("conf.yaml", dark = false)).isEqualTo("light_yaml")
        assertThat(file_icon_key("x.toml", dark = false)).isEqualTo("light_toml")
        assertThat(file_icon_key("x.ini", dark = false)).isEqualTo("light_ini")
        assertThat(file_icon_key("build.gradle", dark = false)).isEqualTo("light_gradle")
        assertThat(file_icon_key("Cargo.lock.rs", dark = false)).isEqualTo("light_rust")
        assertThat(file_icon_key("main.go", dark = false)).isEqualTo("go")
        assertThat(file_icon_key("page.html", dark = false)).isEqualTo("html")
    }

    @Test
    fun `folders get an icon for what they usually hold`() {
        assertThat(folder_icon_key("src")).isEqualTo("folder_type_src")
        assertThat(folder_icon_key("Images")).isEqualTo("folder_type_images")
        assertThat(folder_icon_key("assets")).isEqualTo("folder_type_images")
        assertThat(folder_icon_key("test")).isEqualTo("folder_type_test")
        assertThat(folder_icon_key(".git")).isEqualTo("folder_type_git")
        assertThat(folder_icon_key("android")).isEqualTo("folder_type_android")
        assertThat(folder_icon_key("gostudio")).isEqualTo("folder")
        assertThat(folder_icon_key("bin")).isEqualTo("folder")
    }

    @Test
    fun `every kind has its own drawable`() {
        val keys = file_icon_kinds + pale_variants() + "default_file"
        val ids = keys.associateWith { file_icon_res(it) }

        assertThat(ids.values.all { it != 0 }).isTrue()
        assertThat(ids.values.toSet()).hasSize(keys.size)
        assertThat(ids["default_file"]).isNotEqualTo(0)

        val folders = folder_icon_kinds
        val folder_ids = folders.flatMap { listOf(folder_icon_res(it, true), folder_icon_res(it, false)) }
        assertThat(folder_ids.all { it != 0 }).isTrue()
        assertThat(folder_ids.toSet()).hasSize(folders.size * 2)
        assertThat(folder_ids).containsNoneIn(ids.values)
    }

    private fun pale_variants() = listOf(
        "light_js", "light_json", "light_yaml", "light_toml", "light_ini", "light_gradle", "light_db", "light_config", "light_rust"
    )
}
