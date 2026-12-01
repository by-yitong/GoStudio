package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class go_directive_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `go directive is raised to the installed toolchain and never lowered or raised above it`() {
        assertThat(raised_go_version("1.21", "1.26.4")).isEqualTo("1.26")
        assertThat(raised_go_version("1.9", "go1.26")).isEqualTo("1.26")
        assertThat(raised_go_version(" 1.21 ", "1.26rc1")).isEqualTo("1.26")
        assertThat(raised_go_version("1.26.1", "1.26.4")).isNull()
        assertThat(raised_go_version("1.27", "1.26.4")).isNull()
        assertThat(raised_go_version("1.26", "1.26")).isNull()
        assertThat(raised_go_version(null, "1.26.4")).isNull()
        assertThat(raised_go_version("1.21", null)).isNull()
        assertThat(raised_go_version("1.21", "")).isNull()
        assertThat(raised_go_version("1.21", "unknown")).isNull()
    }

    @Test
    fun `the directive is found on a line of its own`() {
        assertThat(go_directive_version("module m\n\ngo 1.21\n")).isEqualTo("1.21")
        assertThat(go_directive_version("module m\n\ngo 1.26 // note\r\n")).isEqualTo("1.26")
        assertThat(go_directive_version("module m\n// go 1.21\n")).isNull()
        assertThat(go_directive_version("module m\n\tgolang.org/x/tools v1.0.0\n")).isNull()
        assertThat(go_directive_version("module m\ngoquery v1.0.0\n")).isNull()
        assertThat(go_directive_version("")).isNull()
    }

    @Test
    fun `rewriting keeps everything else in the file`() {
        val go_mod = "module example.com/app\n\ngo 1.21 // note\n\nrequire (\n\tgithub.com/x/y v1.0.0\n)\n\nreplace a => ./a\n"

        assertThat(with_go_version(go_mod, "1.26"))
            .isEqualTo("module example.com/app\n\ngo 1.26 // note\n\nrequire (\n\tgithub.com/x/y v1.0.0\n)\n\nreplace a => ./a\n")
    }

    @Test
    fun `a new project is raised to the installed toolchain and left alone afterwards`() {
        val project = tmp.newFolder("app")
        val go_mod = File(project, "go.mod")
        go_mod.writeText("module app\n\ngo 1.21\n")
        File(project, "sdk").mkdirs()
        File(project, "sdk/go.mod").writeText("module app/sdk\n\ngo 1.21\n")

        assertThat(raise_go_directive(project, "1.26.4")).isEqualTo("1.26")

        assertThat(go_mod.readText()).isEqualTo("module app\n\ngo 1.26\n")
        assertThat(File(project, "sdk/go.mod").readText()).isEqualTo("module app/sdk\n\ngo 1.21\n")
        assertThat(project.list()!!.toList()).containsExactly("go.mod", "sdk")
        assertThat(raise_go_directive(project, "1.26.4")).isNull()
        assertThat(raise_go_directive(project, "1.25.9")).isNull()
    }

    @Test
    fun `projects without a go directive or without go mod are left alone`() {
        assertThat(raise_go_directive(tmp.newFolder("empty"), "1.26.4")).isNull()
        val nested = tmp.newFolder("nested")
        File(nested, "go.mod").writeText("module nested\n")
        assertThat(raise_go_directive(nested, "1.26.4")).isNull()
        assertThat(File(nested, "go.mod").readText()).isEqualTo("module nested\n")
    }
}
