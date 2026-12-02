package com.jmwl.gostudio.lsp.gopls

import io.github.rosemoe.sora.lsp.editor.LspEditor
import io.github.rosemoe.sora.lsp.events.EventContext
import io.github.rosemoe.sora.lsp.events.EventListener
import io.github.rosemoe.sora.lsp.events.EventType
import io.github.rosemoe.sora.lsp.events.diagnostics.publishDiagnostics
import io.github.rosemoe.sora.lsp.events.workspace.workSpaceApplyEdit
import io.github.rosemoe.sora.lsp.utils.asLspPosition
import io.github.rosemoe.sora.lsp.utils.createTextDocumentIdentifier
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.lsp4j.ApplyWorkspaceEditParams
import org.eclipse.lsp4j.CodeAction
import org.eclipse.lsp4j.CodeActionContext
import org.eclipse.lsp4j.CodeActionParams
import org.eclipse.lsp4j.ExecuteCommandParams
import org.eclipse.lsp4j.Range
import java.io.File

/** 单条诊断（剥离 lsp4j 类型；severity 1=错误 2=警告 3=信息 4=提示）。 */
data class gopls_diagnostic(
    val severity: Int,
    val message: String,
    /** 0 起始行。 */
    val line: Int,
    val start_column: Int,
    val end_column: Int
)

/** 一个可执行的快速修复（内部持有 lsp4j CodeAction，app 层只拿标题）。 */
class gopls_code_action internal constructor(internal val action: CodeAction) {
    val title: String get() = action.title
    val is_quick_fix: Boolean get() = action.kind?.startsWith("quickfix") == true
}

/** severity 枚举转 1..4 整数（缺省 3=信息）。 */
private fun diagnostic_severity(d: org.eclipse.lsp4j.Diagnostic): Int =
    d.severity?.value ?: 3

/**
 * [file] 的语言服务每次发布诊断后调用一次 [on_published]（在语言服务的线程上）。
 * 该文件还没有连上语言服务时返回 null。返回的函数用来取消订阅。
 */
fun gopls_lsp_project.on_diagnostics_published(file: File, on_published: () -> Unit): (() -> Unit)? {
    val lsp_editor = safe_editor(file) ?: return null
    val listener = object : EventListener {
        override val eventName: String = EventType.publishDiagnostics
        override fun handle(context: EventContext) {
            if (context.getOrNull<LspEditor>("lsp-editor") === lsp_editor) on_published()
        }
    }
    val dispose = lsp_editor.project.eventEmitter.addListener(listener)
    return { dispose() }
}

/**
 * 当前文件的诊断快照（来自 gopls publishDiagnostics 推送到容器的最新状态）。
 * 未连接/无文件返回空表。
 */
fun gopls_lsp_project.current_diagnostics(file: File): List<gopls_diagnostic> {
    val lsp_editor = safe_editor(file) ?: return emptyList()
    return runCatching {
        lsp_editor.diagnostics.map { d ->
            gopls_diagnostic(
                severity = diagnostic_severity(d),
                message = if (d.message.isLeft) d.message.left ?: "" else d.message.right?.value ?: "",
                line = d.range.start.line,
                start_column = d.range.start.character,
                end_column = d.range.end.character
            )
        }
    }.getOrDefault(emptyList())
}

/**
 * 请求 [line] 行（0 起始）相关的快速修复（textDocument/codeAction）。
 * [quick_fix_only] 为 true 时只要修复类的动作，不带重构。
 * 行上有诊断时按每条诊断的范围各问一次（gopls 把问的范围记进修复命令里，
 * 整行范围会让“声明缺失的方法”这类修复执行时找不到位置），整行范围只用来取重构。
 * 超时 6s 或无结果返回空表。
 */
suspend fun gopls_lsp_project.request_code_actions(
    file: File,
    editor: CodeEditor,
    line: Int,
    quick_fix_only: Boolean = false
): List<gopls_code_action> = withTimeoutOrNull(6000L) {
    val lsp_editor = safe_editor(file) ?: return@withTimeoutOrNull emptyList()
    val request_manager = lsp_editor.requestManager ?: return@withTimeoutOrNull emptyList()
    val line_count = editor.text.lineCount
    val target_line = line.coerceIn(0, (line_count - 1).coerceAtLeast(0))
    val start = editor.text.getIndexer().getCharPosition(target_line, 0).asLspPosition()
    val end = editor.text.getIndexer()
        .getCharPosition(target_line, editor.text.getColumnCount(target_line))
        .asLspPosition()
    // gopls 的 quickfix 只针对 context.diagnostics 里列出的诊断返回，
    // 所以把该行的诊断带上（容器里已是 lsp4j Diagnostic，直接复用）
    val line_diagnostics = lsp_editor.diagnostics.filter { it.range.start.line == target_line }
    val document = lsp_editor.uri.createTextDocumentIdentifier()
    val kinds = if (quick_fix_only) listOf("quickfix") else null
    suspend fun ask(range: Range, diagnostics: List<org.eclipse.lsp4j.Diagnostic>): List<gopls_code_action> {
        val params = CodeActionParams(document, range, CodeActionContext(diagnostics, kinds))
        val result = request_manager.codeAction(params)?.await() ?: return emptyList()
        return result.mapNotNull { either -> either.right?.let { gopls_code_action(it) } }
    }
    val fixes = line_diagnostics.flatMap { diagnostic -> ask(diagnostic.range, listOf(diagnostic)) }
        .filter { !quick_fix_only || it.is_quick_fix }
    val others = if (quick_fix_only && line_diagnostics.isNotEmpty()) {
        emptyList()
    } else {
        ask(Range(start, end), line_diagnostics)
            .filter { candidate -> fixes.none { it.title == candidate.title && it.action.kind == candidate.action.kind } }
    }
    fixes + others
}.orEmpty()

/** 请求 gopls 整理当前文件的 import（去掉没用到的、按字母排序）。 */
suspend fun gopls_lsp_project.request_organize_imports(
    file: File,
    editor: CodeEditor
): List<gopls_code_action> = withTimeoutOrNull(6000L) {
    val lsp_editor = safe_editor(file) ?: return@withTimeoutOrNull emptyList()
    val request_manager = lsp_editor.requestManager ?: return@withTimeoutOrNull emptyList()
    val line_count = editor.text.lineCount
    val last_line = (line_count - 1).coerceAtLeast(0)
    val start = editor.text.getIndexer().getCharPosition(0, 0).asLspPosition()
    val end = editor.text.getIndexer()
        .getCharPosition(last_line, editor.text.getColumnCount(last_line))
        .asLspPosition()
    val params = CodeActionParams(
        lsp_editor.uri.createTextDocumentIdentifier(),
        Range(start, end),
        CodeActionContext(emptyList(), listOf("source.organizeImports"))
    )
    val result = request_manager.codeAction(params)?.await() ?: return@withTimeoutOrNull emptyList()
    result.mapNotNull { either -> either.right?.let { gopls_code_action(it) } }
}.orEmpty()

/**
 * 应用一个快速修复：带 edit 的走 workspace/applyEdit（sora-editor-lsp 内部
 * 事件把变更写回编辑器），嵌套 command 走 executeCommand 并等它执行完。
 * command 执行出错或超过 10s 返回 false。
 */
suspend fun gopls_lsp_project.apply_code_action(file: File, action: gopls_code_action): Boolean {
    val lsp_editor = safe_editor(file) ?: return false
    val command = action.action.command
    if (command == null) {
        return runCatching {
            val edit = action.action.edit ?: return@runCatching false
            val params = ApplyWorkspaceEditParams().apply {
                label = action.action.title
                this.edit = edit
            }
            lsp_editor.eventManager.emit(EventType.workSpaceApplyEdit, params)
            true
        }.getOrDefault(false)
    }
    val request_manager = lsp_editor.requestManager ?: return false
    return withTimeoutOrNull(10_000L) {
        runCatching {
            request_manager.executeCommand(
                ExecuteCommandParams(command.command, command.arguments ?: emptyList())
            )?.await()
            true
        }.getOrDefault(false)
    } ?: false
}

private fun gopls_lsp_project.safe_editor(file: File): LspEditor? =
    runCatching { project.getEditor(file.absolutePath) }.getOrNull()
