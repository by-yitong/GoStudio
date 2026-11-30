package com.gostudio.learn

import com.jmwl.gostudio.pluginapi.Storage

/**
 * 学习进度持久化（移植自 CodeAssist LearnBackend 的进度部分）：
 * - learn.completed.<lesson_id> = 已完成 step id 集合（逗号分隔）
 * - learn.resume.lesson / learn.resume.step = 断点
 */
class learn_progress(
    private val storage: Storage,
    private val catalog: learn_catalog = learn_catalog.builtin_only
) {

    private companion object {
        const val KEY_RESUME_LESSON = "learn.resume.lesson"
        const val KEY_RESUME_STEP = "learn.resume.step"
    }

    /** 某课已完成的 step id 集合。 */
    fun completed_steps(lesson_id: String): Set<String> =
        storage["learn.completed.$lesson_id"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()

    fun mark_step_complete(lesson_id: String, step_id: String) {
        val current = completed_steps(lesson_id).toMutableSet()
        if (current.add(step_id)) {
            storage.set("learn.completed.$lesson_id", current.joinToString(","))
        }
    }

    /** 记录断点（打开某课时调用）。 */
    fun record_resume(lesson_id: String, step_index: Int) {
        storage.set(KEY_RESUME_LESSON, lesson_id)
        storage.set(KEY_RESUME_STEP, step_index.toString())
    }

    data class resume_point(
        val lesson_id: String,
        val step_index: Int,
        val lesson_title: String,
        val track_title: String,
        /** 该课完成度 0..1。 */
        val fraction: Float
    )

    fun resume(): resume_point? {
        val lesson_id = storage[KEY_RESUME_LESSON] ?: return null
        val found = catalog.find_lesson(lesson_id) ?: return null
        val (track, lesson) = found
        val last = (lesson.steps.size - 1).coerceAtLeast(0)
        val step = (storage[KEY_RESUME_STEP]?.toIntOrNull() ?: 0).coerceIn(0, last)
        val done = completed_steps(lesson_id).count { id -> lesson.steps.any { it.id == id } }
        val fraction = if (lesson.steps.isEmpty()) 0f else done.toFloat() / lesson.steps.size
        return resume_point(lesson_id, step, lesson.title, track.title, fraction)
    }
}
