package com.jmwl.gostudio.editor

import com.jmwl.gostudio.project.project_text_search
import java.io.File
import java.util.regex.Pattern

data class editor_log_position(
    val file_path: String,
    val line: Int,
    val column: Int,
    val start: Int,
    val end: Int
)

private val log_position_pattern = Regex(
    "(?:^|[\\s(\\[])([^\\s()\\[\\]:]+\\.(?:go|s|h|c|cc|cpp|mod|xml|json|ya?ml|toml|txt|md|lua|sh|gradle|properties)):(\\d+)(?::(\\d+))?"
)

fun log_position_in(line: String): editor_log_position? {
    val match = log_position_pattern.find(line) ?: return null
    val (path, number, column) = match.destructured
    val last = match.groups[3] ?: match.groups[2] ?: return null
    return editor_log_position(
        file_path = path,
        line = number.toInt(),
        column = column.toIntOrNull() ?: 1,
        start = match.groups[1]?.range?.first ?: return null,
        end = last.range.last + 1
    )
}

fun resolve_log_position_file(
    position: editor_log_position,
    project_dir: File,
    current_file_dir: File?
): String? {
    val path = position.file_path
    if (File(path).isAbsolute) return path
    val relative = path.removePrefix("./")
    val candidates = listOfNotNull(current_file_dir?.let { File(it, relative) }, File(project_dir, relative))
    candidates.firstOrNull { it.isFile }?.let { return it.absolutePath }
    if (relative.contains('/')) return null
    val same_name = project_text_search.search_file_names(project_dir, Pattern.compile(Pattern.quote(relative)), 50)
        .filter { it.file_name == relative }
    return same_name.singleOrNull()?.path
}
