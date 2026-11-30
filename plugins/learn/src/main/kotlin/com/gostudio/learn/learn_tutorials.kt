package com.gostudio.learn

import com.jmwl.gostudio.pluginapi.Tutorial
import com.jmwl.gostudio.pluginapi.TutorialLesson
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 学习页上的全部课程轨道:学习插件自带的课程,加上其他插件在清单 tutorials 里声明的教程。 */
class learn_catalog(val builtin: List<learn_track>, val plugin: List<learn_track> = emptyList()) {

    val tracks: List<learn_track> get() = builtin + plugin

    fun find_track(track_id: String): learn_track? = tracks.firstOrNull { it.id == track_id }

    fun find_lesson(lesson_id: String): Pair<learn_track, learn_lesson>? {
        for (track in tracks) for (lesson in track.lessons) {
            if (lesson.id == lesson_id) return track to lesson
        }
        return null
    }

    companion object {
        val builtin_only = learn_catalog(learn_content.tracks)
    }
}

/** 把各个插件声明的教程读成课程轨道:文件读不到或没有内容的课跳过,一课都剩不下的教程不显示。 */
suspend fun plugin_tutorial_tracks(tutorials: List<Tutorial>): List<learn_track> = withContext(Dispatchers.IO) {
    tutorials.mapNotNull { tutorial ->
        val dir = tutorial.assets_dir?.let { runCatching { it.canonicalFile }.getOrNull() } ?: return@mapNotNull null
        val track_id = "${tutorial.owner_id}/${tutorial.id}"
        val lessons = tutorial.lessons.mapNotNull { lesson ->
            val text = read_lesson_file(dir, lesson.file) ?: return@mapNotNull null
            lesson_from_markdown(track_id, lesson, text)
        }
        if (lessons.isEmpty()) {
            null
        } else {
            learn_track(
                id = track_id,
                title = tutorial.title,
                subtitle = tutorial.summary.ifBlank { "${tutorial.owner_name} · ${lessons.size} 课" },
                accent_color = tutorial_accent(tutorial.owner_id),
                category = tutorial.category.ifBlank { tutorial.owner_name },
                lessons = lessons
            )
        }
    }
}

private fun read_lesson_file(dir: File, relative: String): String? {
    val file = runCatching { File(dir, relative).canonicalFile }.getOrNull() ?: return null
    if (!file.path.startsWith(dir.path + File.separator) || !file.isFile) return null
    return runCatching { file.readText() }.getOrNull()
}

internal fun tutorial_accent(owner_id: String): Long =
    tutorial_accents[((owner_id.hashCode() and Int.MAX_VALUE) % tutorial_accents.size)]

private val tutorial_accents = longArrayOf(0xFF00ADD8, 0xFFE0533D, 0xFF00A8A0, 0xFFD98F2B, 0xFF7A6FE0, 0xFF3E9B6A)

internal fun lesson_from_markdown(track_id: String, lesson: TutorialLesson, markdown: String): learn_lesson? {
    val sections = markdown_sections(markdown).filter { it.blocks.isNotEmpty() }
    if (sections.isEmpty()) return null
    val lesson_id = "$track_id/${lesson.id}"
    val steps = sections.mapIndexed { index, section ->
        learn_step.concept(
            id = "$lesson_id/${index + 1}",
            title = section.title ?: "第 ${index + 1} 节",
            blocks = section.blocks
        )
    }
    val plain = sections.first().blocks.filterIsInstance<learn_block.text>().firstOrNull()?.md ?: lesson.title
    val characters = sections.sumOf { section -> section.blocks.sumOf { block -> block_text_length(block) } }
    return learn_lesson(
        id = lesson_id,
        title = lesson.title,
        summary = plain_summary(plain),
        est_minutes = (characters / 350).coerceIn(1, 20),
        steps = steps
    )
}

private fun block_text_length(block: learn_block): Int = when (block) {
    is learn_block.text -> block.md.length
    is learn_block.code -> block.src.length / 2
    is learn_block.callout -> block.text.length
}

internal fun plain_summary(text: String, max: Int = 40): String {
    val plain = text.replace("**", "").replace("`", "").replace('\n', ' ').trim()
    return if (plain.length <= max) plain else plain.take(max - 1) + "…"
}

internal class markdown_section(val title: String?, val blocks: List<learn_block>)

/**
 * 教程用的 Markdown 子集:`#`、`##`、`###` 标题各开一节,段落支持 **粗体** 和 `行内代码`,
 * "- " 开头的是列表项,``` 围起来的是代码块,"> " 开头的是提示框(以「提示」「注意」开头决定样式)。
 */
internal fun markdown_sections(markdown: String): List<markdown_section> {
    val sections = mutableListOf<markdown_section>()
    var title: String? = null
    var blocks = mutableListOf<learn_block>()
    val paragraph = StringBuilder()
    val code = StringBuilder()
    val quote = mutableListOf<String>()
    var in_code = false

    fun flush_paragraph() {
        if (paragraph.isNotBlank()) blocks += learn_block.text(paragraph.toString().trim())
        paragraph.setLength(0)
    }

    fun flush_quote() {
        if (quote.isNotEmpty()) blocks += callout_of(quote.joinToString("\n"))
        quote.clear()
    }

    fun flush_section() {
        flush_paragraph()
        flush_quote()
        if (blocks.isNotEmpty()) sections += markdown_section(title, blocks.toList())
        blocks = mutableListOf()
        title = null
    }

    for (raw in markdown.lineSequence()) {
        val line = raw.trimEnd()
        val trimmed = line.trimStart()
        when {
            in_code -> if (trimmed.startsWith("```")) {
                blocks += learn_block.code(code.toString().trim())
                code.setLength(0)
                in_code = false
            } else {
                code.append(line).append('\n')
            }
            trimmed.startsWith("```") -> {
                flush_paragraph()
                flush_quote()
                in_code = true
            }
            trimmed.startsWith("#") -> {
                flush_paragraph()
                flush_quote()
                if (blocks.isNotEmpty()) {
                    sections += markdown_section(title, blocks.toList())
                    blocks = mutableListOf()
                }
                title = trimmed.trimStart('#').trim()
            }
            trimmed.startsWith(">") -> {
                flush_paragraph()
                quote += trimmed.removePrefix(">").trim()
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                flush_paragraph()
                flush_quote()
                blocks += learn_block.text("• " + trimmed.substring(2).trim())
            }
            line.isBlank() -> {
                flush_paragraph()
                flush_quote()
            }
            else -> {
                flush_quote()
                if (paragraph.isNotEmpty()) paragraph.append('\n')
                paragraph.append(trimmed)
            }
        }
    }
    if (in_code) blocks += learn_block.code(code.toString().trim())
    flush_section()
    return sections
}

internal fun callout_of(text: String): learn_block.callout {
    val kind = when {
        listOf("提示", "小技巧", "建议").any { text.startsWith(it) } -> "tip"
        listOf("注意", "警告", "小心").any { text.startsWith(it) } -> "warn"
        else -> "note"
    }
    return learn_block.callout(kind, text)
}
