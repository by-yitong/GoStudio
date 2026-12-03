package com.jmwl.gostudio.lsp

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class guest_paths_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file(relative: String): File = File(tmp.root, relative).apply {
        parentFile.mkdirs()
        writeText("x")
    }

    @Test
    fun `paths from the language server are resolved to files the app can read`() {
        val stdlib = file("home/gostudio/alpine-rootfs/usr/lib/go/src/fmt/print.go")
        val project = file("home/gostudio/projects/demo/main.go")
        val module = file("home/go/pkg/mod/github.com/pkg/errors@v0.9.1/errors.go")

        assertThat(guest_paths.host_file("/usr/lib/go/src/fmt/print.go", tmp.root)).isEqualTo(stdlib)
        assertThat(guest_paths.host_file("file:///home/gostudio/projects/demo/main.go", tmp.root)).isEqualTo(project)
        assertThat(guest_paths.host_file("/home/go/pkg/mod/github.com/pkg/errors@v0.9.1/errors.go", tmp.root)).isEqualTo(module)
        assertThat(guest_paths.host_file("/usr/lib/go/src/fmt/missing.go", tmp.root)).isNull()
        assertThat(guest_paths.host_file("/home/../secret", tmp.root)).isNull()
        assertThat(guest_paths.host_file("main.go", tmp.root)).isNull()
    }

    @Test
    fun `files outside the project that the app can read are described the way the language server sees them`() {
        assertThat(guest_paths.guest_path(file("home/gostudio/alpine-rootfs/usr/lib/go/src/fmt/print.go"), tmp.root))
            .isEqualTo("/usr/lib/go/src/fmt/print.go")
        assertThat(guest_paths.guest_path(file("home/go/pkg/mod/x/y.go"), tmp.root)).isEqualTo("/home/go/pkg/mod/x/y.go")
        assertThat(guest_paths.guest_path(file("home/gostudio/projects/demo/main.go"), tmp.root)).isNull()
        assertThat(guest_paths.guest_path(file("cache/other.txt"), tmp.root)).isNull()
        assertThat(guest_paths.guest_path(File("/somewhere/else.txt"), tmp.root)).isNull()
    }

    @Test
    fun `standard library and dependency files get a short description`() {
        assertThat(guest_paths.describe("/usr/lib/go/src/fmt/print.go")).isEqualTo("标准库 fmt/print.go")
        assertThat(guest_paths.describe("/usr/local/go/src/runtime/runtime2.go")).isEqualTo("标准库 runtime/runtime2.go")
        assertThat(guest_paths.describe("/home/go/pkg/mod/github.com/pkg/errors@v0.9.1/errors.go"))
            .isEqualTo("依赖 github.com/pkg/errors v0.9.1/errors.go")
        assertThat(guest_paths.describe("/home/gostudio/other/main.go")).isEqualTo("/home/gostudio/other/main.go")
    }
}
