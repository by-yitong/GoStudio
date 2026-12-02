package com.jmwl.gostudio.lsp

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.lsp.gopls.apply_text_edits
import com.jmwl.gostudio.lsp.gopls.gopls_rename_edit
import com.jmwl.gostudio.lsp.gopls.gopls_rename_name_problem
import com.jmwl.gostudio.lsp.gopls.gopls_text_edit
import com.jmwl.gostudio.lsp.gopls.rename_outcome_of
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.TextDocumentEdit
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class gopls_rename_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun edit(line: Int, start: Int, end: Int, text: String) =
        gopls_text_edit(line, start, line, end, text)

    @Test
    fun `edits are applied wherever they sit in the list`() {
        val text = "package main\n\nfunc main() {\n\tname := name\n}\n"

        val renamed = apply_text_edits(
            text,
            listOf(edit(3, 1, 5, "title"), edit(3, 9, 13, "title"))
        )

        assertThat(renamed).isEqualTo("package main\n\nfunc main() {\n\ttitle := title\n}\n")
    }

    @Test
    fun `an insertion and a replacement that spans lines work with Windows line endings`() {
        val text = "a b\r\nc d\r\n"

        val updated = apply_text_edits(
            text,
            listOf(
                gopls_text_edit(1, 3, 1, 3, "!"),
                gopls_text_edit(0, 1, 0, 2, " X ")
            )
        )

        assertThat(updated).isEqualTo("a X b\r\nc d!\r\n")
        assertThat(apply_text_edits(text, listOf(gopls_text_edit(0, 1, 1, 2, "|")))).isEqualTo("a|d\r\n")
    }

    @Test
    fun `columns count characters the way the language server does`() {
        val text = "// 注释\ns := \"日本語\"\n"

        val updated = apply_text_edits(text, listOf(edit(1, 0, 1, "value")))

        assertThat(updated).isEqualTo("// 注释\nvalue := \"日本語\"\n")
    }

    @Test
    fun `an edit outside the text is refused instead of corrupting the file`() {
        val thrown = runCatching { apply_text_edits("abc", listOf(edit(4, 0, 1, "x"))) }.exceptionOrNull()
        val late = runCatching { apply_text_edits("abc\n", listOf(edit(0, 9, 10, "x"))) }.exceptionOrNull()

        assertThat(thrown).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(late).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(apply_text_edits("abc", emptyList())).isEqualTo("abc")
    }

    @Test
    fun `the edits the server returns are grouped by file whichever shape they come in`() {
        val by_changes = rename_outcome_of(
            WorkspaceEdit(
                mapOf(
                    "file:///tmp/a/main.go" to listOf(TextEdit(Range(Position(2, 1), Position(2, 5)), "total")),
                    "file:///tmp/a/other.go" to emptyList()
                )
            )
        )
        assertThat(by_changes.error).isNull()
        assertThat(by_changes.edit!!.changes.keys).containsExactly("/tmp/a/main.go")
        assertThat(by_changes.edit!!.changes["/tmp/a/main.go"]!!.single().new_text).isEqualTo("total")

        val by_documents = rename_outcome_of(
            WorkspaceEdit().apply {
                documentChanges = listOf(
                    Either.forLeft(
                        TextDocumentEdit(
                            VersionedTextDocumentIdentifier("file:///tmp/a/main.go", 3),
                            listOf(Either.forLeft(TextEdit(Range(Position(0, 0), Position(0, 1)), "z")))
                        )
                    )
                )
            }
        )
        assertThat(by_documents.edit!!.changes["/tmp/a/main.go"]!!.single()).isEqualTo(gopls_text_edit(0, 0, 0, 1, "z"))
    }

    @Test
    fun `nothing to rename is reported as a reason instead of an empty edit`() {
        assertThat(rename_outcome_of(null).error).isNotNull()
        assertThat(rename_outcome_of(WorkspaceEdit(emptyMap())).edit).isNull()
        assertThat(rename_outcome_of(WorkspaceEdit(emptyMap())).error).contains("没有找到")
    }

    @Test
    fun `only identifiers are accepted as the new name`() {
        assertThat(gopls_rename_name_problem("total")).isNull()
        assertThat(gopls_rename_name_problem("_sum2")).isNull()
        assertThat(gopls_rename_name_problem("")).isNotNull()
        assertThat(gopls_rename_name_problem("2sum")).isNotNull()
        assertThat(gopls_rename_name_problem("my var")).isNotNull()
        assertThat(gopls_rename_name_problem("总数")).isNotNull()
    }

    @Test
    fun `other files are written back and the open one is left to the editor`() {
        val project = tmp.newFolder("rename-proj")
        val current = File(project, "main.go").apply { writeText("package main\n\nfunc main() {\n\ttotal()\n}\n") }
        val other = File(project, "other.go").apply { writeText("package main\n\nfunc total() {}\n") }
        val untouched = File(project, "untouched.go").apply { writeText("package main\n") }
        val missing = File(project, "missing.go")
        val edit = gopls_rename_edit(
            mapOf(
                current.absolutePath to listOf(edit(3, 1, 6, "sum")),
                other.absolutePath to listOf(edit(2, 5, 10, "sum")),
                untouched.absolutePath to emptyList(),
                missing.absolutePath to listOf(edit(0, 0, 1, "x"))
            )
        )
        val notified = mutableListOf<String>()

        val report = apply_rename_to_disk(edit, current.absolutePath, on_file_changed = notified::add)

        assertThat(other.readText()).isEqualTo("package main\n\nfunc sum() {}\n")
        assertThat(current.readText()).isEqualTo("package main\n\nfunc main() {\n\ttotal()\n}\n")
        assertThat(untouched.readText()).isEqualTo("package main\n")
        assertThat(missing.exists()).isFalse()
        assertThat(project.listFiles()!!.map { it.name }).containsExactly("main.go", "other.go", "untouched.go")
        assertThat(report.changed_files).containsExactly(other.absolutePath)
        assertThat(report.failed_files).containsExactly(missing.absolutePath)
        assertThat(notified).containsExactly(other.absolutePath)
    }
}
