package com.gostudio.git

internal data class git_progress(val stage: String, val percent: Int)

internal val git_progress_titles = listOf(
    "receiving" to "Receiving objects",
    "resolving" to "Resolving deltas",
    "counting" to "Counting objects",
    "compressing" to "Compressing objects",
    "writing" to "Writing objects"
)

internal fun parse_git_progress(segment: String): git_progress? {
    val text = segment.trim()
    for ((stage, title) in git_progress_titles) {
        if (!text.startsWith("$title:")) continue
        val digits = text.substringAfter(':').trim().takeWhile { it.isDigit() }
        if (digits.isEmpty()) continue
        return git_progress(stage, digits.toInt().coerceIn(0, 100))
    }
    return null
}

internal fun clone_progress_percent(progress: git_progress): Int = when (progress.stage) {
    "receiving" -> 15 + progress.percent * 55 / 100
    "resolving" -> 70 + progress.percent * 18 / 100
    else -> progress.percent * 15 / 100
}

internal fun git_progress_label(progress: git_progress): String {
    val name = when (progress.stage) {
        "receiving" -> "接收对象"
        "resolving" -> "解析增量"
        "counting" -> "统计对象"
        "compressing" -> "压缩对象"
        "writing" -> "发送对象"
        else -> return ""
    }
    return "$name ${progress.percent}%"
}
