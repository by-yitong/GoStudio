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

    /** 提取规则里引用到的全部占位符字段名,如 "{{name}}" 得到 name。 */
    fun references(rule: String): Set<String> =
        placeholder.findAll(rule).map { it.groupValues[2] }.toSet()

    /** 把规则里的 {{字段}} 占位符替换成 value_of 给出的值(带 slug: 前缀的先转成合法包名段);被引用字段全都为空时返回空串。 */
    fun evaluate(rule: String, value_of: (String) -> String?): String {
        val referenced = references(rule)
        if (referenced.isNotEmpty() && referenced.all { value_of(it).isNullOrBlank() }) return ""
        return placeholder.replace(rule) { match ->
            val source = value_of(match.groupValues[2]).orEmpty()
            if (match.groupValues[1].isNotEmpty()) slug(source) else source
        }
    }

    /** 判断规则里有没有写坏的占位符:花括号不配对,或 {{}} 里的内容不是合法字段名。 */
    fun has_malformed_placeholder(rule: String): Boolean {
        val opens = rule.split("{{").size - 1
        val closes = rule.split("}}").size - 1
        return opens != closes || opens != placeholder.findAll(rule).count()
    }

    /** 把任意文本转成可当包名段用的 ASCII 标识:剔除非法字符并转小写,结果为空或以数字、下划线开头时补 app 前缀,最长 40 字符。 */
    fun slug(source: String): String {
        val ascii = source.filter { ascii_identifier_char.matches(it.toString()) }.lowercase()
        val base = when {
            ascii.isEmpty() -> "app" + short_digest(source)
            ascii[0].isDigit() || ascii[0] == '_' -> "app$ascii"
            else -> ascii
        }
        return base.take(max_slug_length)
    }

    /** 判断是否为安全的相对路径:拒绝绝对路径、空段、. 与 ..、反斜杠和控制字符,总长不超过 128。 */
    fun is_safe_relative_path(value: String?): Boolean {
        if (value.isNullOrBlank() || value.length > max_relative_path_length) return false
        if (value.startsWith("/")) return false
        val segments = value.split('/')
        return segments.all { it.isNotEmpty() && it != "." && it != ".." } &&
            value.none { it == '\\' || it.isISOControl() }
    }

    /** 校验新建项目名:模板声明了 projectNameField 时用宽松规则(见 [free_name_error]),否则要求合法 Go 标识符;返回错误文案,null 表示通过。 */
    fun project_name_error(name: String, template: project_template_def): String? {
        val trimmed = name.trim()
        if (template.project_name_field == null) {
            return if (go_identifier_name.matches(trimmed)) null
            else "名称只能包含字母、数字和下划线，且不能以数字开头"
        }
        return free_name_error(trimmed)
    }

    /** 宽松项目名校验(允许中文等任意可见字符):非空、不超过 64 字、不含文件系统保留字符;返回错误文案,null 表示通过。 */
    fun free_name_error(trimmed: String): String? = when {
        trimmed.isEmpty() -> "名称不能为空"
        trimmed.length > max_free_name_length -> "名称最长 $max_free_name_length 个字"
        trimmed == "." || trimmed == ".." -> "名称不能是 . 或 .."
        trimmed.any { it in forbidden_dir_chars || it.isISOControl() } -> "名称不能包含 / \\ : * ? \" < > | 这些字符"
        else -> null
    }

    /** 取文本 CRC32 摘要的前 5 位十六进制,给纯中文等无 ASCII 字符的名字生成可用的包名后缀。 */
    private fun short_digest(source: String): String {
        val crc = CRC32()
        crc.update(source.toByteArray(Charsets.UTF_8))
        return Integer.toHexString(crc.value.toInt()).padStart(8, '0').take(5)
    }
}
