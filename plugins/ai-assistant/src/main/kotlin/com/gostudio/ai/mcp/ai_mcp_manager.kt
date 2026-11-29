package com.gostudio.ai.mcp

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.gostudio.ai.tools.ai_tool
import com.gostudio.ai.tools.ai_tool_registry
import com.jmwl.gostudio.pluginapi.ProcessHandle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private const val STDERR_LOG_MAX_LINES = 200

/**
 * MCP（Model Context Protocol）客户端管理器。
 *
 * 让 agent 能调用外部工具服务器。MCP server 是独立进程，通过 stdin/stdout
 * 做 JSON-RPC。分帧默认沿用旧行为（Content-Length 头），配置可用 `"framing": "newline"`
 * 切到 MCP 规范的新写法（一行一条 JSON）；接收方向自动识别两种分帧。
 *
 * server 进程由注入的 [start_server_process] 拉起（入口类用 `context.processes.start`，
 * 命令环境自动带全部已安装工具链）。
 *
 * 配置：`<home>/.ai/mcp.json`（全局）与 `<project>/.ai/mcp.json`（项目，优先），格式：
 * ```json
 * {
 *   "mcpServers": {
 *     "server-name": { "command": "node", "args": ["/path/server.js"], "env": {}, "framing": "contentLength" }
 *   }
 * }
 * ```
 * 或 stdio 命令字符串："command args"
 *
 * 工作流：start() → 对每个 server：拉起进程 → initialize → tools/list → 注册工具
 *        agent 调工具时 → tools/call 转发 → 返回结果
 *        stop() → 停所有进程
 */
class ai_mcp_manager(
    private val project_dir: File?,
    private val home_dir: File,
    private val scope: CoroutineScope,
    private val start_server_process: suspend (command: List<String>, env: Map<String, String>) -> ProcessHandle
) {
    private val gson = Gson()
    private val request_id_counter = AtomicInteger(0)
    private val servers = ConcurrentHashMap<String, mcp_server_session>()
    private val stderr_logs = ConcurrentHashMap<String, MutableStateFlow<List<String>>>()

    /** 配置里的 server 定义 */
    data class mcp_server_config(
        val name: String,
        val command: String,
        val args: List<String> = emptyList(),
        val env: Map<String, String> = emptyMap(),
        val framing: mcp_framing = mcp_framing.CONTENT_LENGTH
    )

    /** 每个 server 一条 stderr 日志流（保留最近 [STDERR_LOG_MAX_LINES] 行），供设置界面展示 */
    fun stderr_log(server_name: String): StateFlow<List<String>> =
        stderr_logs.computeIfAbsent(server_name) { MutableStateFlow(emptyList()) }

    /** 追加一行 stderr 日志，只保留最近 200 行 */
    private fun append_stderr_log(server_name: String, line: String) {
        val flow = stderr_logs.computeIfAbsent(server_name) { MutableStateFlow(emptyList()) }
        flow.value = (flow.value + line).takeLast(STDERR_LOG_MAX_LINES)
    }

    /**
     * 启动所有配置的 MCP server，把它们的工具注册到 [registry]。
     * @return 成功连接的 server 数量
     */
    suspend fun start(registry: ai_tool_registry): Int {
        val configs = load_configs()
        var connected = 0
        for (config in configs) {
            if (start_server(config, registry)) connected++
        }
        return connected
    }

    /** 读取 MCP 配置（全局 <home>/.ai/mcp.json + 项目 .ai/mcp.json 合并，项目优先） */
    private fun load_configs(): List<mcp_server_config> {
        return (parse_config_file(global_config_file()) + (project_config_file()?.let { parse_config_file(it) } ?: emptyList()))
            .distinctBy { it.name }
    }

    /** 全局配置文件：<home>/.ai/mcp.json */
    fun global_config_file(): File = File(home_dir, ".ai/mcp.json")

    /** 项目配置文件：<project>/.ai/mcp.json（无项目返回 null） */
    fun project_config_file(): File? = project_dir?.let { File(it, ".ai/mcp.json") }

    /** 公开：列出全局配置的 server */
    fun list_global_configs(): List<mcp_server_config> = parse_config_file(global_config_file())

    /** 公开：列出项目配置的 server */
    fun list_project_configs(): List<mcp_server_config> =
        project_config_file()?.let { parse_config_file(it) } ?: emptyList()

    private fun parse_config_file(file: File): List<mcp_server_config> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val root = JsonParser.parseString(file.readText()).asJsonObject
            val servers = root.getAsJsonObject("mcpServers") ?: return emptyList()
            servers.entrySet().map { (name, def) ->
                val obj = def.asJsonObject
                mcp_server_config(
                    name = name,
                    command = obj.get("command")?.asString ?: "",
                    args = obj.getAsJsonArray("args")?.map { it.asString } ?: emptyList(),
                    env = obj.getAsJsonObject("env")?.entrySet()?.associate { it.key to it.value.asString } ?: emptyMap(),
                    framing = mcp_framing.from_json(obj.get("framing")?.takeIf { !it.isJsonNull }?.asString)
                )
            }.filter { it.command.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    /** 保存配置到指定文件 */
    fun save_configs(file: File, configs: List<mcp_server_config>) {
        file.parentFile?.mkdirs()
        val root = JsonObject()
        val serversObj = JsonObject()
        for (c in configs) {
            val def = JsonObject().apply {
                addProperty("command", c.command)
                val argsArr = com.google.gson.JsonArray()
                c.args.forEach { argsArr.add(it) }
                add("args", argsArr)
                val envObj = JsonObject()
                c.env.forEach { (k, v) -> envObj.addProperty(k, v) }
                add("env", envObj)
                addProperty("framing", c.framing.json_value)
            }
            serversObj.add(c.name, def)
        }
        root.add("mcpServers", serversObj)
        file.writeText(gson.toJson(root))
    }

    /** 启动单个 MCP server 进程并注册其工具 */
    private suspend fun start_server(config: mcp_server_config, registry: ai_tool_registry): Boolean {
        return runCatching {
            val handle = start_server_process(listOf(config.command) + config.args, config.env)
            val stdin = handle.stdin ?: error("server 进程没有标准输入")
            val session = mcp_server_session(config.name, stdin, handle, gson, request_id_counter, config.framing)
            servers[config.name] = session
            session.start_stderr_drain(scope) { line -> append_stderr_log(config.name, line) }

            // initialize 握手
            val tools = try {
                withTimeout(15_000) {
                    session.request("initialize", JsonObject().apply {
                        addProperty("protocolVersion", "2024-11-05")
                        add("capabilities", JsonObject())
                        add("clientInfo", JsonObject().apply {
                            addProperty("name", "GoStudio")
                            addProperty("version", "1.0")
                        })
                    })
                    session.notify("notifications/initialized", JsonObject())
                    session.request("tools/list", JsonObject())
                }?.getAsJsonArray("tools")
            } catch (e: TimeoutCancellationException) {
                append_stderr_log(config.name, "连接超时（15 秒），server 启动失败；可尝试在设置里换消息分帧")
                null
            }
            tools ?: return@runCatching false
            // 注册每个工具到 registry
            for (toolElem in tools) {
                val toolObj = toolElem.asJsonObject
                val toolName = toolObj.get("name")?.asString ?: continue
                val description = toolObj.get("description")?.asString ?: ""
                val inputSchema = toolObj.getAsJsonObject("inputSchema") ?: JsonObject()
                // 工具名加 server 前缀避免冲突：serverName__toolName
                val qualifiedName = "${config.name}__$toolName"
                registry.register(mcp_remote_tool(qualifiedName, description, inputSchema, session, toolName))
            }
            true
        }.getOrElse {
            false // 启动失败（命令不存在/进程退出），静默跳过
        }
    }

    /** 停止所有 MCP server */
    fun stop() {
        servers.values.forEach { it.close() }
        servers.clear()
    }

    /** 已连接的 server 数 */
    fun server_count(): Int = servers.size
}

/** 单个 MCP server 的会话（进程句柄 + JSON-RPC 通信；发送按配置分帧，接收自动识别 Content-Length 头与按行两种分帧） */
private class mcp_server_session(
    val name: String,
    private val stdin: OutputStream,
    private val handle: ProcessHandle,
    private val gson: Gson,
    private val id_counter: AtomicInteger,
    private val framing: mcp_framing
) {
    private val mutex = Mutex()
    private var stderr_job: Job? = null

    /** server 的 stderr 必须持续读，否则输出会堵住进程 */
    fun start_stderr_drain(scope: CoroutineScope, on_line: (String) -> Unit) {
        if (stderr_job != null) return
        stderr_job = scope.launch {
            try {
                for (line in handle.stderr) on_line(line)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
        }
    }

    /** 发 JSON-RPC 请求并等响应 */
    suspend fun request(method: String, params: JsonObject): JsonObject? = mutex.withLock {
        val id = id_counter.incrementAndGet()
        val requestObj = JsonObject().apply {
            addProperty("jsonrpc", "2.0")
            addProperty("id", id)
            addProperty("method", method)
            add("params", params)
        }
        write_message(requestObj)
        // 读响应，匹配 id
        var attempts = 0
        while (attempts < 50) {
            val response = read_message() ?: return@withLock null
            if (response.get("id")?.asInt == id) {
                return@withLock response.getAsJsonObject("result")
            }
            // 不是我们要的 id（可能是通知），继续读
            attempts++
        }
        null
    }

    /** 发通知（不等响应） */
    suspend fun notify(method: String, params: JsonObject) = mutex.withLock {
        val obj = JsonObject().apply {
            addProperty("jsonrpc", "2.0")
            addProperty("method", method)
            add("params", params)
        }
        write_message(obj)
    }

    /** 调用工具 */
    suspend fun call_tool(name: String, arguments: JsonObject): String {
        val params = JsonObject().apply {
            addProperty("name", name)
            add("arguments", arguments)
        }
        val result = request("tools/call", params) ?: return "MCP 工具调用无响应"
        val content = result.getAsJsonArray("content")
        // content 是 [{type:text,text:...}] 数组，拼所有 text
        return if (content != null && content.size() > 0) {
            content.joinToString("") { it.asJsonObject.get("text")?.asString ?: "" }
        } else {
            result.toString()
        }
    }

    /** 按配置分帧写出一条 JSON-RPC 消息：newline=一行一条；默认加 Content-Length 头 */
    private fun write_message(obj: JsonObject) {
        val json = gson.toJson(obj).toByteArray(Charsets.UTF_8)
        if (framing == mcp_framing.NEWLINE) {
            stdin.write(json)
            stdin.write("\n".toByteArray(Charsets.UTF_8))
        } else {
            stdin.write("Content-Length: ${json.size}\r\n\r\n".toByteArray(Charsets.UTF_8))
            stdin.write(json)
        }
        stdin.flush()
    }

    /** 从 stdout 读一条 JSON-RPC 消息；自动识别 Content-Length 头分帧与按行分帧，解析失败跳过继续读 */
    private suspend fun read_message(): JsonObject? {
        while (true) {
            val line = read_line() ?: return null
            if (line.startsWith("Content-Length:")) {
                val content_length = line.removePrefix("Content-Length:").trim().toIntOrNull()
                if (content_length == null || content_length <= 0) continue
                val body = StringBuilder()
                while (true) {
                    val body_line = read_line() ?: return null
                    if (body.isNotEmpty()) body.append('\n')
                    body.append(body_line)
                    if (body.toString().toByteArray(Charsets.UTF_8).size >= content_length) break
                }
                val text = body.toString().trim()
                if (text.isEmpty()) continue
                return runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
            }
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            return runCatching { JsonParser.parseString(trimmed).asJsonObject }.getOrNull()
        }
    }

    /** 从 server stdout 读一行（一条消息的起点） */
    private suspend fun read_line(): String? {
        return read_from(handle.stdout)
    }

    /** 从指定通道读一条；进程关闭等异常转成 null（正常取消照常抛出） */
    private suspend fun read_from(channel: ReceiveChannel<String>): String? {
        return try {
            channel.receive()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** 停掉 stderr 泵和 server 进程（失败静默） */
    fun close() {
        runCatching { stderr_job?.cancel() }
        runCatching { handle.stop() }
    }
}

/** MCP server 提供的远程工具（转发 tools/call 给 server） */
private class mcp_remote_tool(
    override val name: String,
    override val description: String,
    override val parameters_schema: JsonObject,
    private val session: mcp_server_session,
    private val remote_name: String
) : ai_tool {
    override suspend fun execute(params: JsonObject): String {
        return try {
            session.call_tool(remote_name, params)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "MCP 工具调用失败: ${e.message}"
        }
    }
}

enum class mcp_framing(val json_value: String) {
    CONTENT_LENGTH("contentLength"),
    NEWLINE("newline");

    companion object {
        /** 配置字符串转枚举；无法识别或缺省时用 Content-Length 分帧 */
        fun from_json(value: String?): mcp_framing =
            if (value == NEWLINE.json_value) NEWLINE else CONTENT_LENGTH
    }
}
