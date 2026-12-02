package com.jmwl.gostudio.ui.screens.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class editor_process_line_test {

    @Test
    fun `stream tags are removed and the stream is remembered`() {
        assertThat(editor_process_line("[OUT] -- go build")).isEqualTo("go build" to false)
        assertThat(editor_process_line("[ERR] -- go: downloading golang.org/x/sys v0.1.0")).isEqualTo(
            "go: downloading golang.org/x/sys v0.1.0" to true
        )
        assertThat(editor_process_line("\r[ERR] -- Receiving objects:  45%")).isEqualTo("Receiving objects:  45%" to true)
        assertThat(editor_process_line("[ERR] --flag-like text")).isEqualTo("--flag-like text" to true)
        assertThat(editor_process_line("plain line without tags")).isEqualTo("plain line without tags" to false)
    }

    @Test
    fun `downloading progress on the error stream is a normal line`() {
        assertThat(editor_process_line_level("go: downloading github.com/bytedance/gopkg v0.1.3", from_stderr = true))
            .isEqualTo(editor_output_line_level.NORMAL)
        assertThat(editor_process_line_level("go: finding module for package golang.org/x/tools/go/gcexportdata", from_stderr = true))
            .isEqualTo(editor_output_line_level.NORMAL)
        assertThat(editor_process_line_level("go: found github.com/pkg/errors in github.com/pkg/errors v0.9.1", from_stderr = true))
            .isEqualTo(editor_output_line_level.NORMAL)
    }

    @Test
    fun `progress lines win over the error keyword hidden in a package path`() {
        assertThat(editor_process_line_level("go: finding module for package github.com/pkg/errors", from_stderr = true))
            .isEqualTo(editor_output_line_level.NORMAL)
        assertThat(editor_process_line_level("go: downloading github.com/pkg/errors v0.9.1", from_stderr = true))
            .isEqualTo(editor_output_line_level.NORMAL)
        assertThat(editor_process_line_level("go: gstest imports", from_stderr = true)).isEqualTo(editor_output_line_level.ERROR)
    }

    @Test
    fun `real errors from the error stream stay errors even without a keyword`() {
        assertThat(editor_process_line_level("./main.go:12:2: undefined: fmt", from_stderr = true))
            .isEqualTo(editor_output_line_level.ERROR)
        assertThat(editor_process_line_level("Receiving objects:  45%", from_stderr = false))
            .isEqualTo(editor_output_line_level.NORMAL)
    }

    @Test
    fun `keywords and warnings keep their colours on either stream`() {
        assertThat(editor_process_line_level("go: example.test/pkg: build failed", from_stderr = false)).isEqualTo(editor_output_line_level.ERROR)
        assertThat(editor_process_line_level("构建完成", from_stderr = false)).isEqualTo(editor_output_line_level.NORMAL)
        assertThat(editor_process_line_level("panic: runtime error", from_stderr = false)).isEqualTo(editor_output_line_level.ERROR)
        assertThat(editor_process_line_level("go: warning: no tests to run", from_stderr = true)).isEqualTo(editor_output_line_level.WARNING)
        assertThat(editor_process_line_level("warning: unused variable", from_stderr = true)).isEqualTo(editor_output_line_level.WARNING)
        assertThat(editor_process_line_level("ok  \texample.com/pkg\t0.012s", from_stderr = false)).isEqualTo(editor_output_line_level.NORMAL)
    }
}
