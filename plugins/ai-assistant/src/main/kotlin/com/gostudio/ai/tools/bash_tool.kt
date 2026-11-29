package com.gostudio.ai.tools

import com.google.gson.JsonObject
import com.jmwl.gostudio.pluginapi.ProcessResult
import com.jmwl.gostudio.pluginapi.ProcessSpec
import java.io.File

/**
 * bash 工具：执行 shell 命令（go build / go vet / go mod tidy 等）。
 *
 * 执行函数由入口类注入（用 `context.processes.run`，环境自动带全部已安装工具链）。
 * 工作目录默认项目根。输出 stdout + stderr 拼接后截断，防止上下文溢出。
 */
class bash_tool(
    private val project_root: File,
    private val run_process: suspend (ProcessSpec) -> ProcessResult
) : ai_tool {
    override val name = "bash"
    override val description = "在项目目录内执行 shell 命令（如 go build、go vet、go test、go mod tidy、ls 等）。命令在 Linux rootfs 内运行，自带 Go 工具链。"
    override val parameters_schema: JsonObject = com.google.gson.JsonParser.parseString("""
        {"type":"object","properties":{"command":{"type":"string","description":"要执行的 shell 命令（如 go vet ./...）"}},"required":["command"]}
    """.trimIndent()).asJsonObject

    override suspend fun execute(params: JsonObject): String {
        val command = params.string_or("command")
        if (command.isBlank()) return "缺少 command 参数"
        val result = run_process(ProcessSpec(command = command, workingDir = project_root.absolutePath))
        val output = (result.stdout + "\n" + result.stderr).trim()
        val truncated = if (output.isEmpty()) "(命令无输出)" else truncate_output(output)
        return "$truncated\n\n[退出码: ${if (result.exitCode == 0) "0 (成功)" else "非0 (失败)"}]"
    }
}
