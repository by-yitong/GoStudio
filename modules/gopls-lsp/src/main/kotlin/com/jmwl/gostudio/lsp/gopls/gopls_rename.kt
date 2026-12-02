package com.jmwl.gostudio.lsp.gopls

import io.github.rosemoe.sora.lsp.utils.asLspPosition
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withTimeoutOrNull
import io.github.rosemoe.sora.lsp.utils.createTextDocumentIdentifier
import org.eclipse.lsp4j.RenameParams
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.WorkspaceEdit
import java.io.File
import java.net.URI

data class gopls_text_edit(
    val start_line: Int,
    val start_column: Int,
    val end_line: Int,
    val end_column: Int,
    val new_text: String
)

data class gopls_rename_edit(val changes: Map<String, List<gopls_text_edit>>) {
    val is_empty: Boolean get() = changes.values.all { it.isEmpty() }
}

data class gopls_rename_outcome(val edit: gopls_rename_edit?, val error: String?) {
    companion object {
        fun failed(message: String) = gopls_rename_outcome(null, message)
    }
}

fun rename_outcome_of(edit: WorkspaceEdit?): gopls_rename_outcome {
    if (edit == null) return gopls_rename_outcome.failed("这个位置不能重命名")
    val changes = linkedMapOf<String, MutableList<gopls_text_edit>>()
    fun add(uri: String, text_edit: TextEdit) {
        val path = runCatching { URI(uri).path }.getOrNull() ?: return
        changes.getOrPut(path) { mutableListOf() }.add(
            gopls_text_edit(
                start_line = text_edit.range.start.line,
                start_column = text_edit.range.start.character,
                end_line = text_edit.range.end.line,
                end_column = text_edit.range.end.character,
                new_text = text_edit.newText
            )
        )
    }
    edit.changes?.forEach { (uri, edits) -> edits.forEach { add(uri, it) } }
    edit.documentChanges?.forEach { change ->
        val document_edit = change.left ?: return@forEach
        document_edit.edits.forEach { indexed ->
            val text_edit = (indexed.left ?: indexed.right ?: return@forEach) as TextEdit
            add(document_edit.textDocument.uri, text_edit)
        }
    }
    val result = gopls_rename_edit(changes)
    if (result.is_empty) return gopls_rename_outcome.failed("没有找到可以一起改的地方")
    return gopls_rename_outcome(result, null)
}

fun apply_text_edits(text: String, edits: List<gopls_text_edit>): String {
    if (edits.isEmpty()) return text
    val line_starts = mutableListOf(0)
    for (index in text.indices) {
        if (text[index] == '\n') line_starts.add(index + 1)
    }
    fun offset(line: Int, column: Int): Int {
        require(line in line_starts.indices) { "行号超出范围：$line" }
        val start = line_starts[line]
        val line_end = if (line + 1 < line_starts.size) line_starts[line + 1] - 1 else text.length
        require(column <= line_end - start) { "列号超出范围：$line:$column" }
        return start + column
    }
    val builder = StringBuilder(text)
    edits.sortedWith(
        compareByDescending<gopls_text_edit> { it.start_line }.thenByDescending { it.start_column }
    ).forEach { edit ->
        val start = offset(edit.start_line, edit.start_column)
        val end = offset(edit.end_line, edit.end_column)
        require(start <= end) { "替换范围不合法" }
        builder.replace(start, end, edit.new_text)
    }
    return builder.toString()
}

suspend fun gopls_lsp_project.request_rename(
    file: File,
    editor: CodeEditor,
    cursor_line: Int,
    cursor_column: Int,
    new_name: String
): gopls_rename_outcome = withTimeoutOrNull(8000L) {
    val lsp_editor = get_or_create_editor(file, editor)
    val request_manager = lsp_editor.requestManager ?: return@withTimeoutOrNull gopls_rename_outcome.failed("gopls 未就绪")
    val position = editor.text.getIndexer()
        .getCharPosition(cursor_line, cursor_column)
        .asLspPosition()
    val identifier = lsp_editor.uri.createTextDocumentIdentifier()
    val future = try {
        request_manager.rename(RenameParams(identifier, position, new_name))
    } catch (e: Exception) {
        return@withTimeoutOrNull gopls_rename_outcome.failed(e.message ?: "重命名失败")
    } ?: return@withTimeoutOrNull gopls_rename_outcome.failed("语言服务不支持重命名")
    val result = try {
        future.await()
    } catch (e: Exception) {
        return@withTimeoutOrNull gopls_rename_outcome.failed(
            (e.message ?: "不能重命名").removePrefix("Request failed: ").ifBlank { "不能重命名" }
        )
    }
    rename_outcome_of(result)
} ?: gopls_rename_outcome.failed("语言服务没有响应")

internal val gopls_identifier_pattern = Regex("^[A-Za-z_][A-Za-z0-9_]*$")

fun gopls_rename_name_problem(new_name: String): String? = when {
    new_name.isBlank() -> "名字不能为空"
    !gopls_identifier_pattern.matches(new_name) -> "名字只能由字母、数字和下划线组成，且不能以数字开头"
    else -> null
}

data class gopls_reference(val file_path: String, val line: Int, val column: Int)

data class gopls_reference_outcome(val references: List<gopls_reference>?, val error: String?)

fun rename_files_outside_project(edit: gopls_rename_edit, project_root: String): List<String> {
    val prefix = project_root.trimEnd(File.separatorChar) + File.separatorChar
    return edit.changes.keys.filter { !it.startsWith(prefix) }.sorted()
}

suspend fun gopls_lsp_project.request_references(
    file: File,
    editor: CodeEditor,
    cursor_line: Int,
    cursor_column: Int
): gopls_reference_outcome = withTimeoutOrNull(8000L) {
    val lsp_editor = get_or_create_editor(file, editor)
    val request_manager = lsp_editor.requestManager
        ?: return@withTimeoutOrNull gopls_reference_outcome(null, "gopls 未就绪")
    val position = editor.text.getIndexer()
        .getCharPosition(cursor_line, cursor_column)
        .asLspPosition()
    val future = try {
        request_manager.references(
            org.eclipse.lsp4j.ReferenceParams(
                lsp_editor.uri.createTextDocumentIdentifier(),
                position,
                org.eclipse.lsp4j.ReferenceContext(true)
            )
        )
    } catch (e: Exception) {
        return@withTimeoutOrNull gopls_reference_outcome(null, e.message ?: "查找引用失败")
    } ?: return@withTimeoutOrNull gopls_reference_outcome(null, "语言服务不支持查找引用")
    val result = try {
        future.await()
    } catch (e: Exception) {
        return@withTimeoutOrNull gopls_reference_outcome(null, e.message ?: "查找引用失败")
    } ?: return@withTimeoutOrNull gopls_reference_outcome(emptyList(), null)
    gopls_reference_outcome(
        result.mapNotNull { location ->
            val target = location ?: return@mapNotNull null
            val path = runCatching { URI(target.uri).path }.getOrNull() ?: return@mapNotNull null
            gopls_reference(path, target.range.start.line, target.range.start.character)
        },
        null
    )
} ?: gopls_reference_outcome(null, "语言服务没有响应")
