package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.lsp.gopls.gopls_diagnostic
import com.jmwl.gostudio.pluginapi.DiagnosticSeverity
import com.jmwl.gostudio.pluginapi.ProjectHandle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_editor_service_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val default_dispatcher = editor_state_holder.read_dispatcher

    @After
    fun restore() {
        editor_state_holder.read_dispatcher = default_dispatcher
        editor_state_holder.clear()
    }

    @Test
    fun `编辑器没有打开时快照为空 诊断为空`() = runBlocking {
        editor_state_holder.snapshot_provider = null
        editor_state_holder.diagnostics_provider = null

        assertThat(plugin_editor_service().snapshot()).isNull()
        assertThat(plugin_editor_service().diagnostics(project(), null)).isEmpty()
    }

    @Test
    fun `快照原样带出项目 文件 行列与选区 行列从 1 开始`() = runBlocking {
        val project = project()
        editor_state_holder.snapshot_provider = {
            editor_cursor_state(project, "/p/main.go", line = 12, column = 3, selection = "fmt.Println")
        }

        val snapshot = plugin_editor_service().snapshot()!!

        assertThat(snapshot.project).isEqualTo(project)
        assertThat(snapshot.file).isEqualTo("/p/main.go")
        assertThat(snapshot.line).isEqualTo(12)
        assertThat(snapshot.column).isEqualTo(3)
        assertThat(snapshot.selection).isEqualTo("fmt.Println")
    }

    @Test
    fun `快照提供器抛错或返回空时快照为空`() = runBlocking {
        editor_state_holder.snapshot_provider = { throw IllegalStateException("编辑器已销毁") }
        assertThat(plugin_editor_service().snapshot()).isNull()

        editor_state_holder.snapshot_provider = { null }
        assertThat(plugin_editor_service().snapshot()).isNull()
    }

    @Test
    fun `当前文件的诊断换算成从 1 开始的行列并按严重级别归类`() = runBlocking {
        val project = project()
        var asked_path: String? = "未调用"
        editor_state_holder.diagnostics_provider = { path ->
            asked_path = path
            editor_diagnostics_snapshot(
                "/p/main.go",
                listOf(
                    gopls_diagnostic(severity = 1, message = "undefined: x", line = 4, start_column = 1, end_column = 2),
                    gopls_diagnostic(severity = 2, message = "unused variable", line = 0, start_column = 0, end_column = 1),
                    gopls_diagnostic(severity = 3, message = "hint", line = 9, start_column = 5, end_column = 6),
                )
            )
        }

        val diagnostics = plugin_editor_service().diagnostics(project, null)

        assertThat(asked_path).isNull()
        assertThat(diagnostics.map { it.line }).containsExactly(5, 1, 10).inOrder()
        assertThat(diagnostics.map { it.column }).containsExactly(2, 1, 6).inOrder()
        assertThat(diagnostics.map { it.severity }).containsExactly(
            DiagnosticSeverity.ERROR, DiagnosticSeverity.WARNING, DiagnosticSeverity.INFO
        ).inOrder()
        assertThat(diagnostics.map { it.message }).containsExactly("undefined: x", "unused variable", "hint").inOrder()
        assertThat(diagnostics.all { it.file == "/p/main.go" && it.source == "gopls" }).isTrue()
    }

    @Test
    fun `指定文件时换算成绝对路径 换算不到或越界返回空`() = runBlocking {
        val project = project()
        val asked = mutableListOf<String?>()
        editor_state_holder.diagnostics_provider = { path ->
            path?.let { asked += it }
            editor_diagnostics_snapshot(path ?: "", listOf(gopls_diagnostic(1, "e", 0, 0, 1)))
        }

        assertThat(plugin_editor_service().diagnostics(project, "cmd/../main.go")).hasSize(1)
        assertThat(asked.single()).isEqualTo(File(project.root, "main.go").canonicalPath)

        assertThat(plugin_editor_service().diagnostics(project, "../outside.go")).isEmpty()
        assertThat(plugin_editor_service().diagnostics(project, "a/../../outside.go")).isEmpty()
        assertThat(asked).hasSize(1)
    }

    @Test
    fun `诊断提供器抛错时返回空列表`() = runBlocking {
        editor_state_holder.diagnostics_provider = { throw IllegalStateException("语言服务未连接") }

        assertThat(plugin_editor_service().diagnostics(project(), null)).isEmpty()
    }

    private fun project(): ProjectHandle {
        val root = tmp.newFolder("proj")
        File(root, "main.go").writeText("package main\n")
        return ProjectHandle(root, "proj", "go")
    }

    init {
        editor_state_holder.read_dispatcher = Dispatchers.Unconfined
    }
}
