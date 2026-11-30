package com.jmwl.gostudio.toolchain

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.activity.card_go_version
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class go_release_version_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `the version is read from the first line of GOROOT VERSION`() {
        assertThat(go_version_of_release_file("go1.26.3\ntime 2026-10-14T12:00:00Z\n")).isEqualTo("1.26.3")
        assertThat(go_version_of_release_file("go1.26\n")).isEqualTo("1.26")
        assertThat(go_version_of_release_file("  go1.21.13\n")).isEqualTo("1.21.13")
        assertThat(go_version_of_release_file("go1.26rc1\ntime 2026\n")).isEqualTo("1.26rc1")
    }

    @Test
    fun `text that is not a release is not a version`() {
        assertThat(go_version_of_release_file("")).isEmpty()
        assertThat(go_version_of_release_file("devel +abc123 Tue Nov 3\n")).isEmpty()
        assertThat(go_version_of_release_file("gopher\n")).isEmpty()
    }

    @Test
    fun `the installed version comes from the release file, else from the versioned folder name`() {
        val rootfs = tmp.newFolder("rootfs")
        val apt_go = tmp.newFolder("rootfs", "usr", "lib", "go")
        apt_go.resolve("VERSION").writeText("go1.26.3\ntime 2026-10-14T12:00:00Z\n")

        assertThat(installed_go_version_of(rootfs, "/usr/lib/go")).isEqualTo("1.26.3")
        assertThat(installed_go_version_of(rootfs, "/usr/lib/go-1.21")).isEqualTo("1.21")
        assertThat(installed_go_version_of(rootfs, "/usr/local/go")).isEmpty()
    }

    @Test
    fun `a project card shows the installed Go, and says so when there is none`() {
        assertThat(card_go_version("1.21", "1.26.3")).isEqualTo("1.26.3")
        assertThat(card_go_version("1.21", null)).isEqualTo("未安装")
        assertThat(card_go_version("1.21", "")).isEqualTo("1.21")
        assertThat(card_go_version("", "1.26.3")).isEmpty()
        assertThat(card_go_version("", null)).isEmpty()
    }
}
