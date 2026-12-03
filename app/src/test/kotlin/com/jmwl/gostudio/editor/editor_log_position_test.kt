package com.jmwl.gostudio.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class editor_log_position_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun position(path: String, line: Int, column: Int, start: Int, end: Int) =
        editor_log_position(path, line, column, start, end)

    @Test
    fun `compiler and test output lines carry the position of the problem`() {
        assertThat(log_position_in("./main.go:10:2: undefined: foo"))
            .isEqualTo(position("./main.go", 10, 2, 0, 14))
        assertThat(log_position_in("# t7\n./internal/x/y.go:3:1: syntax error"))
            .isEqualTo(position("./internal/x/y.go", 3, 1, 5, 26))
        assertThat(log_position_in("    main_test.go:5: expected 3, got 4"))
            .isEqualTo(position("main_test.go", 5, 1, 4, 18))
        assertThat(log_position_in("\t/home/gostudio/projects/t7/main.go:12 +0x1c"))
            .isEqualTo(position("/home/gostudio/projects/t7/main.go", 12, 1, 1, 38))
        assertThat(log_position_in("layout.xml:4: missing name")).isEqualTo(position("layout.xml", 4, 1, 0, 12))
        assertThat(log_position_in("exit status 1")).isNull()
        assertThat(log_position_in("ok  \tt7\t0.012s")).isNull()
        assertThat(log_position_in("go.mod requires go >= 1.26 (running 1.24)")).isNull()
        assertThat(log_position_in("正在编译 main.go")).isNull()
    }

    @Test
    fun `the highlighted part of a line is exactly the file and its position`() {
        val text = "./internal/x/y.go:3:1: syntax error"
        val found = log_position_in(text)!!
        assertThat(text.substring(found.start, found.end)).isEqualTo("./internal/x/y.go:3:1")

        val stack = "\t/home/gostudio/projects/t7/main.go:12 +0x1c"
        val stack_position = log_position_in(stack)!!
        assertThat(stack.substring(stack_position.start, stack_position.end))
            .isEqualTo("/home/gostudio/projects/t7/main.go:12")
    }

    @Test
    fun `relative paths are looked up in the project and bare names in the whole project`() {
        val project = tmp.newFolder("t7")
        tmp.newFolder("t7", "internal", "x")
        File(project, "internal/x/y.go").writeText("package x")
        File(project, "main.go").writeText("package main")
        File(project, "only_test.go").writeText("package main")

        assertThat(
            resolve_log_position_file(log_position_in("./internal/x/y.go:3:1")!!, project, null)
        ).isEqualTo(File(project, "internal/x/y.go").absolutePath)
        assertThat(resolve_log_position_file(log_position_in("only_test.go:5:1")!!, project, null))
            .isEqualTo(File(project, "only_test.go").absolutePath)
        assertThat(resolve_log_position_file(log_position_in("/somewhere/main.go:1:2")!!, project, null))
            .isEqualTo("/somewhere/main.go")
        assertThat(resolve_log_position_file(log_position_in("missing.go:1:1")!!, project, null)).isNull()
    }

    @Test
    fun `a name that exists twice is not guessed`() {
        val project = tmp.newFolder("t7")
        tmp.newFolder("t7", "a")
        tmp.newFolder("t7", "b")
        File(project, "a/handler.go").writeText("package a")
        File(project, "b/handler.go").writeText("package b")

        assertThat(resolve_log_position_file(log_position_in("handler.go:1:1")!!, project, null)).isNull()
        assertThat(
            resolve_log_position_file(log_position_in("handler.go:1:1")!!, project, File(project, "b"))
        ).isEqualTo(File(project, "b/handler.go").absolutePath)
    }
}
