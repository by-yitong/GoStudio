package com.gostudio.appui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class app_ui_build_log_test {

    @Test
    fun `环境摘要只列主要变量,按固定顺序`() {
        val summary = build_env_summary(
            mapOf(
                "CGO_ENABLED" to "1",
                "GOARCH" to "arm64",
                "CGO_CFLAGS" to "-target aarch64-linux-android",
                "GOOS" to "android",
                "CC" to "zig cc"
            )
        )

        assertThat(summary).isEqualTo("GOOS=android GOARCH=arm64 CGO_ENABLED=1 CC=zig cc")
    }

    @Test
    fun `没有要显示的环境变量时摘要是空串`() {
        assertThat(build_env_summary(emptyMap())).isEmpty()
        assertThat(build_env_summary(mapOf("PATH" to "/bin"))).isEmpty()
    }

    @Test
    fun `用时按长短挑单位`() {
        assertThat(elapsed_text(620_000_000L)).isEqualTo("620 毫秒")
        assertThat(elapsed_text(3_346_000_000L)).isEqualTo("3.3 秒")
        assertThat(elapsed_text(12_040_000_000L)).isEqualTo("12.0 秒")
        assertThat(elapsed_text(75_500_000_000L)).isEqualTo("1 分 15 秒")
    }

    @Test
    fun `错误流里的下载进度和警告不算错误`() {
        assertThat(go_stderr_is_error("go: downloading github.com/go-playground/assert/v2 v2.2.0")).isFalse()
        assertThat(go_stderr_is_error("go: finding module for package golang.org/x/tools/go/gcexportdata")).isFalse()
        assertThat(go_stderr_is_error("go: extracting github.com/stretchr/testify v1.8.4")).isFalse()
        assertThat(go_stderr_is_error("go: finding module for package github.com/pkg/errors")).isFalse()
        assertThat(go_stderr_is_error("go: found github.com/pkg/errors in github.com/pkg/errors v0.9.1")).isFalse()
        assertThat(go_stderr_is_error("go: warning: 'go get' is no longer supported outside a module")).isFalse()
        assertThat(go_stderr_is_error("warning: something looks odd")).isFalse()
    }

    @Test
    fun `错误流里的其他内容仍然算错误`() {
        assertThat(go_stderr_is_error("./main.go:12:2: undefined: fmt")).isTrue()
        assertThat(go_stderr_is_error("# github.com/gin-gonic/gin")).isTrue()
        assertThat(go_stderr_is_error("clang: error: linker command failed")).isTrue()
        assertThat(go_stderr_is_error("")).isTrue()
    }
}
