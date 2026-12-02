package com.gostudio.git

internal data class clone_command_parts(
    val repository: String,
    val directory: String,
    val branch: String
)

internal data class git_remote_heads(
    val default_branch: String,
    val branches: List<String>
)

internal data class git_remote_heads_result(
    val heads: git_remote_heads?,
    val problem: String?
)

private val clone_options_with_value = setOf(
    "-b",
    "--branch",
    "--depth",
    "-j",
    "--jobs",
    "--separate-git-dir",
    "-c",
    "--config",
    "-u",
    "--upload-pack",
    "--reference",
    "--reference-if-able",
    "--shallow-since",
    "--shallow-exclude",
    "--template",
    "-o",
    "--origin",
    "--server-option",
    "--filter",
    "--negotiation-tip"
)

internal fun split_command_words(command: String): List<String> {
    val words = mutableListOf<String>()
    val current = StringBuilder()
    var quote: Char? = null
    var started = false
    for (symbol in command) {
        when {
            quote != null -> if (symbol == quote) quote = null else current.append(symbol)
            symbol == '\'' || symbol == '"' -> {
                quote = symbol
                started = true
            }
            symbol.isWhitespace() -> if (started) {
                words += current.toString()
                current.clear()
                started = false
            }
            else -> {
                current.append(symbol)
                started = true
            }
        }
    }
    if (started) words += current.toString()
    return words
}

internal fun looks_like_git_command(text: String): Boolean =
    split_command_words(text).take(2) == listOf("git", "clone")

internal fun parse_clone_command(command: String): clone_command_parts? {
    if (command.any { it in ";|&<>`$\n\r" }) return null
    val words = split_command_words(command.trim())
    if (words.size < 3 || words[0] != "git" || words[1] != "clone") return null
    var repository = ""
    var directory = ""
    var branch = ""
    var pending_branch = false
    var skip_value = false
    for (word in words.drop(2)) {
        if (skip_value) {
            skip_value = false
            continue
        }
        if (pending_branch) {
            branch = word
            pending_branch = false
            continue
        }
        if (word.startsWith("-")) {
            val name = word.substringBefore('=')
            val inline_value = word.substringAfter('=', "")
            when (name) {
                "-b", "--branch" -> if (inline_value.isEmpty()) pending_branch = true else branch = inline_value
                in clone_options_with_value -> if (inline_value.isEmpty()) skip_value = true
            }
            continue
        }
        when {
            repository.isEmpty() -> repository = word
            directory.isEmpty() -> directory = word
            else -> return null
        }
    }
    if (repository.isEmpty()) return null
    if (directory.contains('/') || directory.contains('\\') || directory == "." || directory == "..") return null
    return clone_command_parts(repository, directory, branch)
}

internal fun parse_remote_heads(output: String): git_remote_heads {
    var default_branch = ""
    val branches = mutableSetOf<String>()
    output.lines().forEach { raw ->
        val line = raw.trimEnd('\r')
        val left = line.substringBefore('\t').trim()
        val right = line.substringAfter('\t', "").trim()
        when {
            right == "HEAD" && left.startsWith("ref: ") ->
                default_branch = left.removePrefix("ref: ").removePrefix("refs/heads/")
            right.startsWith("refs/heads/") -> branches += right.removePrefix("refs/heads/")
        }
    }
    branches.remove("HEAD")
    if (default_branch !in branches) default_branch = ""
    val ordered = branches.sortedWith(compareBy<String>({ it.lowercase() }, { it }))
    return git_remote_heads(
        default_branch = default_branch,
        branches = if (default_branch.isEmpty()) ordered else listOf(default_branch) + ordered.filter { it != default_branch }
    )
}

internal fun clone_command_text(repository_url: String, branch: String, directory_name: String): String =
    "git clone --depth=1 --single-branch" +
        (if (branch.isBlank()) "" else " --branch ${shell_quote(branch.trim())}") +
        " ${shell_quote(repository_url.trim())} ${shell_quote(directory_name.trim())}"

internal fun clone_command_words(command: String): List<String> = split_command_words(command).drop(1)
