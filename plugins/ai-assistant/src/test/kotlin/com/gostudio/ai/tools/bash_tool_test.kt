package com.gostudio.ai.tools

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import com.jmwl.gostudio.pluginapi.ProcessResult
import com.jmwl.gostudio.pluginapi.ProcessSpec
import org.junit.Test
import java.io.File

class bash_tool_test {

    private class fake_executor : suspend (ProcessSpec) -> ProcessResult {
        val specs = mutableListOf<ProcessSpec>()
        var exit_code = 0
        var stdout = ""
        var stderr = ""
        override suspend fun invoke(spec: ProcessSpec): ProcessResult {
            specs.add(spec)
            return ProcessResult(exitCode = exit_code, stdout = stdout, stderr = stderr, timedOut = false)
        }
    }

    private fun execute(command: String, executor: fake_executor): String {
        val tool = bash_tool(File("/data/projects/demo"), executor)
        return kotlinx.coroutines.runBlocking {
            tool.execute(JsonParser.parseString("""{"command":"$command"}""").asJsonObject)
        }
    }

    @Test
    fun `命令与工作目录传给执行器`() {
        val executor = fake_executor()

        val out = execute("go vet ./...", executor)

        assertThat(executor.specs).hasSize(1)
        assertThat(executor.specs.single().command).isEqualTo("go vet ./...")
        assertThat(executor.specs.single().workingDir).isEqualTo("/data/projects/demo")
        assertThat(executor.specs.single().env).isEmpty()
        assertThat(out).contains("[退出码: 0 (成功)]")
    }

    @Test
    fun `输出拼接 stdout 与 stderr`() {
        val executor = fake_executor().apply { stdout = "编译中\n第3行有误"; stderr = "go vet 失败"; exit_code = 1 }

        val out = execute("go vet ./...", executor)

        assertThat(out).isEqualTo("编译中\n第3行有误\ngo vet 失败\n\n[退出码: 非0 (失败)]")
    }

    @Test
    fun `无输出时显示占位文案`() {
        val executor = fake_executor().apply { stdout = ""; stderr = ""; exit_code = 0 }

        val out = execute("true", executor)

        assertThat(out).isEqualTo("(命令无输出)\n\n[退出码: 0 (成功)]")
    }

    @Test
    fun `缺 command 参数返回提示`() {
        val executor = fake_executor()
        val tool = bash_tool(File("/data/projects/demo"), executor)

        val out = kotlinx.coroutines.runBlocking { tool.execute(JsonParser.parseString("{}").asJsonObject) }

        assertThat(out).isEqualTo("缺少 command 参数")
        assertThat(executor.specs).isEmpty()
    }

    @Test
    fun `超长输出按行截断`() {
        val many_lines = (1..2500).joinToString("\n") { "line-$it" }
        val executor = fake_executor().apply { stdout = many_lines }

        val out = execute("ls -R", executor)

        assertThat(out).startsWith("line-1\n")
        assertThat(out).contains("输出已截断")
        assertThat(out).contains("共 2500 行")
        assertThat(out).endsWith("[退出码: 0 (成功)]")
    }
}
