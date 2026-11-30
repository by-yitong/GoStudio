package com.jmwl.gostudio.lsp

import android.graphics.Typeface
import android.text.Spanned
import android.text.SpannedString
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.lsp.editor.text.AsyncMarkdownCodeHighlighter
import io.github.rosemoe.sora.lsp.editor.text.EditorMarkdownCodeHighlighter
import io.github.rosemoe.sora.lsp.editor.text.MarkdownCodeHighlighterRegistry
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal fun markdown_code_highlighter_provider(
    create_language: (file_name: String) -> TextMateLanguage?,
    token_scheme: EditorColorScheme
): MarkdownCodeHighlighterRegistry.CodeHighlighterProvider =
    MarkdownCodeHighlighterRegistry.CodeHighlighterProvider { language ->
        val text_language = create_language("snippet.$language") ?: return@CodeHighlighterProvider null
        bounded_code_highlighter(EditorMarkdownCodeHighlighter(text_language, token_scheme))
    }

private class bounded_code_highlighter(
    private val delegate: EditorMarkdownCodeHighlighter
) : AsyncMarkdownCodeHighlighter() {

    override suspend fun highlightAsync(code: String, language: String?, codeTypeface: Typeface): Spanned =
        try {
            withTimeoutOrNull(2_000) { delegate.highlightAsync(code, language, codeTypeface) } ?: SpannedString(code)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SpannedString(code)
        }
}
