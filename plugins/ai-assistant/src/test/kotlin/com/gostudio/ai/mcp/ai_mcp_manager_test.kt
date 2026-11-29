package com.gostudio.ai.mcp

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.gostudio.ai.tools.ai_tool_registry
import com.gostudio.ai.tools.parse_json_object
import com.jmwl.gostudio.pluginapi.ProcessHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

/**
 * MCP 握手与工具调用：用假的进程句柄——stdin 收到的原始字节记录下来并按分帧解析，
 * 假 server 按请求方法从 stdout 通道喂回固定响应（支持三种回包分帧）。
 */
class ai_mcp_manager_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private enum class fake_reply_framing { NEWLINE, CONTENT_LENGTH, CONTENT_LENGTH_MULTILINE }

    private class fake_mcp_process(no_stdin: Boolean = false) : ProcessHandle {
        val written_lines = mutableListOf<String>()
        val written_bytes = ByteArrayOutputStream()
        private val buffer = ByteArrayOutputStream()
        private val stdout_channel = Channel<String>(Channel.UNLIMITED)
        private val stderr_channel = Channel<String>(Channel.UNLIMITED)
        private val exit = MutableStateFlow<Int?>(null)
        var reply_framing = fake_reply_framing.NEWLINE

        override val stdin: OutputStream? =
            if (no_stdin) null else object : OutputStream() {
                override fun write(b: Int) = consume(byteArrayOf(b.toByte()))
                override fun write(b: ByteArray, off: Int, len: Int) {
                    val chunk = b.copyOfRange(off, off + len)
                    synchronized(written_bytes) { written_bytes.write(chunk) }
                    consume(chunk)
                }
            }
        override val stdout = stdout_channel
        override val stderr = stderr_channel
        override val exitCode = exit
        override suspend fun awaitExit(): Int = 0
        override fun stop() {
            exit.value = 0
            stdout_channel.close()
            stderr_channel.close()
        }

        fun send_stderr(line: String) {
            stderr_channel.trySend(line)
        }

        private fun consume(bytes: ByteArray) {
            synchronized(buffer) {
                buffer.write(bytes)
                drain_buffer()
            }
        }

        private fun drain_buffer() {
            while (true) {
                val data = buffer.toByteArray()
                if (data.isEmpty()) return
                if (data[0] == 'C'.code.toByte()) {
                    var header_end = -1
                    var i = 0
                    while (i + 3 < data.size) {
                        if (data[i] == '\r'.code.toByte() && data[i + 1] == '\n'.code.toByte() &&
                            data[i + 2] == '\r'.code.toByte() && data[i + 3] == '\n'.code.toByte()
                        ) {
                            header_end = i
                            break
                        }
                        i++
                    }
                    if (header_end < 0) return
                    val header = String(data, 0, header_end, Charsets.UTF_8)
                    val length = header.substringAfter("Content-Length:").trim().toIntOrNull() ?: return
                    val body_start = header_end + 4
                    if (data.size - body_start < length) return
                    val body = String(data, body_start, length, Charsets.UTF_8)
                    val rest = data.copyOfRange(body_start + length, data.size)
                    buffer.reset()
                    buffer.write(rest)
                    on_line(body.trim())
                } else {
                    val all = String(data, Charsets.UTF_8)
                    if (!all.endsWith("\n")) return
                    buffer.reset()
                    all.split("\n").filter { it.isNotBlank() }.forEach { on_line(it.trim()) }
                }
            }
        }

        private fun on_line(line: String) {
            synchronized(written_lines) { written_lines.add(line) }
            val obj = runCatching { JsonParser.parseString(line).asJsonObject }.getOrElse { return }
            val id = obj.get("id") ?: return
            when (obj.get("method")?.asString) {
                "initialize" -> reply(id, JsonObject().apply {
                    addProperty("protocolVersion", "2024-11-05")
                    add("capabilities", JsonObject())
                    add("serverInfo", JsonObject().apply {
                        addProperty("name", "fake-server")
                        addProperty("version", "0.1")
                    })
                })
                "tools/list" -> reply(id, JsonObject().apply {
                    add("tools", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty("name", "echo")
                            addProperty("description", "回声工具")
                            add("inputSchema", JsonObject().apply { addProperty("type", "object") })
                        })
                    })
                })
                "tools/call" -> reply(id, JsonObject().apply {
                    add("content", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty("type", "text")
                            addProperty("text", "echo:" + obj.getAsJsonObject("params").getAsJsonObject("arguments").get("text").asString)
                        })
                    })
                })
            }
        }

        private fun reply(id: JsonElement, result: JsonObject) {
            val text = JsonObject().apply {
                addProperty("jsonrpc", "2.0")
                add("id", id)
                add("result", result)
            }.toString()
            when (reply_framing) {
                fake_reply_framing.NEWLINE -> stdout_channel.trySend(text)
                fake_reply_framing.CONTENT_LENGTH -> {
                    val n = text.toByteArray(Charsets.UTF_8).size
                    stdout_channel.trySend("Content-Length: $n")
                    stdout_channel.trySend("")
                    stdout_channel.trySend(text)
                }
                fake_reply_framing.CONTENT_LENGTH_MULTILINE -> {
                    val n = text.toByteArray(Charsets.UTF_8).size
                    stdout_channel.trySend("Content-Length: $n")
                    stdout_channel.trySend("")
                    val cut = text.indexOf(',') + 1
                    stdout_channel.trySend(text.substring(0, cut))
                    stdout_channel.trySend(text.substring(cut))
                }
            }
        }
    }

    private fun new_manager(
        process: ProcessHandle,
        project_dir: File? = tmp.root,
        home_dir: File = tmp.root
    ): Pair<ai_mcp_manager, MutableList<List<String>>> {
        val started_commands = mutableListOf<List<String>>()
        val manager = ai_mcp_manager(
            project_dir = project_dir,
            home_dir = home_dir,
            scope = CoroutineScope(Dispatchers.Unconfined),
            start_server_process = { argv, _ ->
                started_commands.add(argv)
                process
            }
        )
        return manager to started_commands
    }

    private fun write_config(file: File, name: String, framing_json: String = "") {
        file.parentFile?.mkdirs()
        file.writeText("""{"mcpServers":{"$name":{"command":"node","args":["server.js"],"env":{"FAKE":"1"}$framing_json}}}""")
    }

    @Test
    fun `握手后工具以 server 前缀注册并能调用`() {
        val process = fake_mcp_process()
        write_config(File(tmp.root, ".ai/mcp.json"), "srv")
        val (manager, started) = new_manager(process)
        val registry = ai_tool_registry()

        val connected = runBlocking { manager.start(registry) }

        assertThat(connected).isEqualTo(1)
        assertThat(manager.server_count()).isEqualTo(1)
        assertThat(started.single()).containsExactly("node", "server.js").inOrder()
        assertThat(process.written_lines).hasSize(3)
        val init_line = JsonParser.parseString(process.written_lines[0]).asJsonObject
        assertThat(init_line.get("method").asString).isEqualTo("initialize")
        assertThat(init_line.getAsJsonObject("params").get("protocolVersion").asString).isEqualTo("2024-11-05")
        assertThat(JsonParser.parseString(process.written_lines[1]).asJsonObject.get("method").asString)
            .isEqualTo("notifications/initialized")
        assertThat(JsonParser.parseString(process.written_lines[2]).asJsonObject.get("method").asString)
            .isEqualTo("tools/list")
        val tool = registry.get("srv__echo")
        assertThat(tool).isNotNull()
        assertThat(tool!!.description).isEqualTo("回声工具")

        val result = runBlocking { tool.execute(parse_json_object("""{"text":"hi"}""")) }

        assertThat(result).isEqualTo("echo:hi")
        val call_line = JsonParser.parseString(process.written_lines.last()).asJsonObject
        assertThat(call_line.get("method").asString).isEqualTo("tools/call")
        assertThat(call_line.getAsJsonObject("params").get("name").asString).isEqualTo("echo")
    }

    @Test
    fun `默认按 Content-Length 分帧写出字节`() {
        val process = fake_mcp_process()
        write_config(File(tmp.root, ".ai/mcp.json"), "srv")
        val (manager, _) = new_manager(process)
        val registry = ai_tool_registry()

        runBlocking { manager.start(registry) }

        assertThat(manager.server_count()).isEqualTo(1)
        val raw = process.written_bytes.toString("UTF-8")
        val first_message = process.written_lines.first()
        val length = first_message.toByteArray(Charsets.UTF_8).size
        assertThat(raw).startsWith("Content-Length: $length\r\n\r\n$first_message")
    }

    @Test
    fun `写出的每条消息都是完整 JSON-RPC`() {
        val process = fake_mcp_process()
        write_config(File(tmp.root, ".ai/mcp.json"), "srv")
        val (manager, _) = new_manager(process)
        val registry = ai_tool_registry()

        runBlocking { manager.start(registry) }

        process.written_lines.forEach { line ->
            assertThat(JsonParser.parseString(line).asJsonObject.get("jsonrpc").asString).isEqualTo("2.0")
        }
    }

    @Test
    fun `配置 newline 分帧时按一行一条 JSON 写出`() {
        val process = fake_mcp_process()
        write_config(File(tmp.root, ".ai/mcp.json"), "srv", ""","framing":"newline"""")
        val (manager, _) = new_manager(process)
        val registry = ai_tool_registry()

        runBlocking { manager.start(registry) }

        assertThat(manager.server_count()).isEqualTo(1)
        val raw = process.written_bytes.toString("UTF-8")
        val expected = process.written_lines.take(3).joinToString("") { it + "\n" }
        assertThat(raw).isEqualTo(expected)
        assertThat(raw).doesNotContain("Content-Length:")
    }

    @Test
    fun `响应按 Content-Length 分帧也能完成握手与调用`() {
        val process = fake_mcp_process().apply { reply_framing = fake_reply_framing.CONTENT_LENGTH }
        write_config(File(tmp.root, ".ai/mcp.json"), "srv")
        val (manager, _) = new_manager(process)
        val registry = ai_tool_registry()

        val connected = runBlocking { manager.start(registry) }
        assertThat(connected).isEqualTo(1)
        val tool = registry.get("srv__echo")
        assertThat(tool).isNotNull()

        val result = runBlocking { tool!!.execute(parse_json_object("""{"text":"你好"}""")) }

        assertThat(result).isEqualTo("echo:你好")
    }

    @Test
    fun `Content-Length 响应体跨多行也能拼回`() {
        val process = fake_mcp_process().apply { reply_framing = fake_reply_framing.CONTENT_LENGTH_MULTILINE }
        write_config(File(tmp.root, ".ai/mcp.json"), "srv")
        val (manager, _) = new_manager(process)
        val registry = ai_tool_registry()

        val connected = runBlocking { manager.start(registry) }

        assertThat(connected).isEqualTo(1)
        assertThat(registry.get("srv__echo")).isNotNull()
    }

    @Test
    fun `配置解析与保存往返`() {
        val process = fake_mcp_process()
        val (manager, _) = new_manager(process)
        val config = File(tmp.root, ".ai/mcp.json")
        manager.save_configs(
            config,
            listOf(ai_mcp_manager.mcp_server_config(name = "srv", command = "python", args = listOf("a b.js"), env = mapOf("K" to "V")))
        )
        val (reloaded, _) = new_manager(process, project_dir = null, home_dir = tmp.root)

        val configs = reloaded.list_global_configs()

        assertThat(configs).hasSize(1)
        assertThat(configs[0].name).isEqualTo("srv")
        assertThat(configs[0].command).isEqualTo("python")
        assertThat(configs[0].args).containsExactly("a b.js")
        assertThat(configs[0].env).containsExactlyEntriesIn(mapOf("K" to "V"))
        assertThat(configs[0].framing).isEqualTo(mcp_framing.CONTENT_LENGTH)
        assertThat(config.readText()).contains("\"framing\":\"contentLength\"")
    }

    @Test
    fun `framing 字段缺省按 contentLength_未知值回退_显式 newline 往返保留`() {
        val process = fake_mcp_process()
        File(tmp.root, ".ai/mcp.json").parentFile?.mkdirs()
        File(tmp.root, ".ai/mcp.json").writeText(
            """{"mcpServers":{
                "a":{"command":"node"},
                "b":{"command":"node","framing":"newline"},
                "c":{"command":"node","framing":"weird"}
            }}"""
        )
        val (manager, _) = new_manager(process)

        val configs = manager.list_global_configs().associateBy { it.name }

        assertThat(configs.getValue("a").framing).isEqualTo(mcp_framing.CONTENT_LENGTH)
        assertThat(configs.getValue("b").framing).isEqualTo(mcp_framing.NEWLINE)
        assertThat(configs.getValue("c").framing).isEqualTo(mcp_framing.CONTENT_LENGTH)

        val out = File(tmp.root, "roundtrip/mcp.json")
        manager.save_configs(out, configs.values.toList())
        val (reloaded, _) = new_manager(process, project_dir = null, home_dir = tmp.root)
        val reparsed = reloaded.list_global_configs().associateBy { it.name }
        assertThat(reparsed.getValue("a").framing).isEqualTo(mcp_framing.CONTENT_LENGTH)
        assertThat(reparsed.getValue("b").framing).isEqualTo(mcp_framing.NEWLINE)
        assertThat(reparsed.getValue("c").framing).isEqualTo(mcp_framing.CONTENT_LENGTH)
    }

    @Test
    fun `无配置文件时启动零个 server`() {
        val process = fake_mcp_process()
        val (manager, started) = new_manager(process)
        val registry = ai_tool_registry()

        val connected = runBlocking { manager.start(registry) }

        assertThat(connected).isEqualTo(0)
        assertThat(started).isEmpty()
        assertThat(registry.all()).isEmpty()
    }

    @Test
    fun `stop 停掉进程并清空会话`() {
        val process = fake_mcp_process()
        write_config(File(tmp.root, ".ai/mcp.json"), "srv")
        val (manager, _) = new_manager(process)
        val registry = ai_tool_registry()
        runBlocking { manager.start(registry) }

        manager.stop()

        assertThat(manager.server_count()).isEqualTo(0)
        assertThat(process.exitCode.value).isEqualTo(0)
    }

    @Test
    fun `进程无标准输入时启动失败静默跳过`() {
        val process = fake_mcp_process(no_stdin = true)
        write_config(File(tmp.root, ".ai/mcp.json"), "srv")
        val (manager, started) = new_manager(process)
        val registry = ai_tool_registry()

        val connected = runBlocking { manager.start(registry) }

        assertThat(connected).isEqualTo(0)
        assertThat(started).hasSize(1)
        assertThat(registry.all()).isEmpty()
        assertThat(manager.server_count()).isEqualTo(0)
    }

    @Test
    fun `stderr 日志按 server 收集`() {
        val process = fake_mcp_process()
        write_config(File(tmp.root, ".ai/mcp.json"), "srv")
        val (manager, _) = new_manager(process)
        val registry = ai_tool_registry()
        runBlocking { manager.start(registry) }

        process.send_stderr("boot ok")
        process.send_stderr("listening :3000")

        assertThat(manager.stderr_log("srv").value).containsExactly("boot ok", "listening :3000").inOrder()
        assertThat(manager.stderr_log("不存在的server").value).isEmpty()
    }

    @Test
    fun `stderr 日志只保留最近 200 行`() {
        val process = fake_mcp_process()
        write_config(File(tmp.root, ".ai/mcp.json"), "srv")
        val (manager, _) = new_manager(process)
        val registry = ai_tool_registry()
        runBlocking { manager.start(registry) }

        for (i in 1..205) process.send_stderr("s$i")

        val log = manager.stderr_log("srv").value
        assertThat(log).hasSize(200)
        assertThat(log.first()).isEqualTo("s6")
        assertThat(log.last()).isEqualTo("s205")
    }
}
