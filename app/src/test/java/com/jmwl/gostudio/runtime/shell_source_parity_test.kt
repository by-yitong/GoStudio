package com.jmwl.gostudio.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 运行用户 App 的代码有两份拷贝：app 里的那份给预览和「就地运行」用，打包壳（shell 模块）里的那份
 * 随打包出去的 APK 走。这里守住两件事，免得改了一处忘了另一处：
 * - theme_runtime：除 package 行外必须完全一致（文件头注释里写的规矩）；
 * - runtime_layout_loader：控件注册表（元素名 → 创建的类）两边必须一致，预览专用的部分除外。
 */
class shell_source_parity_test {

    private val app_runtime = File("src/main/kotlin/com/jmwl/gostudio/runtime")
    private val shell_runtime = File("../shell/src/main/kotlin/com/jmwl/gostudio/shell")

    @Test
    fun `theme_runtime is the same on both sides except the package line`() {
        val app = read(app_runtime.resolve("theme_runtime.kt"))
        val shell = read(shell_runtime.resolve("theme_runtime.kt"))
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

        // Material 库里没有对应版本的仍是系统控件
        assertThat(registry["ToggleButton"]).isEqualTo("ToggleButton")
        assertThat(registry["SeekBar"]).isEqualTo("SeekBar")
        assertThat(registry["Spinner"]).isEqualTo("Spinner")
    }

    /** 取控件注册表：元素名 → 创建的类。只看 view_factories 那一段，预览占位的映射不算。 */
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
