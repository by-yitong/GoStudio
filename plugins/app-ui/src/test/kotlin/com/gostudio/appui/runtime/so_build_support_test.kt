package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class so_build_support_test {

    @Test
    fun `cgo environment locks in the zig cross compile recipe`() {
        val env = so_build_support.cgo_build_environment(
            sysroot_guest_dir = "/home/gostudio/.ndk-sysroot",
            zig_cache_guest_dir = "/home/gostudio/.cache/zig"
        )

        assertThat(env["CGO_ENABLED"]).isEqualTo("1")
        assertThat(env["CC"]).isEqualTo("zig cc -target aarch64-linux-android -fno-sanitize=undefined")
        assertThat(env["ZIG_GLOBAL_CACHE_DIR"]).isEqualTo("/home/gostudio/.cache/zig")

        val cflags = env["CGO_CFLAGS"]!!
        assertThat(cflags).contains("-isystem /home/gostudio/.ndk-sysroot/usr/include")
        assertThat(cflags).contains("-isystem /home/gostudio/.ndk-sysroot/usr/include/aarch64-linux-android")

        val ldflags = env["CGO_LDFLAGS"]!!
        assertThat(ldflags).startsWith("-nostdlib")
        assertThat(Regex("\\s-l[a-zA-Z]").containsMatchIn(ldflags)).isFalse()
        assertThat(ldflags).doesNotContain("crtbegin_so")
        assertThat(ldflags).doesNotContain("crtend_so")
        val lib_dir = "/home/gostudio/.ndk-sysroot/usr/lib/aarch64-linux-android"
        for (lib in listOf("libc.so", "libdl.so", "libm.so", "liblog.so")) {
            assertThat(ldflags).contains("$lib_dir/$lib")
        }
    }

    @Test
    fun `build tags merge with so tag into single argument`() {
        assertThat(so_build_support.append_build_tag("", "so")).isEqualTo("so")
        assertThat(so_build_support.append_build_tag("foo", "so")).isEqualTo("foo,so")
        assertThat(so_build_support.append_build_tag("foo,so", "so")).isEqualTo("foo,so")
        assertThat(so_build_support.append_build_tag("foo bar", "so")).isEqualTo("foo,bar,so")
        assertThat(so_build_support.append_build_tag("foo,,bar", "so")).isEqualTo("foo,bar,so")
    }
}
