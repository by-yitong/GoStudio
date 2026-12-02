package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class git_progress_test {

    @Test
    fun `git progress lines are recognised for each stage`() {
        assertThat(parse_git_progress("Receiving objects:  45% (12/27), 1.20 MiB | 500.00 KiB/s")).isEqualTo(
            git_progress("receiving", 45)
        )
        assertThat(parse_git_progress("Resolving deltas: 100% (2/2), done.")).isEqualTo(git_progress("resolving", 100))
        assertThat(parse_git_progress("Counting objects: 3\r")).isEqualTo(git_progress("counting", 3))
        assertThat(parse_git_progress("Compressing objects:  50% (1/2)")).isEqualTo(git_progress("compressing", 50))
    }

    @Test
    fun `other lines are not progress`() {
        assertThat(parse_git_progress("remote: Enumerating objects: 5, done.")).isNull()
        assertThat(parse_git_progress("remote: Counting objects: 100% (5/5), done.")).isNull()
        assertThat(parse_git_progress("Cloning into 'repo'...")).isNull()
        assertThat(parse_git_progress("Receiving objects: not a number")).isNull()
        assertThat(parse_git_progress("")).isNull()
    }

    @Test
    fun `clone percent moves from downloading to resolving and never goes backwards`() {
        assertThat(clone_progress_percent(git_progress("counting", 100))).isEqualTo(15)
        assertThat(clone_progress_percent(git_progress("receiving", 0))).isEqualTo(15)
        assertThat(clone_progress_percent(git_progress("receiving", 50))).isEqualTo(42)
        assertThat(clone_progress_percent(git_progress("receiving", 100))).isEqualTo(70)
        assertThat(clone_progress_percent(git_progress("resolving", 0))).isEqualTo(70)
        assertThat(clone_progress_percent(git_progress("resolving", 100))).isEqualTo(88)
    }

    @Test
    fun `labels name the stage in Chinese`() {
        assertThat(git_progress_label(git_progress("receiving", 45))).isEqualTo("接收对象 45%")
        assertThat(git_progress_label(git_progress("resolving", 100))).isEqualTo("解析增量 100%")
        assertThat(git_progress_label(git_progress("other", 1))).isEmpty()
    }
}
