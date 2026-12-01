package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class git_change_row_labels_test {

    @Test
    fun `a file in a folder shows its name and its folder`() {
        assertThat(git_change_row_labels("bin/hhh.apk")).isEqualTo("hhh.apk" to "bin")
        assertThat(git_change_row_labels("gostudio/bridge/so.go")).isEqualTo("so.go" to "gostudio/bridge")
    }

    @Test
    fun `a file at the project root shows no folder line`() {
        assertThat(git_change_row_labels("go.mod")).isEqualTo("go.mod" to "")
    }

    @Test
    fun `a new folder at the project root keeps its slash and does not repeat itself as its own folder`() {
        assertThat(git_change_row_labels(".gostudio/")).isEqualTo(".gostudio/" to "")
    }

    @Test
    fun `a new folder inside a folder keeps its slash and shows its parent`() {
        assertThat(git_change_row_labels("assets/images/")).isEqualTo("images/" to "assets")
    }
}
