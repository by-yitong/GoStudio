package com.gostudio.ai

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import org.junit.Test

/**
 * 两种协议的流式响应解析：用固定的 SSE 文本断言增量事件序列。
 * 协议层输入一行序列即可测，不需要真实网络。
 */
class ai_protocol_parse_test {

    private val openai = openai_compatible_protocol("https://api.example.com/v1/", "sk-key", "glm-4.6")
    private val anthropic = anthropic_protocol("https://api.anthropic.com/v1/", "ak-key", "claude-sonnet-4-5")

    // ===== OpenAI 兼容 =====

    @Test
    fun `openai 文本与思考增量按序产出`() {
        val sse = """
            data: {"choices":[{"delta":{"content":"你"}}]}
            data: {"choices":[{"delta":{"content":"好"}}]}
            data: {"choices":[{"delta":{"reasoning_content":"想"}}]}
            data: {"choices":[{"delta":{"reasoning":"考"}}]}
            data: {"choices":[{"delta":{}}]}
            data: [DONE]
        """.trimIndent()

        val events = openai.parse_stream(sse.lineSequence()).toList()

        assertThat(events).containsExactly(
            ai_stream_event.text("你"),
            ai_stream_event.text("好"),
            ai_stream_event.reasoning("想"),
            ai_stream_event.reasoning("考"),
            ai_stream_event.done(emptyList())
        ).inOrder()
    }

    @Test
    fun `openai 工具调用参数分片按 index 拼回`() {
        val sse = """
            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call-1","function":{"name":"read","arguments":"{\"pa"}}]}}]}
            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"th\":\"main.go\"}"}}]}}]}
            data: {"choices":[{"delta":{"tool_calls":[{"index":1,"id":"call-2","function":{"name":"ls","arguments":"{}"}}]}}]}
            data: [DONE]
        """.trimIndent()

        val events = openai.parse_stream(sse.lineSequence()).toList()

        assertThat(events).hasSize(1)
        val done = events.first() as ai_stream_event.done
        assertThat(done.tool_calls).hasSize(2)
        assertThat(done.tool_calls[0].id).isEqualTo("call-1")
        assertThat(done.tool_calls[0].name).isEqualTo("read")
        assertThat(done.tool_calls[0].arguments_json).isEqualTo("{\"path\":\"main.go\"}")
        assertThat(done.tool_calls[1].id).isEqualTo("call-2")
        assertThat(done.tool_calls[1].name).isEqualTo("ls")
    }

    @Test
    fun `openai 流中错误事件终止并产出 error`() {
        // 与旧实现一致：先取 choices 再查 error 字段（无 choices 的错误块会被跳过）
        val sse = """
            data: {"choices":[{"delta":{"content":"前面"}}]}
            data: {"choices":[{}],"error":{"message":"配额不足"}}
            data: {"choices":[{"delta":{"content":"后面"}}]}
            data: [DONE]
        """.trimIndent()

        val events = openai.parse_stream(sse.lineSequence()).toList()

        assertThat(events).containsExactly(ai_stream_event.text("前面"), ai_stream_event.error("API 错误: 配额不足")).inOrder()
    }

    @Test
    fun `openai 非 data 行与坏行被跳过`() {
        val sse = """
            : keep-alive
            event: ping
            data: not-json
            data: {"choices":[{"delta":{"content":"ok"}}]}
            data: [DONE]
        """.trimIndent()

        val events = openai.parse_stream(sse.lineSequence()).toList()

        assertThat(events).containsExactly(ai_stream_event.text("ok"), ai_stream_event.done(emptyList())).inOrder()
    }

    @Test
    fun `openai 流式请求体与请求头`() {
        val messages = listOf(
            ai_message(role = ai_message_role.SYSTEM, text = "系统提示"),
            ai_message(role = ai_message_role.USER, text = "你好"),
            ai_message(
                role = ai_message_role.ASSISTANT, text = "",
                tool_calls = listOf(ai_tool_call(id = "call-1", name = "read", arguments_json = "{\"path\":\"main.go\"}"))
            ),
            ai_message(role = ai_message_role.TOOL, text = "文件内容", tool_call_id = "call-1")
        )
        val tools = listOf(
            mapOf(
                "type" to "function",
                "function" to mapOf("name" to "read", "description" to "读文件", "parameters" to JsonParser.parseString("{\"type\":\"object\"}").asJsonObject)
            )
        )

        val request = openai.stream_request(messages, tools)

        assertThat(request.method).isEqualTo("POST")
        assertThat(request.url).isEqualTo("https://api.example.com/v1/chat/completions")
        assertThat(request.stream).isTrue()
        assertThat(request.headers["Authorization"]).isEqualTo("Bearer sk-key")
        assertThat(request.headers["Accept"]).isEqualTo("text/event-stream")
        val body = JsonParser.parseString(request.body!!).asJsonObject
        assertThat(body.get("model").asString).isEqualTo("glm-4.6")
        assertThat(body.get("stream").asBoolean).isTrue()
        assertThat(body.getAsJsonArray("messages")).hasSize(4)
        assertThat(body.getAsJsonArray("messages")[2].asJsonObject.getAsJsonArray("tool_calls")).hasSize(1)
        assertThat(body.getAsJsonArray("messages")[3].asJsonObject.get("tool_call_id").asString).isEqualTo("call-1")
        assertThat(body.getAsJsonArray("tools")).hasSize(1)
    }

    @Test
    fun `openai 无工具时请求体不带 tools 字段`() {
        val request = openai.stream_request(listOf(ai_message(role = ai_message_role.USER, text = "hi")), emptyList())
        assertThat(JsonParser.parseString(request.body!!).asJsonObject.has("tools")).isFalse()
    }

    @Test
    fun `openai 模型列表与连接测试请求`() {
        val models = openai.models_request()
        assertThat(models.method).isEqualTo("GET")
        assertThat(models.url).isEqualTo("https://api.example.com/v1/models")
        assertThat(models.headers["Authorization"]).isEqualTo("Bearer sk-key")

        val quick = openai.quick_test_request("other-model")
        assertThat(quick.url).isEqualTo("https://api.example.com/v1/chat/completions")
        val body = JsonParser.parseString(quick.body!!).asJsonObject
        assertThat(body.get("model").asString).isEqualTo("other-model")
        assertThat(body.get("max_tokens").asInt).isEqualTo(64)

        assertThat(openai.parse_quick_test("""{"choices":[{"message":{"content":" 可用 "}}]}""")).isEqualTo(" 可用 ")
    }

    // ===== Anthropic =====

    @Test
    fun `anthropic 文本与思考增量按序产出`() {
        val sse = """
            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"你"}}
            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"推理"}}
            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"好"}}
            event: message_stop
            data: {"type":"message_stop"}
        """.trimIndent()

        val events = anthropic.parse_stream(sse.lineSequence()).toList()

        assertThat(events).containsExactly(
            ai_stream_event.text("你"),
            ai_stream_event.reasoning("推理"),
            ai_stream_event.text("好"),
            ai_stream_event.done(emptyList())
        ).inOrder()
    }

    @Test
    fun `anthropic 工具调用从 input_json_delta 拼回_空参数回退花括号`() {
        val sse = """
            data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu-1","name":"bash"}}
            data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"command\":"}}
            data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"\"ls\"}"}}
            data: {"type":"content_block_start","index":2,"content_block":{"type":"tool_use","id":"toolu-2","name":"noop"}}
            data: {"type":"message_stop"}
        """.trimIndent()

        val events = anthropic.parse_stream(sse.lineSequence()).toList()

        assertThat(events).hasSize(1)
        val done = events.first() as ai_stream_event.done
        assertThat(done.tool_calls).hasSize(2)
        assertThat(done.tool_calls[0].id).isEqualTo("toolu-1")
        assertThat(done.tool_calls[0].name).isEqualTo("bash")
        assertThat(done.tool_calls[0].arguments_json).isEqualTo("{\"command\":\"ls\"}")
        assertThat(done.tool_calls[1].arguments_json).isEqualTo("{}")
    }

    @Test
    fun `anthropic 流中错误事件终止`() {
        val sse = """
            data: {"type":"error","error":{"message":"过载"}}
            data: {"type":"message_stop"}
        """.trimIndent()

        val events = anthropic.parse_stream(sse.lineSequence()).toList()

        assertThat(events).containsExactly(ai_stream_event.error("Anthropic 错误: 过载"))
    }

    @Test
    fun `anthropic 流结束前断流也有兜底完成事件`() {
        val sse = """
            data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"断"}}
        """.trimIndent()

        val events = anthropic.parse_stream(sse.lineSequence()).toList()

        assertThat(events).containsExactly(ai_stream_event.text("断"), ai_stream_event.done(emptyList())).inOrder()
    }

    @Test
    fun `anthropic 请求体 system 顶层_同角色合并_input_schema`() {
        val messages = listOf(
            ai_message(role = ai_message_role.SYSTEM, text = "系统提示"),
            ai_message(role = ai_message_role.USER, text = "第一问"),
            ai_message(
                role = ai_message_role.ASSISTANT, text = "",
                tool_calls = listOf(ai_tool_call(id = "toolu-1", name = "ls", arguments_json = "{\"path\":\".\"}"))
            ),
            ai_message(role = ai_message_role.TOOL, text = "结果一", tool_call_id = "toolu-1"),
            ai_message(role = ai_message_role.TOOL, text = "结果二", tool_call_id = "toolu-2"),
            ai_message(role = ai_message_role.USER, text = "第二问")
        )
        val tools = listOf(
            mapOf(
                "type" to "function",
                "function" to mapOf("name" to "ls", "description" to "列目录", "parameters" to JsonParser.parseString("{\"type\":\"object\",\"properties\":{}}").asJsonObject)
            )
        )

        val request = anthropic.stream_request(messages, tools)

        assertThat(request.url).isEqualTo("https://api.anthropic.com/v1/messages")
        assertThat(request.headers["x-api-key"]).isEqualTo("ak-key")
        assertThat(request.headers["anthropic-version"]).isEqualTo("2023-06-01")
        val body = JsonParser.parseString(request.body!!).asJsonObject
        assertThat(body.get("system").asString).isEqualTo("系统提示")
        assertThat(body.get("max_tokens").asInt).isEqualTo(8192)
        assertThat(body.get("stream").asBoolean).isTrue()
        val merged = body.getAsJsonArray("messages")
        // user / assistant(tool_use) / user(两个 tool_result 合并) / user → 后三段同 user 相邻合并成两条
        assertThat(merged).hasSize(3)
        val assistant = merged[1].asJsonObject
        assertThat(assistant.get("role").asString).isEqualTo("assistant")
        assertThat(assistant.getAsJsonArray("content")[0].asJsonObject.get("type").asString).isEqualTo("tool_use")
        val userWithTools = merged[2].asJsonObject
        assertThat(userWithTools.get("role").asString).isEqualTo("user")
        val toolResults = userWithTools.getAsJsonArray("content")
        assertThat(toolResults).hasSize(3)
        assertThat(toolResults[0].asJsonObject.get("type").asString).isEqualTo("tool_result")
        assertThat(toolResults[2].asJsonObject.get("type").asString).isEqualTo("text")
        val toolsJson = body.getAsJsonArray("tools")
        assertThat(toolsJson).hasSize(1)
        assertThat(toolsJson[0].asJsonObject.get("input_schema").asJsonObject.get("type").asString).isEqualTo("object")
    }

    @Test
    fun `anthropic 模型列表与连接测试请求`() {
        val models = anthropic.models_request()
        assertThat(models.url).isEqualTo("https://api.anthropic.com/v1/models?limit=1000")
        assertThat(models.headers["x-api-key"]).isEqualTo("ak-key")

        val quick = anthropic.quick_test_request("claude-haiku-4")
        assertThat(quick.url).isEqualTo("https://api.anthropic.com/v1/messages")
        val body = JsonParser.parseString(quick.body!!).asJsonObject
        assertThat(body.get("model").asString).isEqualTo("claude-haiku-4")
        assertThat(body.get("max_tokens").asInt).isEqualTo(64)

        assertThat(
            anthropic.parse_quick_test("""{"content":[{"type":"text","text":"可"},{"type":"text","text":"用"}]}""")
        ).isEqualTo("可用")
    }

    // ===== ai_client 组合 =====

    private class fake_transport(val response: ai_http_response) : ai_http_transport {
        val sent = mutableListOf<ai_http_request>()
        override fun send(request: ai_http_request): ai_http_response {
            sent.add(request)
            return response
        }
    }

    @Test
    fun `客户端按 provider 选择协议并分发增量到回调`() {
        val state = ai_settings_state(provider = ai_provider.ZHIPU, base_url = "https://api.example.com/v1", model = "glm-4.6", api_key = "sk")
        val sse = """
            data: {"choices":[{"delta":{"content":"嗨"}}]}
            data: [DONE]
        """.trimIndent()
        val transport = fake_transport(ai_http_response(code = 200, body_lines = sse.lineSequence()))
        val client = ai_client(state, transport = transport)
        val texts = mutableListOf<String>()
        var done_calls: List<ai_tool_call> = emptyList()

        kotlinx.coroutines.runBlocking {
            client.stream_chat(listOf(ai_message(role = ai_message_role.USER, text = "在吗")), emptyList(), object : ai_stream_callback {
                override fun on_text(delta: String) { texts.add(delta) }
                override fun on_done(tool_calls: List<ai_tool_call>) { done_calls = tool_calls }
                override fun on_error(message: String) { throw AssertionError("不应出错: $message") }
            })
        }

        assertThat(texts).containsExactly("嗨")
        assertThat(done_calls).isEmpty()
        assertThat(transport.sent.single().url).endsWith("/chat/completions")
    }

    @Test
    fun `客户端 anthropic 走 messages 端点`() {
        val state = ai_settings_state(provider = ai_provider.ANTHROPIC, base_url = "https://api.anthropic.com/v1", model = "claude-sonnet-4-5", api_key = "ak")
        val sse = """
            data: {"type":"message_stop"}
        """.trimIndent()
        val transport = fake_transport(ai_http_response(code = 200, body_lines = sse.lineSequence()))
        val client = ai_client(state, transport = transport)

        kotlinx.coroutines.runBlocking {
            client.stream_chat(listOf(ai_message(role = ai_message_role.USER, text = "hi")), emptyList(), object : ai_stream_callback {
                override fun on_text(delta: String) {}
                override fun on_done(tool_calls: List<ai_tool_call>) {}
                override fun on_error(message: String) { throw AssertionError("不应出错: $message") }
            })
        }

        assertThat(transport.sent.single().url).endsWith("/messages")
    }

    @Test
    fun `未配置时直接报错不发请求`() {
        val state = ai_settings_state(provider = ai_provider.CUSTOM, base_url = "", model = "", api_key = "")
        val transport = fake_transport(ai_http_response(code = 200, body_text = ""))
        val client = ai_client(state, transport = transport)
        val errors = mutableListOf<String>()

        kotlinx.coroutines.runBlocking {
            client.stream_chat(emptyList(), emptyList(), object : ai_stream_callback {
                override fun on_text(delta: String) {}
                override fun on_done(tool_calls: List<ai_tool_call>) {}
                override fun on_error(message: String) { errors.add(message) }
            })
        }

        assertThat(errors).containsExactly("AI 未配置：请在设置里填写 base_url、model、api_key")
        assertThat(transport.sent).isEmpty()
    }

    @Test
    fun `fetch_models 解析 data 数组并排序`() {
        val state = ai_settings_state(provider = ai_provider.ZHIPU, base_url = "https://api.example.com/v1", model = "m", api_key = "k")
        val transport = fake_transport(
            ai_http_response(code = 200, body_text = """{"data":[{"id":"z"},{"id":"a"},{"id":""},{"id":"m"}]}""")
        )
        val client = ai_client(state, transport = transport)

        assertThat(client.fetch_models()).containsExactly("a", "m", "z").inOrder()
    }

    @Test
    fun `quick_test 返回回复文本与耗时`() {
        val state = ai_settings_state(provider = ai_provider.ZHIPU, base_url = "https://api.example.com/v1", model = "glm-4.6", api_key = "k")
        val transport = fake_transport(
            ai_http_response(code = 200, body_text = """{"choices":[{"message":{"content":"可用"}}]}""")
        )
        val client = ai_client(state, transport = transport, test_transport = transport)

        val (text, elapsed) = client.quick_test()

        assertThat(text).isEqualTo("可用")
        assertThat(elapsed).isAtLeast(0L)
    }
}
