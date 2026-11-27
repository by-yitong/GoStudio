package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class builtin_toolchain_contributions_test {

    @Test
    fun `gopls 与 garble 的版本正则兼容带与不带 v 前缀的输出`() {
        val pattern = Regex(builtin_toolchain_contributions.version_pattern_with_optional_v)
        val samples = listOf(
            "golang.org/x/tools/gopls v0.16.1" to "0.16.1",
            "garble version 0.12.1" to "0.12.1",
            "v0.9.3" to "0.9.3",
            "1.22.5" to "1.22.5",
        )
        for ((output, expected) in samples) {
            val match = pattern.find(output)
            assertThat(match).isNotNull()
            assertThat(match!!.groupValues[1]).isEqualTo(expected)
        }
    }
}
