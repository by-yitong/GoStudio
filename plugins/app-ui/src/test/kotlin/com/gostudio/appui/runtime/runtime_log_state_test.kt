package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class runtime_log_state_test {
    @Test
    fun `log lines are classified by their wording`() {
        assertThat(runtime_log_level_of("已启动 app1")).isEqualTo(runtime_log_level.NORMAL)
        assertThat(runtime_log_level_of("print: hello")).isEqualTo(runtime_log_level.NORMAL)
        assertThat(runtime_log_level_of("警告: set_text 找不到控件 \"tv\"")).isEqualTo(runtime_log_level.WARNING)
        assertThat(runtime_log_level_of("warning: deprecated")).isEqualTo(runtime_log_level.WARNING)
        assertThat(runtime_log_level_of("错误: 页面布局不存在: x.xml")).isEqualTo(runtime_log_level.ERROR)
        assertThat(runtime_log_level_of("网络图片加载失败: timeout")).isEqualTo(runtime_log_level.ERROR)
        assertThat(runtime_log_level_of("panic: goroutine")).isEqualTo(runtime_log_level.ERROR)
        assertThat(runtime_log_level_of("java.lang.IllegalStateException")).isEqualTo(runtime_log_level.ERROR)
    }

    @Test
    fun `while the panel is closed new lines are counted and problems turn the badge red`() {
        val state = runtime_log_state(open = true)
        state.hide()

        state.append("第一行")
        state.append("第二行")
        assertThat(state.open).isFalse()
        assertThat(state.unseen).isEqualTo(2)
        assertThat(state.unseen_has_problem).isFalse()

        state.append("警告: 有点不对")
        assertThat(state.unseen).isEqualTo(3)
        assertThat(state.unseen_has_problem).isTrue()

        state.show()
        assertThat(state.open).isTrue()
        assertThat(state.unseen).isEqualTo(0)
        assertThat(state.unseen_has_problem).isFalse()
        assertThat(state.lines.map { it.text }).containsExactly("第一行", "第二行", "警告: 有点不对").inOrder()

        state.append("第三行")
        assertThat(state.unseen).isEqualTo(0)
    }

    @Test
    fun `a panel opened after plain output has no red badge`() {
        val state = runtime_log_state(open = true)
        state.hide()
        state.append("普通输出")

        state.hide()
        assertThat(state.unseen_has_problem).isFalse()
    }

    @Test
    fun `clearing empties the log and the unseen count`() {
        val state = runtime_log_state(open = true)
        state.hide()
        state.append("旧日志")
        state.append("错误: 旧的")

        state.clear()

        assertThat(state.lines).isEmpty()
        assertThat(state.unseen).isEqualTo(0)
        assertThat(state.unseen_has_problem).isFalse()
    }

    @Test
    fun `the log keeps only the most recent lines`() {
        val state = runtime_log_state(open = true)

        repeat(450) { state.append("行 $it") }

        assertThat(state.lines.size).isEqualTo(400)
        assertThat(state.lines.first().text).isEqualTo("行 50")
        assertThat(state.lines.last().text).isEqualTo("行 449")
    }

    @Test
    fun `opening and closing the panel is reported so the next run can start the same way`() {
        val remembered = mutableListOf<Boolean>()
        val state = runtime_log_state(open = false) { remembered += it }

        state.show()
        state.hide()

        assertThat(remembered).containsExactly(true, false).inOrder()
    }
}
