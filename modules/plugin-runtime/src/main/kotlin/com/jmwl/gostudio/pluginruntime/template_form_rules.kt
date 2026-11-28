package com.jmwl.gostudio.pluginruntime

import java.util.zip.CRC32

object template_form_rules {

    private val placeholder = Regex("\\{\\{(slug:)?([A-Za-z0-9_]+)\\}\\}")
    private val ascii_identifier_char = Regex("[A-Za-z0-9_]")
    private val go_identifier_name = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")
    private val forbidden_dir_chars = "/\\:*?\"<>|".toSet()
    private const val max_slug_length = 40
    private const val max_free_name_length = 64
    private const val max_relative_path_length = 128

    fun references(rule: String): Set<String> =
        placeholder.findAll(rule).map { it.groupValues[2] }.toSet()

    fun evaluate(rule: String, value_of: (String) -> String?): String {
        val referenced = references(rule)
        if (referenced.isNotEmpty() && referenced.all { value_of(it).isNullOrBlank() }) return ""
        return placeholder.replace(rule) { match ->
            val source = value_of(match.groupValues[2]).orEmpty()
            if (match.groupValues[1].isNotEmpty()) slug(source) else source
        }
    }

    fun has_malformed_placeholder(rule: String): Boolean {
        val opens = rule.split("{{").size - 1
        val closes = rule.split("}}").size - 1
        return opens != closes || opens != placeholder.findAll(rule).count()
    }

    fun slug(source: String): String {
        val ascii = source.filter { ascii_identifier_char.matches(it.toString()) }.lowercase()
        val base = when {
            ascii.isEmpty() -> "app" + short_digest(source)
            ascii[0].isDigit() || ascii[0] == '_' -> "app$ascii"
            else -> ascii
        }
        return base.take(max_slug_length)
    }

    fun is_safe_relative_path(value: String?): Boolean {
        if (value.isNullOrBlank() || value.length > max_relative_path_length) return false
        if (value.startsWith("/")) return false
        val segments = value.split('/')
        return segments.all { it.isNotEmpty() && it != "." && it != ".." } &&
            value.none { it == '\\' || it.isISOControl() }
    }

    fun project_name_error(name: String, template: project_template_def): String? {
        val trimmed = name.trim()
        if (template.project_name_field == null) {
            return if (go_identifier_name.matches(trimmed)) null
            else "名称只能包含字母、数字和下划线，且不能以数字开头"
        }
        return free_name_error(trimmed)
    }

    fun free_name_error(trimmed: String): String? = when {
        trimmed.isEmpty() -> "名称不能为空"
        trimmed.length > max_free_name_length -> "名称最长 $max_free_name_length 个字"
        trimmed == "." || trimmed == ".." -> "名称不能是 . 或 .."
        trimmed.any { it in forbidden_dir_chars || it.isISOControl() } -> "名称不能包含 / \\ : * ? \" < > | 这些字符"
        else -> null
    }

    private fun short_digest(source: String): String {
        val crc = CRC32()
        crc.update(source.toByteArray(Charsets.UTF_8))
        return Integer.toHexString(crc.value.toInt()).padStart(8, '0').take(5)
    }
}
