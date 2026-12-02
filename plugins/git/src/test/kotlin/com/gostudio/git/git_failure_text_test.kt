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

        assertThat(git_failure_summary(output)).isEqualTo("cannot update ref 'refs/heads/master'")
    }

    @Test
    fun `pushing to a folder on the phone is refused up front`() {
        val message = git_push_unavailable_message("/home/gostudio/repos/bare.git")

        assertThat(message).contains("/home/gostudio/repos/bare.git")
        assertThat(message).contains("拉取不受影响")
        assertThat(git_push_unavailable_message("file:///home/gostudio/repos/bare.git")).isNotNull()
        assertThat(git_push_unavailable_message("../shared/repo.git")).isNotNull()
        assertThat(git_push_unavailable_message("https://github.com/user/repo.git")).isNull()
        assertThat(git_push_unavailable_message("git@github.com:user/repo.git")).isNull()
        assertThat(git_push_unavailable_message("ssh://git@github.com/user/repo.git")).isNull()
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

    @Test
    fun `the failures people run into come with what to do next`() {
        assertThat(git_failure_message("推送失败", "! [rejected] master -> master (fetch first)"))
            .isEqualTo("推送失败：! [rejected] master -> master (fetch first)（远程有你本地没有的提交，先拉取再推送）")
        assertThat(git_failure_message("推送失败", "Authentication failed for 'https://github.com/user/repo.git/'"))
            .contains("（到「设置 → Git」里检查登录方式）")
        assertThat(
            git_failure_message("拉取失败", "unable to access 'https://github.com/user/repo.git/': Could not resolve host: github.com")
        ).contains("填代理")
        assertThat(
            git_failure_message("拉取失败", "Your local changes to the following files would be overwritten by merge:")
        ).contains("（先提交或贮藏这些改动）")
    }

    @Test
    fun `fetching and pulling say what happened`() {
        assertThat(git_fetch_notice("")).isEqualTo("远程没有新提交")
        assertThat(git_fetch_notice(" * [new branch]      dev        -> origin/dev")).isEqualTo("已获取远程的更新")

        assertThat(git_pull_notice("Already up to date.")).isEqualTo("已是最新")
        assertThat(git_pull_notice("Updating 493cf12..fc25d89\nFast-forward\n main.go | 1 +")).isEqualTo("已拉取并合并")
    }
}
