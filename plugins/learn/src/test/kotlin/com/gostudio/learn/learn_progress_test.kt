package com.gostudio.learn

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class learn_progress_test {

    private val storage = fake_storage()
    private val progress = learn_progress(storage)

    @Test
    fun completed_steps_starts_empty() {
        assertThat(progress.completed_steps("go-hello")).isEmpty()
    }

    @Test
    fun mark_step_complete_accumulates_per_lesson() {
        progress.mark_step_complete("go-hello", "go-hello-c")
        progress.mark_step_complete("go-hello", "go-hello-i")
        progress.mark_step_complete("go-hello", "go-hello-c")

        assertThat(progress.completed_steps("go-hello")).containsExactly("go-hello-c", "go-hello-i")
        assertThat(progress.completed_steps("go-vars")).isEmpty()
    }

    @Test
    fun completed_value_is_comma_separated_string() {
        progress.mark_step_complete("go-hello", "go-hello-c")

        assertThat(storage["learn.completed.go-hello"]).isEqualTo("go-hello-c")
    }

    @Test
    fun resume_roundtrip() {
        progress.record_resume("go-hello", 2)

        val resume = progress.resume()

        assertThat(resume).isNotNull()
        assertThat(resume!!.lesson_id).isEqualTo("go-hello")
        assertThat(resume.step_index).isEqualTo(2)
        assertThat(resume.lesson_title).isEqualTo("Hello, Go")
        assertThat(resume.track_title).isEqualTo("Go 入门")
        assertThat(resume.fraction).isEqualTo(0f)
    }

    @Test
    fun resume_reads_string_step_value() {
        storage.set("learn.resume.lesson", "go-hello")
        storage.set("learn.resume.step", "1")

        assertThat(progress.resume()!!.step_index).isEqualTo(1)
    }

    @Test
    fun resume_step_coerces_into_step_range() {
        progress.record_resume("go-hello", 99)
        assertThat(progress.resume()!!.step_index).isEqualTo(2)

        progress.record_resume("go-hello", -5)
        assertThat(progress.resume()!!.step_index).isEqualTo(0)
    }

    @Test
    fun resume_without_record_is_null() {
        assertThat(progress.resume()).isNull()
    }

    @Test
    fun resume_with_unknown_lesson_is_null_but_keeps_record() {
        progress.record_resume("ghost", 1)

        assertThat(progress.resume()).isNull()
        assertThat(storage["learn.resume.lesson"]).isEqualTo("ghost")
        assertThat(storage["learn.resume.step"]).isEqualTo("1")
    }

    @Test
    fun resume_fraction_counts_completed_steps() {
        progress.mark_step_complete("go-hello", "go-hello-c")
        progress.mark_step_complete("go-hello", "go-hello-i")
        progress.record_resume("go-hello", 0)

        assertThat(progress.resume()!!.fraction).isWithin(1e-6f).of(2f / 3f)
    }

    @Test
    fun resume_ignores_stale_step_ids_for_fraction() {
        storage.set("learn.completed.go-hello", "gone,go-hello-c")
        progress.record_resume("go-hello", 0)

        assertThat(progress.resume()!!.fraction).isWithin(1e-6f).of(1f / 3f)
    }
}
