package com.jmwl.gostudio

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class regex_literal_syntax_test {

    private val single_quoted_literal = Regex("""Regex\("((?:[^"\\]|\\.)*)"(?:\s*[,)])""")
    private val triple_quote = "\"\"\""
    private val triple_quoted_literal = Regex("Regex\\($triple_quote((?:(?!$triple_quote).)+)$triple_quote(?:\\s*[,)])", RegexOption.DOT_MATCHES_ALL)
    private val quantifier = Regex("""\{(\d+)?(,(\d+)?)?\}""")

    @Test
    fun `检测函数能认出未转义的花括号`() {
        assertThat(has_unescaped_brace("""\{\{([A-Za-z0-9_]+)}}""")).isTrue()
        assertThat(has_unescaped_brace("""\d+{""")).isTrue()
        assertThat(has_unescaped_brace("""\{\{([A-Za-z0-9_]+)\}\}""")).isFalse()
        assertThat(has_unescaped_brace("""\{""")).isFalse()
        assertThat(has_unescaped_brace("""^(`{3,})([^`]*)$""")).isFalse()
        assertThat(has_unescaped_brace("""^[0-9a-f]{40}(?:[0-9a-f]{24})?\u001f""")).isFalse()
        assertThat(has_unescaped_brace("""rgba?\(\s*(\d{1,3}%?)\s*(?:,|\s)""")).isFalse()
        assertThat(has_unescaped_brace("\n{2,}")).isFalse()
    }

    @Test
    fun `普通字符串里的转义会先还原成运行时的正则文本`() {
        assertThat(decode_kotlin_escapes("""\\{\\{([A-Za-z0-9_]+)\\}\\}""")).isEqualTo("""\{\{([A-Za-z0-9_]+)\}\}""")
        assertThat(decode_kotlin_escapes("""\n\t\"x\"""")).isEqualTo("\n\t\"x\"")
        assertThat(has_unescaped_brace(decode_kotlin_escapes("""\\{\\{([A-Za-z0-9_]+)\\}\\}"""))).isFalse()
    }

    @Test
    fun `源码里的正则字面量没有未转义的花括号`() {
        val root = repository_root()
        val source_roots = mutableListOf("app/src/main/kotlin", "plugins/app-ui/src/main/kotlin")
        File(root, "modules").listFiles()?.filter { it.isDirectory }.orEmpty().forEach { source_roots += "modules/${it.name}/src/main" }
        val offenders = mutableListOf<String>()
        for (relative in source_roots) {
            val dir = File(root, relative)
            if (!dir.isDirectory) continue
            dir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" && "/build/" !in it.path }
                .forEach { file -> collect_offenders(file.readText(), offenders, file.path) }
        }
        assertThat(offenders).isEmpty()
    }

    private fun collect_offenders(source: String, offenders: MutableList<String>, path: String) {
        val found = single_quoted_literal.findAll(source).map { it to decode_kotlin_escapes(it.groupValues[1]) } +
            triple_quoted_literal.findAll(source).map { it to it.groupValues[1] }
        for ((match, pattern) in found) {
            if (has_unescaped_brace(pattern)) {
                val line = source.substring(0, match.range.first).count { it == '\n' } + 1
                offenders += "$path:$line  $pattern"
            }
        }
    }

    private fun decode_kotlin_escapes(literal: String): String {
        val out = StringBuilder()
        var index = 0
        while (index < literal.length) {
            val ch = literal[index]
            if (ch != '\\' || index == literal.length - 1) {
                out.append(ch)
                index++
                continue
            }
            val next = literal[index + 1]
            when (next) {
                'u' -> {
                    out.append(literal.substring(index + 2, index + 6).toInt(16).toChar())
                    index += 6
                }
                'n' -> {
                    out.append('\n')
                    index += 2
                }
                't' -> {
                    out.append('\t')
                    index += 2
                }
                'r' -> {
                    out.append('\r')
                    index += 2
                }
                else -> {
                    out.append(next)
                    index += 2
                }
            }
        }
        return out.toString()
    }

    private fun has_unescaped_brace(pattern: String): Boolean {
        var escaped = false
        for (ch in quantifier.replace(pattern, "")) {
            if (escaped) {
                escaped = false
                continue
            }
            when (ch) {
                '\\' -> escaped = true
                '{', '}' -> return true
            }
        }
        return false
    }

    private fun repository_root(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: throw IllegalStateException("找不到仓库根目录(settings.gradle.kts)")
    }
}
