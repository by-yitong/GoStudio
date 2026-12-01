package com.jmwl.gostudio.ui.dialogs.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.jmwl.gostudio.ui.theme.app_colors

internal const val TOOL_INPUT_HIGHLIGHT_LIMIT = 30_000

internal enum class tool_input_token_kind { KEY, STRING, LITERAL, NUMBER, PUNCTUATION }

internal data class tool_input_token(val kind: tool_input_token_kind, val range: TextRange)

private val tool_input_pattern = Regex("\"(?:\\\\.|[^\"\\\\\n])*\"|'(?:\\\\.|[^'\\\\\n])*'|\\btrue\\b|\\bfalse\\b|\\bnull\\b|-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?|[\\w\\$]+|[\\{\\}\\[\\],:]")

internal fun tool_input_tokens(text: String): List<tool_input_token> {
    if (text.length > TOOL_INPUT_HIGHLIGHT_LIMIT) return emptyList()
    val tokens = mutableListOf<tool_input_token>()
    for (match in tool_input_pattern.findAll(text)) {
        val value = match.value
        val kind = when {
            value[0] == '"' || value[0] == '\'' ->
                if (precedes_key(text, match.range.last + 1)) tool_input_token_kind.KEY else tool_input_token_kind.STRING
            value == "true" || value == "false" || value == "null" -> tool_input_token_kind.LITERAL
            value[0].isDigit() || value[0] == '-' -> tool_input_token_kind.NUMBER
            value[0].isLetter() || value[0] == '_' || value[0] == '$' ->
                if (precedes_key(text, match.range.last + 1)) tool_input_token_kind.KEY else null
            else -> tool_input_token_kind.PUNCTUATION
        } ?: continue
        tokens += tool_input_token(kind, TextRange(match.range.first, match.range.last + 1))
    }
    return tokens
}

private fun precedes_key(text: String, index: Int): Boolean {
    var cursor = index
    while (cursor < text.length && text[cursor].isWhitespace()) cursor++
    return cursor < text.length && text[cursor] == ':'
}

internal fun tool_input_token_color(kind: tool_input_token_kind, colors: app_colors): Color = when (kind) {
    tool_input_token_kind.KEY -> colors.title_highlight
    tool_input_token_kind.STRING -> colors.success
    tool_input_token_kind.LITERAL, tool_input_token_kind.NUMBER -> colors.warning
    tool_input_token_kind.PUNCTUATION -> colors.subtitle
}

internal fun highlight_tool_input(text: AnnotatedString, colors: app_colors): AnnotatedString {
    val tokens = tool_input_tokens(text.text)
    if (tokens.isEmpty()) return text
    val styles = tool_input_token_kind.entries.associateWith { SpanStyle(color = tool_input_token_color(it, colors)) }
    return buildAnnotatedString {
        append(text.text)
        text.paragraphStyles.forEach { addStyle(it.item, it.start, it.end) }
        text.spanStyles.forEach { addStyle(it.item, it.start, it.end) }
        tokens.forEach { addStyle(styles.getValue(it.kind), it.range.min, it.range.max) }
    }
}

internal class tool_input_visual_transformation(private val colors: app_colors) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(highlight_tool_input(text, colors), OffsetMapping.Identity)
}
