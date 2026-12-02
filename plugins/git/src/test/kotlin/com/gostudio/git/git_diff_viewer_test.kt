package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class git_diff_viewer_test {

    @Test
    fun `added and removed lines carry their mark in a separate column`() {
        assertThat(diff_line_parts("+package main")).isEqualTo("+" to "package main")
        assertThat(diff_line_parts("-old line")).isEqualTo("-" to "old line")
        assertThat(diff_line_parts("+")).isEqualTo("+" to "")
    }

    @Test
    fun `context lines leave the mark column empty so text lines up with added and removed text`() {
        assertThat(diff_line_parts(" context")).isEqualTo("" to "context")
        assertThat(diff_line_parts("  indented")).isEqualTo("" to " indented")
    }

    @Test
    fun `headers and empty lines have no mark`() {
        assertThat(diff_line_parts("@@ -1,3 +1,4 @@")).isEqualTo("" to "@@ -1,3 +1,4 @@")
        assertThat(diff_line_parts("diff --git a/x b/x")).isEqualTo("" to "diff --git a/x b/x")
        assertThat(diff_line_parts("")).isEqualTo("" to "")
    }
}
