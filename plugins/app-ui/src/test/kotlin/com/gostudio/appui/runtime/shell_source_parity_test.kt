package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class shell_source_parity_test {
    private val app_runtime = File("src/main/kotlin/com/gostudio/appui/runtime")
    private val shell_runtime = File("../../shell/src/main/kotlin/com/jmwl/gostudio/shell")

    @Test
    fun `theme_runtime is the same on both sides except the package line`() {
        val app = read(app_runtime.resolve("theme_runtime.kt"))
        val shell = read(shell_runtime.resolve("theme_runtime.kt"))
        assertThat(without_package(app)).isEqualTo(without_package(shell))
    }

    @Test
    fun `web view setup is the same on both sides except the package line`() {
        val app = read(app_runtime.resolve("runtime_web_view.kt"))
        val shell = read(shell_runtime.resolve("runtime_web_view.kt"))
        assertThat(without_package(app)).isEqualTo(without_package(shell))
    }

    @Test
    fun `widget registry maps every element name to the same class on both sides`() {
        val app = registry(app_runtime.resolve("runtime_layout_loader.kt"))
        val shell = registry(shell_runtime.resolve("runtime_layout_loader.kt"))
        assertThat(app).isNotEmpty()
        assertThat(app).isEqualTo(shell)
    }

    @Test
    fun `widget registry uses the Material 3 versions where the library has them`() {
        val registry = registry(app_runtime.resolve("runtime_layout_loader.kt"))

        assertThat(registry["TextView"]).isEqualTo("MaterialTextView")
        assertThat(registry["Button"]).isEqualTo("MaterialButton")
        assertThat(registry["EditText"]).isEqualTo("TextInputEditText")
        assertThat(registry["AutoCompleteTextView"]).isEqualTo("MaterialAutoCompleteTextView")
        assertThat(registry["CheckBox"]).isEqualTo("MaterialCheckBox")
        assertThat(registry["RadioButton"]).isEqualTo("MaterialRadioButton")
        assertThat(registry["Switch"]).isEqualTo("MaterialSwitch")
        assertThat(registry["ProgressBar"]).isEqualTo("CircularProgressIndicator")

        assertThat(registry["ToggleButton"]).isEqualTo("ToggleButton")
        assertThat(registry["SeekBar"]).isEqualTo("SeekBar")
        assertThat(registry["Spinner"]).isEqualTo("Spinner")
    }

    private fun registry(file: File): Map<String, String> {
        val text = read(file)
        val start = text.indexOf("private val view_factories")
        val end = text.indexOf("\n    )", start)
        check(start >= 0 && end > start) { "没找到控件注册表: $file" }
        return Regex(""""([A-Za-z]+)" to \{ ([A-Za-z_]+)\(it\) \}""")
            .findAll(text.substring(start, end))
            .associate { it.groupValues[1] to it.groupValues[2] }
    }

    private fun read(file: File): String {
        assumeTrue("找不到源文件（要在 app 模块目录下跑）: $file", file.isFile)
        return file.readText()
    }

    private fun without_package(text: String): String = text.lineSequence().filterNot { it.startsWith("package ") }.joinToString("\n")
}
