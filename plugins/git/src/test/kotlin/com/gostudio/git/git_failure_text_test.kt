package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class git_failure_text_test {

    @Test
    fun `a rejected push names the branch rule that refused it`() {
        val output = """
            To https://github.com/user/repo.git
             ! [rejected]        master -> master (fetch first)
            error: failed to push some refs to 'https://github.com/user/repo.git'
            hint: Updates were rejected because the remote contains work that you do not
            hint: have locally.
        """.trimIndent()

        assertThat(git_failure_summary(output)).isEqualTo("! [rejected]        master -> master (fetch first)")
    }

    @Test
    fun `authentication and network failures drop the fatal prefix`() {
        assertThat(git_failure_summary("fatal: Authentication failed for 'https://github.com/user/repo.git/'"))
            .isEqualTo("Authentication failed for 'https://github.com/user/repo.git/'")
        assertThat(
            git_failure_summary("fatal: unable to access 'https://github.com/user/repo.git/': Could not resolve host: github.com")
        ).contains("Could not resolve host: github.com")
    }

    @Test
    fun `a complaint from the remote wins over the local summary`() {
        val output = """
            remote: error: cannot update ref 'refs/heads/master'
            To /home/gostudio/repos/bare.git
             ! [remote rejected] master -> master (invalid new value provided)
            error: failed to push some refs to '/home/gostudio/repos/bare.git'
        """.trimIndent()

        assertThat(git_failure_summary(output)).isEqualTo("error: cannot update ref 'refs/heads/master'")
    }

    @Test
    fun `the last line is used when git does not label its reason`() {
        assertThat(git_failure_summary("Doing something\nEverything went wrong\n")).isEqualTo("Everything went wrong")
        assertThat(git_failure_summary("hint: nothing useful\n")).isEmpty()
        assertThat(git_failure_summary("")).isEmpty()
    }

    @Test
    fun `the message asks for the log only when no reason is known`() {
        assertThat(git_failure_message("推送失败", "")).isEqualTo("推送失败，请查看日志")
        assertThat(git_failure_message("推送失败", "  ")).isEqualTo("推送失败，请查看日志")
        assertThat(git_failure_message("提交失败", "unable to auto-detect email address"))
            .isEqualTo("提交失败：unable to auto-detect email address")
    }
}
