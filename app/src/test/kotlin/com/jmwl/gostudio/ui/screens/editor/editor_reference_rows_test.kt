package com.jmwl.gostudio.ui.screens.editor

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.lsp.gopls.gopls_reference
import com.jmwl.gostudio.lsp.gopls.gopls_rename_edit
import com.jmwl.gostudio.lsp.gopls.rename_files_outside_project
import org.junit.Test

class editor_reference_rows_test {

    @Test
    fun `references are listed by file and line with the text of that line`() {
        val lines = mapOf(("/p/main.go" to 6) to "\tfmt.Println(greet(name))", ("/p/other.go" to 1) to "func greet(name string) string {")

        val rows = editor_reference_rows(
            listOf(
                gopls_reference("/p/other.go", 1, 5),
                gopls_reference("/p/main.go", 6, 12),
                gopls_reference("/p/main.go", 6, 12),
                gopls_reference("/p/gone.go", 3, 0)
            )
        ) { file, line -> lines[file to line] }

        assertThat(rows.map { it.file_name to it.line }).containsExactly("gone.go" to 4, "main.go" to 7, "other.go" to 2).inOrder()
        assertThat(rows[0].text).isEmpty()
        assertThat(rows[0].file_path).isEqualTo("/p/gone.go")
        assertThat(rows[1].text).isEqualTo("fmt.Println(greet(name))")
        assertThat(rows[2].column).isEqualTo(5)
    }

    @Test
    fun `rename edits outside the project are reported so the standard library stays untouched`() {
        val edit = gopls_rename_edit(
            mapOf(
                "/home/gostudio/projects/app/main.go" to emptyList(),
                "/home/gostudio/sdk/src/fmt/print.go" to emptyList(),
                "/home/gostudio/projects/app-helper/x.go" to emptyList()
            )
        )

        val outside = rename_files_outside_project(edit, "/home/gostudio/projects/app/")

        assertThat(outside).containsExactly("/home/gostudio/projects/app-helper/x.go", "/home/gostudio/sdk/src/fmt/print.go").inOrder()
        assertThat(rename_files_outside_project(gopls_rename_edit(mapOf("/home/gostudio/projects/app/a/b.go" to emptyList())), "/home/gostudio/projects/app")).isEmpty()
    }
}
