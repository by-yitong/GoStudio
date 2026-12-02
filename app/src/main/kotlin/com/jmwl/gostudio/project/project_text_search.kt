package com.jmwl.gostudio.project

import java.io.File
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

data class project_search_hit(
    val path: String,
    val relative_path: String,
    val file_name: String,
    val line: Int,
    val preview: String,
    val match_start: Int = -1,
    val match_end: Int = -1
)

data class project_search_options(
    val match_case: Boolean = false,
    val whole_word: Boolean = false,
    val regex: Boolean = false,
    val file_names: Boolean = false
)

class project_search_error(message: String) : IllegalArgumentException(message)

object project_text_search {

    private val excluded_dirs = setOf("bin", "vendor", "node_modules")
    private val binary_extensions = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "psd", "pdf",
        "so", "a", "o", "dll", "dylib", "exe", "class", "jar", "dex", "apk", "aab",
        "zip", "tar", "gz", "tgz", "xz", "bz2", "7z", "rar",
        "mp3", "mp4", "wav", "ogg", "m4a", "aac", "flac", "webm", "mkv", "mov",
        "ttf", "otf", "woff", "woff2",
        "jks", "keystore", "p12", "pfx"
    )
    private const val max_file_bytes = 2L * 1024 * 1024
    private const val max_preview_chars = 160
    private const val max_preview_context_chars = 40
    private const val binary_sniff_bytes = 8192

    fun search(
        root: File,
        query: String,
        options: project_search_options = project_search_options(),
        limit: Int = 500
    ): List<project_search_hit> {
        val keyword = query.trim()
        if (keyword.isEmpty() || !root.isDirectory) return emptyList()
        val pattern = pattern_for(keyword, options)
        if (options.file_names) return search_file_names(root, pattern, limit)
        val hits = ArrayList<project_search_hit>()
        for (file in text_files(root)) {
            if (hits.size >= limit) break
            val text = read_text(file) ?: continue
            val relative = file.relativeToOrSelf(root).invariantSeparatorsPath
            text.lineSequence().forEachIndexed { index, raw ->
                if (hits.size >= limit) return@forEachIndexed
                val found = pattern.matcher(raw)
                if (!found.find()) return@forEachIndexed
                val from = (found.start() - max_preview_context_chars).coerceAtLeast(0)
                val to = (from + max_preview_chars).coerceAtMost(raw.length)
                val window = raw.substring(from, to)
                val leading = window.length - window.trimStart().length
                hits += project_search_hit(
                    path = file.absolutePath,
                    relative_path = relative,
                    file_name = file.name,
                    line = index + 1,
                    preview = window.trim(),
                    match_start = found.start() - from - leading,
                    match_end = found.end() - from - leading
                )
            }
        }
        return hits
    }

    internal fun search_file_names(root: File, pattern: Pattern, limit: Int): List<project_search_hit> =
        root.walkTopDown()
            .onEnter { directory -> directory == root || is_searchable_dir(directory) }
            .filter { it.isFile }
            .mapNotNull { file ->
                val relative = file.relativeToOrSelf(root).invariantSeparatorsPath
                val name_offset = relative.length - file.name.length
                val in_name = pattern.matcher(file.name).takeIf { it.find() }
                val in_path = if (in_name == null) pattern.matcher(relative).takeIf { it.find() } else null
                if (in_name == null && in_path == null) return@mapNotNull null
                project_search_hit(
                    path = file.absolutePath,
                    relative_path = relative,
                    file_name = file.name,
                    line = 1,
                    preview = relative,
                    match_start = (in_name?.start() ?: in_path!!.start()) + if (in_name != null) name_offset else 0,
                    match_end = (in_name?.end() ?: in_path!!.end()) + if (in_name != null) name_offset else 0
                )
            }
            .sortedWith(compareBy<project_search_hit> { it.relative_path.count { c -> c == '/' } }.thenBy { it.relative_path })
            .take(limit)
            .toList()

    internal fun pattern_for(keyword: String, options: project_search_options): Pattern {
        val body = if (options.regex) keyword else Pattern.quote(keyword)
        val text = if (options.whole_word) "\\b(?:$body)\\b" else body
        val flags = (if (options.match_case) 0 else Pattern.CASE_INSENSITIVE) or
            (if (options.whole_word) Pattern.UNICODE_CHARACTER_CLASS else 0)
        return try {
            Pattern.compile(text, flags)
        } catch (error: PatternSyntaxException) {
            throw project_search_error("正则表达式不合法: ${error.description.orEmpty().ifBlank { "语法错误" }}")
        }
    }

    private fun text_files(root: File): Sequence<File> = root.walkTopDown()
        .onEnter { directory -> directory == root || is_searchable_dir(directory) }
        .filter { it.isFile && is_text_candidate(it.name) }
        .sortedBy { it.relativeToOrSelf(root).invariantSeparatorsPath }

    internal fun is_searchable_dir(directory: File): Boolean =
        !directory.name.startsWith(".") && directory.name.lowercase() !in excluded_dirs

    internal fun is_text_candidate(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() !in binary_extensions

    private fun read_text(file: File): String? {
        if (file.length() > max_file_bytes) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.take(binary_sniff_bytes).any { it == 0.toByte() }) return null
        return String(bytes, Charsets.UTF_8)
    }
}
