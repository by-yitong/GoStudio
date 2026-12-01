package com.gostudio.git

data class git_remote(val name: String, val fetch_url: String, val push_url: String)

data class git_staging_plan(val to_stage: List<String>, val to_unstage: List<String>) {
    val is_empty: Boolean get() = to_stage.isEmpty() && to_unstage.isEmpty()
}

class git_staging_queue {
    private val wanted = LinkedHashMap<String, Boolean>()

    val pending_count: Int get() = wanted.size

    fun set(path: String, staged: Boolean) {
        wanted[path] = staged
    }

    fun set_all(entries: List<git_change_entry>, staged: Boolean) {
        entries.forEach { wanted[it.path] = staged }
    }

    fun clear() = wanted.clear()

    fun is_staged(entry: git_change_entry): Boolean = wanted[entry.path] ?: entry.is_staged

    fun plan(entries: List<git_change_entry>): git_staging_plan {
        val to_stage = mutableListOf<String>()
        val to_unstage = mutableListOf<String>()
        for (entry in entries) {
            val staged = wanted[entry.path] ?: continue
            if (staged && !entry.is_staged) to_stage += entry.path
            if (!staged && entry.is_staged) to_unstage += entry.path
        }
        return git_staging_plan(to_stage, to_unstage)
    }

    fun reconcile(entries: List<git_change_entry>) {
        val by_path = entries.associateBy { it.path }
        wanted.keys.retainAll { path ->
            val entry = by_path[path] ?: return@retainAll false
            entry.is_staged != wanted[path]
        }
    }
}

internal fun parse_remotes(output: String): List<git_remote> {
    val remotes = LinkedHashMap<String, MutableList<String>>()
    output.lines().forEach { raw ->
        val line = raw.trimEnd('\r')
        if (line.isBlank()) return@forEach
        val separator = line.indexOf('\t')
        if (separator <= 0) return@forEach
        val name = line.substring(0, separator).trim()
        val rest = line.substring(separator + 1).trim()
        val url = rest.removeSuffix("(fetch)").removeSuffix("(push)").trim()
        if (name.isEmpty() || url.isEmpty()) return@forEach
        remotes.getOrPut(name) { mutableListOf() } += url
    }
    return remotes.map { (name, urls) ->
        git_remote(name = name, fetch_url = urls.first(), push_url = urls.getOrElse(1) { urls.first() })
    }
}

internal fun default_remote_name(remotes: List<git_remote>): String = when {
    remotes.any { it.name == "origin" } -> "origin"
    remotes.size == 1 -> remotes.single().name
    else -> ""
}

internal fun gitignore_rule_for(path: String): String {
    val trimmed = path.trim().trimEnd('/')
    return if (path.trim().endsWith("/")) "/$trimmed/" else "/$trimmed"
}

internal fun merged_gitignore(existing: String, rule: String): String {
    if (existing.lines().any { it.trim() == rule }) return existing
    val base = existing.trimEnd('\n', '\r', ' ', '\t')
    return if (base.isEmpty()) "$rule\n" else "$base\n$rule\n"
}
