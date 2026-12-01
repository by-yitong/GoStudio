package com.jmwl.gostudio.project

import java.io.File

private val go_directive_line = Regex("^([ \\t]*go[ \\t]+)\\S+(.*)$", RegexOption.MULTILINE)
private val leading_version = Regex("^(\\d+)\\.(\\d+)")
private val whitespace = Regex("\\s+")

internal fun go_version_parts(version: String?): Pair<Int, Int>? {
    val match = leading_version.find(version?.trim().orEmpty().removePrefix("go")) ?: return null
    return match.groupValues[1].toInt() to match.groupValues[2].toInt()
}

internal fun go_directive_version(go_mod: String): String? =
    go_mod.lineSequence()
        .firstOrNull { go_directive_line.matches(it) }
        ?.trim()
        ?.removePrefix("go")
        ?.trim()
        ?.split(whitespace)
        ?.firstOrNull()

internal fun raised_go_version(declared: String?, installed: String?): String? {
    val have = go_version_parts(declared) ?: return null
    val tool = go_version_parts(installed) ?: return null
    val newer = tool.first > have.first || (tool.first == have.first && tool.second > have.second)
    return if (newer) "${tool.first}.${tool.second}" else null
}

internal fun with_go_version(go_mod: String, version: String): String =
    go_directive_line.replace(go_mod) { match -> "${match.groupValues[1]}$version${match.groupValues[2]}" }

internal fun raise_go_directive(project_dir: File, installed_version: String?): String? {
    val go_mod = File(project_dir, "go.mod")
    if (!go_mod.isFile) return null
    val text = runCatching { go_mod.readText() }.getOrNull() ?: return null
    val next = raised_go_version(go_directive_version(text), installed_version) ?: return null
    return next.takeIf { atomic_write_string(go_mod, with_go_version(text, it)) }
}
