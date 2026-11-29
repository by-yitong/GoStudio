package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.lsp.gopls.gopls_diagnostic
import com.jmwl.gostudio.pluginapi.Diagnostic
import com.jmwl.gostudio.pluginapi.DiagnosticSeverity
import com.jmwl.gostudio.pluginapi.Editor
import com.jmwl.gostudio.pluginapi.EditorSnapshot
import com.jmwl.gostudio.pluginapi.ProjectHandle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

internal class plugin_editor_service : Editor {

    /** 返回当前编辑器的光标快照(行列从 1 开始);编辑器未接线或读取失败时返回 null。 */
    override suspend fun snapshot(): EditorSnapshot? {
        val provider = editor_state_holder.snapshot_provider ?: return null
        val state = withContext(editor_state_holder.read_dispatcher) {
            runCatching { provider() }.getOrNull()
        } ?: return null
        return EditorSnapshot(
            project = state.project,
            file = state.file,
            line = state.line,
            column = state.column,
            selection = state.selection
        )
    }

    /** 查询 gopls 诊断并转成插件 API(行列从 1 开始);relativePath 会限制在项目根目录内,逃逸、无语言服务或读取失败时返回空列表。 */
    override suspend fun diagnostics(project: ProjectHandle, relativePath: String?): List<Diagnostic> {
        val provider = editor_state_holder.diagnostics_provider ?: return emptyList()
        val target = relativePath?.let { resolve_within_root(project.root, it)?.absolutePath }
        if (relativePath != null && target == null) return emptyList()
        val snapshot = try {
            withContext(editor_state_holder.read_dispatcher) {
                provider(target)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            null
        } ?: return emptyList()
        return snapshot.items.map { diagnostic_of(snapshot.file, it) }
    }
}

/** 把 gopls 的一条诊断转成插件 API 的 Diagnostic:行列加一转成从 1 开始,severity 数字映射为级别,source 固定为 "gopls"。 */
internal fun diagnostic_of(file: String, item: gopls_diagnostic): Diagnostic = Diagnostic(
    file = file,
    line = item.line + 1,
    column = item.start_column + 1,
    severity = when (item.severity) {
        1 -> DiagnosticSeverity.ERROR
        2 -> DiagnosticSeverity.WARNING
        else -> DiagnosticSeverity.INFO
    },
    message = item.message,
    source = "gopls"
)
