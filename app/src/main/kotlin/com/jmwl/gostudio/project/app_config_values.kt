package com.jmwl.gostudio.project

private val package_segment = Regex("[a-zA-Z][a-zA-Z0-9_]*")
private const val max_version_code = 2_000_000_000L

internal fun app_name_problem(value: String): String? =
    if (value.isBlank()) "应用名称不能为空" else null

internal fun package_name_problem(value: String): String? {
    val segments = value.trim().split('.')
    if (segments.size == 1 && segments[0].isEmpty()) return null
    if (segments.size < 2 || segments.any { !package_segment.matches(it) }) {
        return "包名要像 com.example.app 这样,每一段以字母开头"
    }
    return null
}

internal fun version_name_problem(value: String): String? =
    if (value.isBlank()) "版本名不能为空" else null

internal fun version_code_problem(value: String): String? {
    val code = value.trim().toLongOrNull() ?: return "版本号要是整数"
    if (code !in 1..max_version_code) return "版本号要在 1 到 $max_version_code 之间"
    return null
}
