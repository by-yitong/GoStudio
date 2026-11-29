package com.gostudio.ai

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ai_assistant_runtime_test {

    @Test
    fun `命令与普通参数一律单引号包裹`() {
        assertThat(quote_shell_command(listOf("node", "server.js")))
            .isEqualTo("'node' 'server.js'")
    }

    @Test
    fun `分号与管道保持字面不会拆成多条命令`() {
        assertThat(quote_shell_command(listOf("sh", "-c", "a;b|c&d>e<f")))
            .isEqualTo("'sh' '-c' 'a;b|c&d>e<f'")
    }

    @Test
    fun `星号问号花括号不展开`() {
        assertThat(quote_shell_command(listOf("glob", "--glob=*.go", "a?b", "{a}")))
            .isEqualTo("'glob' '--glob=*.go' 'a?b' '{a}'")
    }

    @Test
    fun `空参数写成一对单引号`() {
        assertThat(quote_shell_command(listOf("node", "")))
            .isEqualTo("'node' ''")
    }

    @Test
    fun `以减号开头的参数保持字面`() {
        assertThat(quote_shell_command(listOf("tool", "-n", "--name=x")))
            .isEqualTo("'tool' '-n' '--name=x'")
    }

    @Test
    fun `参数里的单引号写成闭引号转义单引号开引号`() {
        assertThat(quote_shell_command(listOf("say", "it's")))
            .isEqualTo("'say' 'it'\\''s'")
    }

    @Test
    fun `反引号与美元变量不会被执行`() {
        assertThat(quote_shell_command(listOf("run", "`id`", "\$HOME", "\$(whoami)")))
            .isEqualTo("'run' '`id`' '\$HOME' '\$(whoami)'")
    }

    @Test
    fun `参数里的换行保留在引号内`() {
        assertThat(quote_shell_command(listOf("node", "-e", "a\nb")))
            .isEqualTo("'node' '-e' 'a\nb'")
    }
}
