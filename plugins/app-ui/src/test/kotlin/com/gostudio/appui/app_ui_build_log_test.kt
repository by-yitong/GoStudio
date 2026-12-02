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
}
