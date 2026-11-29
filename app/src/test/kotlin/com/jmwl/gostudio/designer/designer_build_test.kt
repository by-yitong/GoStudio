package com.jmwl.gostudio.designer

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** 设计器里「运行」的构建日志：哪些行算错误（决定标红、构建完要不要自动展开日志），以及构建状态怎么变。 */
class designer_build_test {

    @Test
    fun `go compile errors are recognized even without the word error`() {
        assertThat(build_line_level_of("# hello")).isEqualTo(build_line_level.NORMAL)
        assertThat(build_line_level_of("./main.go:7:2: undefined: x")).isEqualTo(build_line_level.ERROR)
        assertThat(build_line_level_of("/home/go/proj/main.go:12: declared and not used: y")).isEqualTo(build_line_level.ERROR)
        assertThat(build_line_level_of("go.mod:3: no required module provides package x")).isEqualTo(build_line_level.ERROR)
        assertThat(build_line_level_of("main.go: syntax error: unexpected }")).isEqualTo(build_line_level.ERROR)
    }

    @Test
    fun `plain output stays normal and warnings are told from errors`() {
        assertThat(build_line_level_of("正在构建…")).isEqualTo(build_line_level.NORMAL)
        assertThat(build_line_level_of("package main")).isEqualTo(build_line_level.NORMAL)
        assertThat(build_line_level_of("warning: something looks off")).isEqualTo(build_line_level.WARNING)
        assertThat(build_line_level_of("警告: 旧写法")).isEqualTo(build_line_level.WARNING)
        assertThat(build_line_level_of("错误: 找不到文件")).isEqualTo(build_line_level.ERROR)
        assertThat(build_line_level_of("链接失败")).isEqualTo(build_line_level.ERROR)
        assertThat(build_line_level_of("panic: runtime error")).isEqualTo(build_line_level.ERROR)
        assertThat(build_line_level_of("build failed")).isEqualTo(build_line_level.ERROR)
    }

    @Test
    fun `a failed build is flagged until its log has been seen`() {
        val state = designer_build_state()

        state.reset()
        state.running = true
        state.append("正在构建…")
        state.append("./main.go:7:2: undefined: x")
        assertThat(state.lines.map { it.level }).containsExactly(build_line_level.NORMAL, build_line_level.ERROR).inOrder()

        state.finish(success = false)
        assertThat(state.running).isFalse()
        assertThat(state.failed).isTrue()
        assertThat(state.failure_unseen).isTrue()

        state.failure_unseen = false
        assertThat(state.failed).isTrue()

        state.finish(success = true)
        assertThat(state.failed).isFalse()
        assertThat(state.failure_unseen).isFalse()
    }

    @Test
    fun `a new build starts from an empty log`() {
        val state = designer_build_state()
        state.append("旧输出")
        state.finish(success = false)

        state.reset()
        state.running = true

        assertThat(state.lines).isEmpty()
        assertThat(state.failed).isFalse()
        assertThat(state.failure_unseen).isFalse()
    }
}
