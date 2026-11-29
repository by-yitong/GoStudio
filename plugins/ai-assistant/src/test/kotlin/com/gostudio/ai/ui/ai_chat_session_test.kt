package com.gostudio.ai.ui

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.Diagnostic
import com.jmwl.gostudio.pluginapi.DiagnosticSeverity
import org.junit.Test

/** explain / fix 预填请求的提示词构造 + 预填「只发一次」判定 */
class ai_chat_session_test {

    @Test
    fun `explain prompt matches legacy wording`() {
        assertThat(ai_explain_prompt("val x = 1"))
            .isEqualTo("请解释这段代码：\n```\nval x = 1\n```")
    }

    @Test
    fun `explain prompt truncates selection at 2000 chars`() {
        val long_selection = "a".repeat(2500)
        val prompt = ai_explain_prompt(long_selection)!!
        assertThat(prompt).isEqualTo("请解释这段代码：\n```\n${"a".repeat(2000)}\n```")
        assertThat(prompt.contains("a".repeat(2001))).isFalse()
    }

    @Test
    fun `explain prompt rejects blank selection`() {
        assertThat(ai_explain_prompt("")).isNull()
        assertThat(ai_explain_prompt("   \n\t")).isNull()
    }

    @Test
    fun `fix diagnostics prompt matches legacy wording`() {
        val diagnostics = listOf(
            Diagnostic(file = "main.go", line = 5, column = 2, severity = DiagnosticSeverity.ERROR, message = "undefined: foo", source = "gopls"),
            Diagnostic(file = "main.go", line = 9, column = 1, severity = DiagnosticSeverity.WARNING, message = "unused variable\nsecond line", source = "gopls"),
            Diagnostic(file = "main.go", line = 12, column = 3, severity = DiagnosticSeverity.INFO, message = "hint", source = "gopls")
        )
        assertThat(ai_fix_diagnostics_prompt("main.go", diagnostics)).isEqualTo(
            "请修复 main.go 中的所有诊断问题（可直接读写项目文件），逐条修复后说明改动：\n" +
                "- 错误 行5: undefined: foo\n" +
                "- 警告 行9: unused variable\n" +
                "- 信息 行12: hint"
        )
    }

    @Test
    fun `fix diagnostics prompt keeps one-based line without shifting`() {
        val diagnostics = listOf(
            Diagnostic(file = "main.go", line = 1, column = 1, severity = DiagnosticSeverity.ERROR, message = "boom", source = "gopls")
        )
        val prompt = ai_fix_diagnostics_prompt("main.go", diagnostics)!!
        assertThat(prompt).contains("- 错误 行1: boom")
        assertThat(prompt).doesNotContain("行2")
    }

    @Test
    fun `fix diagnostics prompt rejects empty diagnostics`() {
        assertThat(ai_fix_diagnostics_prompt("main.go", emptyList())).isNull()
    }

    @Test
    fun `fix diagnostics prompt uses fallback name when blank`() {
        val diagnostics = listOf(
            Diagnostic(file = "main.go", line = 3, column = 1, severity = DiagnosticSeverity.ERROR, message = "x", source = "gopls")
        )
        assertThat(ai_fix_diagnostics_prompt("当前文件", diagnostics))
            .startsWith("请修复 当前文件 中的所有诊断问题")
    }

    @Test
    fun `prefill token is only sent once`() {
        val token = "t-${System.nanoTime()}"
        assertThat(ai_chat_session_state.mark_prefill_handled(token)).isTrue()
        assertThat(ai_chat_session_state.mark_prefill_handled(token)).isFalse()
    }

    @Test
    fun `distinct prefill tokens are each sent once`() {
        val first = "t-${System.nanoTime()}"
        val second = "t-${System.nanoTime()}"
        assertThat(ai_chat_session_state.mark_prefill_handled(first)).isTrue()
        assertThat(ai_chat_session_state.mark_prefill_handled(second)).isTrue()
        assertThat(ai_chat_session_state.mark_prefill_handled(first)).isFalse()
        assertThat(ai_chat_session_state.mark_prefill_handled(second)).isFalse()
    }
}
