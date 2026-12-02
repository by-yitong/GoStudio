package com.jmwl.gostudio.lsp

import com.jmwl.gostudio.lsp.gopls.apply_text_edits
import com.jmwl.gostudio.lsp.gopls.gopls_rename_edit
import java.io.File

data class gopls_rename_report(
    val changed_files: List<String>,
    val failed_files: List<String>
)

fun apply_rename_to_disk(
    edit: gopls_rename_edit,
    current_file: String,
    on_file_changed: (String) -> Unit = {}
): gopls_rename_report {
    val changed = mutableListOf<String>()
    val failed = mutableListOf<String>()
    for ((path, edits) in edit.changes) {
        if (path == current_file || edits.isEmpty()) continue
        try {
            val file = File(path)
            val text = file.readText()
            val updated = apply_text_edits(text, edits)
            if (updated != text) {
                val temporary = File(file.parentFile, file.name + ".gostudio-rename")
                temporary.writeText(updated)
                if (!temporary.renameTo(file)) {
                    temporary.delete()
                    throw IllegalStateException("无法写入 ${file.name}")
                }
                on_file_changed(path)
            }
            changed.add(path)
        } catch (e: Exception) {
            failed.add(path)
        }
    }
    return gopls_rename_report(changed, failed)
}
