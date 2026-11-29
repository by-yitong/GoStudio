package com.jmwl.gostudio.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.jmwl.gostudio.ui.theme.app_colors

/**
 * 轻量代码着色：用正则识别关键字/字符串/注释/数字。
 * 不做完整 tokenizer，AI 回复里的代码段够用。
 */
fun highlight_code(code: String, lang: String, colors: app_colors): AnnotatedString {
    return buildAnnotatedString {
        val keywordColor = colors.title_highlight
        val stringColor = colors.success
        val commentColor = colors.subtitle
        val numberColor = colors.warning
        val defaultColor = colors.editor_text

        val keywords = lang_keywords(lang)

        // 简化策略：先按行处理，每行用正则切 token
        for ((lineIdx, line) in code.lines().withIndex()) {
            if (lineIdx > 0) append("\n")
            var pos = 0
            // 整行注释
            val lineCommentPrefix = when {
                lang.lowercase() in listOf("python", "py", "sh", "bash", "shell", "yaml", "yml", "toml") -> "#"
                lang.lowercase() in listOf("sql") -> "--"
                else -> "//"
            }
            val trimmedLine = line.trimStart()
            if (trimmedLine.startsWith(lineCommentPrefix)) {
                withStyle(SpanStyle(color = commentColor, fontStyle = FontStyle.Italic)) { append(line) }
                continue
            }
            // token 切分
            val tokenRegex = Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`[^`]*`|\\b\\d+\\.?\\d*\\b|\\b[A-Za-z_]\\w*\\b|[^A-Za-z0-9_\\s\"'`]+|\\s+")
            for (m in tokenRegex.findAll(line)) {
                val tok = m.value
                when {
                    tok.startsWith("\"") || tok.startsWith("'") || tok.startsWith("`") ->
                        withStyle(SpanStyle(color = stringColor)) { append(tok) }
                    tok.firstOrNull()?.isDigit() == true ->
                        withStyle(SpanStyle(color = numberColor)) { append(tok) }
                    tok in keywords ->
                        withStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.Bold)) { append(tok) }
                    else -> withStyle(SpanStyle(color = defaultColor)) { append(tok) }
                }
            }
        }
    }
}

/** 按语言名返回关键字集合,供着色用;未识别的语言返回空集合。 */
private fun lang_keywords(lang: String): Set<String> = when (lang.lowercase().trim()) {
    "go", "golang" -> setOf(
        "break", "case", "chan", "const", "continue", "default", "defer", "else", "fallthrough", "for",
        "func", "go", "goto", "if", "import", "interface", "map", "package", "range", "return", "select",
        "struct", "switch", "type", "var", "nil", "true", "false", "iota", "make", "new", "len", "cap",
        "append", "copy", "delete", "panic", "recover", "print", "println"
    )
    "kotlin", "kt" -> setOf(
        "fun", "val", "var", "class", "object", "interface", "if", "else", "when", "for", "while", "do",
        "return", "break", "continue", "package", "import", "as", "is", "in", "typealias", "data",
        "sealed", "enum", "companion", "override", "private", "public", "protected", "internal",
        "suspend", "null", "true", "false", "this", "super", "by", "get", "set", "init"
    )
    "java" -> setOf(
        "public", "private", "protected", "class", "interface", "extends", "implements", "static", "final",
        "void", "int", "long", "double", "float", "boolean", "char", "byte", "short", "String",
        "if", "else", "for", "while", "do", "switch", "case", "break", "continue", "return", "new",
        "try", "catch", "finally", "throw", "throws", "import", "package", "this", "super",
        "null", "true", "false", "instanceof", "abstract", "synchronized", "volatile", "transient"
    )
    "python", "py" -> setOf(
        "def", "class", "if", "elif", "else", "for", "while", "return", "import", "from", "as", "try",
        "except", "finally", "with", "lambda", "yield", "global", "nonlocal", "pass", "break",
        "continue", "and", "or", "not", "in", "is", "None", "True", "False", "self", "raise", "assert", "del"
    )
    else -> emptySet()
}
