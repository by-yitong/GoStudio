package com.gostudio.ai

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * 把 HTTP 错误响应转成用户可读的消息：
 * 优先提取 JSON 里的 error.message（很多网关返回 {"error":{"message":...}}），
 * 再附上常见状态码的中文提示（401/403 密钥或权限、429 限流、5xx 服务端）。
 */
internal fun friendly_http_error(prefix: String, code: Int, body: String, fallback_message: String): String {
    val trimmed = body.trim().take(300)
    val detail = runCatching {
        val obj = JsonParser.parseString(trimmed).asJsonObject
        (obj.getAsJsonObject("error")?.get("message") ?: obj.get("message"))
            ?.takeIf { !it.isJsonNull }?.asString
    }.getOrNull()?.trim()?.ifBlank { null }
        ?: trimmed.ifBlank { fallback_message }
    val hint = when (code) {
        401, 403 -> "\n💡 请检查 API Key 是否有效，或切换到该 Key 有权限的模型（顶部可快捷切换）。"
        404 -> "\n💡 请检查 Base URL 和模型名是否正确。"
        429 -> "\n💡 请求过于频繁或额度不足，请稍后重试。"
        in 500..599 -> "\n💡 服务端错误，请稍后重试。"
        else -> ""
    }
    return "$prefix $code: $detail$hint"
}

/**
 * AI 流式响应回调。
 * - on_text: 收到一段文本增量（可能很短，如单个字/词），UI 累加显示
 * - on_reasoning: reasoning 模型的思考链增量（DeepSeek reasoning_content / Anthropic thinking block）
 * - on_done: 一轮回复完成，[tool_calls] 为模型要求调用的工具（可能为空）
 */
interface ai_stream_callback {
    fun on_text(delta: String)
    fun on_reasoning(delta: String) {}
    fun on_done(tool_calls: List<ai_tool_call>)
    fun on_error(message: String)
}

sealed class ai_stream_event {
    data class text(val delta: String) : ai_stream_event()
    data class reasoning(val delta: String) : ai_stream_event()
    data class done(val tool_calls: List<ai_tool_call>) : ai_stream_event()
    data class usage(val input_tokens: Long?, val output_tokens: Long?) : ai_stream_event()
    data class finish(val reason: String?) : ai_stream_event()
    data class error(val message: String) : ai_stream_event()
}

data class ai_http_request(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val stream: Boolean = false
)

class ai_http_response(
    val code: Int,
    val message: String = "",
    val body_text: String? = null,
    val body_lines: Sequence<String>? = null,
    private val on_close: () -> Unit = {}
) : AutoCloseable {
    override fun close() {
        on_close()
    }
}

fun interface ai_http_transport {
    /** 执行 HTTP 请求并返回响应；流式请求经 body_lines 按行读取，用完须 close 释放连接 */
    fun send(request: ai_http_request): ai_http_response
}

class okhttp_http_transport(
    private val connect_timeout_seconds: Long = 30,
    private val read_timeout_seconds: Long = 120,
    private val write_timeout_seconds: Long = 30,
    private val call_timeout_seconds: Long = 0
) : ai_http_transport {
    private val json_media_type = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(connect_timeout_seconds, TimeUnit.SECONDS)
        .readTimeout(read_timeout_seconds, TimeUnit.SECONDS)
        .writeTimeout(write_timeout_seconds, TimeUnit.SECONDS)
        .apply { if (call_timeout_seconds > 0) callTimeout(call_timeout_seconds, TimeUnit.SECONDS) }
        .build()

    /** 用 OkHttp 同步执行请求；stream=true 且成功时返回按行读取的响应体序列，close 时关闭底层响应 */
    override fun send(request: ai_http_request): ai_http_response {
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        if (request.method.equals("GET", ignoreCase = true)) {
            builder.get()
        } else {
            builder.post((request.body ?: "").toRequestBody(json_media_type))
        }
        val response = client.newCall(builder.build()).execute()
        if (request.stream && response.isSuccessful) {
            val stream = response.body?.byteStream()
            return if (stream != null) {
                ai_http_response(
                    code = response.code,
                    message = response.message,
                    body_lines = stream.bufferedReader(Charsets.UTF_8).lineSequence(),
                    on_close = { runCatching { response.close() } }
                )
            } else {
                response.close()
                ai_http_response(code = response.code, message = response.message, body_text = "")
            }
        }
        val text = response.use { it.body?.string() }
        return ai_http_response(code = response.code, message = response.message, body_text = text)
    }
}

interface ai_protocol {
    val display_name: String
    /** 组装一轮对话（消息 + 工具）的流式请求 */
    fun stream_request(messages: List<ai_message>, tools: List<Map<String, Any>>): ai_http_request
    /** 逐行解析 SSE 响应为事件流；遇错误产出 error 事件后终止 */
    fun parse_stream(lines: Sequence<String>): Sequence<ai_stream_event>
    /** 构造拉取模型列表的请求 */
    fun models_request(): ai_http_request
    /** 构造连接测试的最小非流式请求 */
    fun quick_test_request(test_model: String): ai_http_request
    /** 从连接测试响应体提取模型回复文本 */
    fun parse_quick_test(body: String): String
}

class openai_compatible_protocol(
    private val base_url: String,
    private val api_key: String,
    private val model: String
) : ai_protocol {
    override val display_name = "OpenAI"
    private val gson = Gson()

    /** 组装 OpenAI 兼容的 POST /chat/completions 流式请求（Bearer 鉴权） */
    override fun stream_request(messages: List<ai_message>, tools: List<Map<String, Any>>): ai_http_request {
        return ai_http_request(
            method = "POST",
            url = base_url.trimEnd('/') + "/chat/completions",
            headers = mapOf(
                "Authorization" to "Bearer $api_key",
                "Content-Type" to "application/json",
                "Accept" to "text/event-stream"
            ),
            body = build_request_body(messages, tools),
            stream = true
        )
    }

    private fun build_request_body(messages: List<ai_message>, tools: List<Map<String, Any>>): String {
        val payload = linkedMapOf<String, Any>(
            "model" to model,
            "messages" to messages.map { it.to_api_map() },
            "stream" to true
        )
        if (tools.isNotEmpty()) payload["tools"] = tools
        return gson.toJson(payload)
    }

    /** 解析 OpenAI 兼容 SSE：文本/思考增量逐条产出，tool_calls 跨 chunk 按序号累积，结尾统一产出 done */
    override fun parse_stream(lines: Sequence<String>): Sequence<ai_stream_event> = sequence {
        val tool_acc = mutableMapOf<Int, Triple<String, String, StringBuilder>>()
        for (line in lines) {
            if (!line.startsWith("data:")) continue
            val data = line.removePrefix("data:").trim()
            if (data == "[DONE]") break
            if (data.isEmpty()) continue
            val chunk = runCatching { JsonParser.parseString(data).asJsonObject }.getOrElse { continue }
            val choice = chunk.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject ?: continue
            chunk.get("error")?.asJsonObject?.let { err ->
                yield(ai_stream_event.error("API 错误: ${err.get("message")?.asString ?: data}"))
                return@sequence
            }
            val delta = choice.getAsJsonObject("delta") ?: continue
            delta.get("content")?.takeIf { !it.isJsonNull }?.asString?.let { if (it.isNotEmpty()) yield(ai_stream_event.text(it)) }
            // reasoning 思考链（DeepSeek/OpenAI o-series）：reasoning_content 或 reasoning 字段
            delta.get("reasoning_content")?.takeIf { !it.isJsonNull }?.asString?.let { if (it.isNotEmpty()) yield(ai_stream_event.reasoning(it)) }
            delta.get("reasoning")?.takeIf { !it.isJsonNull }?.asString?.let { if (it.isNotEmpty()) yield(ai_stream_event.reasoning(it)) }
            delta.getAsJsonArray("tool_calls")?.forEach { tcElem ->
                val tc = tcElem.asJsonObject
                val index = tc.get("index")?.asInt ?: 0
                val fn = tc.getAsJsonObject("function") ?: return@forEach
                val existing = tool_acc[index]
                val id = tc.get("id")?.takeIf { !it.isJsonNull }?.asString ?: existing?.first ?: ""
                val name = fn.get("name")?.takeIf { !it.isJsonNull }?.asString ?: existing?.second ?: ""
                val argsBuilder = existing?.third ?: StringBuilder()
                argsBuilder.append(fn.get("arguments")?.takeIf { !it.isJsonNull }?.asString ?: "")
                tool_acc[index] = Triple(id, name, argsBuilder)
            }
        }
        val tool_calls = tool_acc.toSortedMap().values.map { (id, name, args) ->
            ai_tool_call(id = id, name = name, arguments_json = args.toString())
        }
        yield(ai_stream_event.done(tool_calls))
    }

    /** 构造 GET /models（Bearer 鉴权）的模型列表请求 */
    override fun models_request(): ai_http_request {
        return ai_http_request(
            method = "GET",
            url = base_url.trimEnd('/') + "/models",
            headers = mapOf(
                "Authorization" to "Bearer $api_key",
                "Accept" to "application/json"
            )
        )
    }

    /** 构造 POST /chat/completions 的连接测试请求（max_tokens=64，限定回复「可用」） */
    override fun quick_test_request(test_model: String): ai_http_request {
        val payload = linkedMapOf<String, Any>(
            "model" to test_model,
            "max_tokens" to 64,
            "messages" to listOf(mapOf("role" to "user", "content" to QUICK_TEST_PROMPT))
        )
        return ai_http_request(
            method = "POST",
            url = base_url.trimEnd('/') + "/chat/completions",
            headers = mapOf(
                "Authorization" to "Bearer $api_key",
                "Content-Type" to "application/json"
            ),
            body = gson.toJson(payload)
        )
    }

    /** 从 choices[0].message.content 提取连接测试回复 */
    override fun parse_quick_test(body: String): String {
        val json = JsonParser.parseString(body).asJsonObject
        return json.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject
            ?.getAsJsonObject("message")?.get("content")?.takeIf { !it.isJsonNull }?.asString ?: ""
    }

    companion object {
        const val QUICK_TEST_PROMPT = "连接测试，请只回复两个字：可用"
    }
}

class anthropic_protocol(
    private val base_url: String,
    private val api_key: String,
    private val model: String
) : ai_protocol {
    override val display_name = "Anthropic"
    private val gson = Gson()

    // ============ Anthropic Messages API ============
    // 关键差异：system 是顶层字段；messages 只有 user/assistant；
    // tool 结果作为 user 消息的 content block（type=tool_result）；
    // tool 调用作为 assistant 的 content block（type=tool_use）。
    /** 组装 Anthropic POST /messages 流式请求（system 提为顶层字段） */
    override fun stream_request(messages: List<ai_message>, tools: List<Map<String, Any>>): ai_http_request {
        // 分离 system（第一条 system 消息）和对话消息
        val system_text = messages.firstOrNull { it.role == ai_message_role.SYSTEM }?.text ?: ""
        val conversation = messages.filter { it.role != ai_message_role.SYSTEM }
        return ai_http_request(
            method = "POST",
            url = base_url.trimEnd('/') + "/messages",
            headers = mapOf(
                "x-api-key" to api_key,
                "anthropic-version" to "2023-06-01",
                "Content-Type" to "application/json"
            ),
            body = build_anthropic_body(system_text, conversation, tools),
            stream = true
        )
    }

    private fun build_anthropic_body(system: String, conversation: List<ai_message>, tools: List<Map<String, Any>>): String {
        // Anthropic 要求：连续同角色消息必须合并（多个 tool 结果都是 user 角色，不能 user-user 相邻）
        val merged = merge_consecutive_same_role(conversation)
        val payload = linkedMapOf<String, Any>(
            "model" to model,
            "max_tokens" to 8192, // Anthropic 必填
            "system" to system,
            "stream" to true,
            "messages" to merged
        )
        // tools 转成 Anthropic 格式（input_schema 替代 parameters）
        if (tools.isNotEmpty()) {
            payload["tools"] = tools.map { t ->
                @Suppress("UNCHECKED_CAST")
                val fn = t["function"] as Map<String, Any>
                // parameters 现在是 JsonObject（to_api_tools 直接传对象），Anthropic 用 input_schema
                val schema = fn["parameters"] as JsonObject
                linkedMapOf<String, Any>(
                    "name" to fn["name"]!!,
                    "description" to fn["description"]!!,
                    "input_schema" to schema
                )
            }
        }
        return gson.toJson(payload)
    }

    /**
     * 合并连续同角色的消息（Anthropic 要求 role 必须交替 user/assistant）。
     * 把相邻同 role 的 content blocks 拼进同一个 message。
     */
    private fun merge_consecutive_same_role(conversation: List<ai_message>): List<Map<String, Any>> {
        val result = mutableListOf<Pair<String, MutableList<Map<String, Any>>>>()
        for (msg in conversation) {
            val role = when (msg.role) {
                ai_message_role.ASSISTANT -> "assistant"
                else -> "user"
            }
            val blocks = build_anthropic_content_blocks(msg)
            val last = result.lastOrNull()
            if (last != null && last.first == role) {
                last.second.addAll(blocks)
            } else {
                result.add(role to blocks.toMutableList())
            }
        }
        return result.map { mapOf("role" to it.first, "content" to it.second) }
    }

    /** 单条消息转 Anthropic content blocks（不含 role 包装） */
    private fun build_anthropic_content_blocks(msg: ai_message): List<Map<String, Any>> {
        val blocks = mutableListOf<Map<String, Any>>()
        if (msg.role == ai_message_role.TOOL) {
            blocks.add(mapOf(
                "type" to "tool_result",
                "tool_use_id" to msg.tool_call_id,
                "content" to msg.text
            ))
        } else {
            if (msg.text.isNotBlank()) blocks.add(mapOf("type" to "text", "text" to msg.text))
            for (tc in msg.tool_calls) {
                val input = runCatching { gson.fromJson(tc.arguments_json, JsonObject::class.java) }.getOrElse { JsonObject() }
                blocks.add(mapOf("type" to "tool_use", "id" to tc.id, "name" to tc.name, "input" to input))
            }
        }
        return blocks
    }

    /**
     * 解析 Anthropic SSE 流。
     * 事件类型：message_start / content_block_start / content_block_delta / content_block_stop / message_delta / message_stop
     * 关键：content_block_delta 的 delta.type=text_delta 时有 text；=input_json_delta 时有 partial_json（拼工具参数）
     */
    override fun parse_stream(lines: Sequence<String>): Sequence<ai_stream_event> = sequence {
        // 当前 content block 的工具累积：index -> (id, name, args_builder)
        val tool_blocks = mutableMapOf<Int, Triple<String, String, StringBuilder>>()
        var current_index = -1

        for (line in lines) {
            if (!line.startsWith("data:")) continue
            val data = line.removePrefix("data:").trim()
            if (data.isEmpty() || data == "[DONE]") continue
            val evt = runCatching { JsonParser.parseString(data).asJsonObject }.getOrElse { continue }

            // 错误
            evt.get("type")?.asString?.let { type ->
                when (type) {
                    "error" -> {
                        val err = evt.getAsJsonObject("error")
                        yield(ai_stream_event.error("Anthropic 错误: ${err?.get("message")?.asString ?: data}"))
                        return@sequence
                    }
                    "content_block_start" -> {
                        val idx = evt.get("index")?.asInt ?: 0
                        val block = evt.getAsJsonObject("content_block")
                        if (block?.get("type")?.asString == "tool_use") {
                            val id = block.get("id")?.asString ?: ""
                            val name = block.get("name")?.asString ?: ""
                            tool_blocks[idx] = Triple(id, name, StringBuilder())
                            current_index = idx
                        }
                    }
                    "content_block_delta" -> {
                        val idx = evt.get("index")?.asInt ?: current_index
                        val delta = evt.getAsJsonObject("delta")
                        when (delta?.get("type")?.asString) {
                            "text_delta" -> {
                                delta.get("text")?.takeIf { !it.isJsonNull }?.asString?.let {
                                    if (it.isNotEmpty()) yield(ai_stream_event.text(it))
                                }
                            }
                            "thinking_delta" -> {
                                // Anthropic extended thinking
                                delta.get("thinking")?.takeIf { !it.isJsonNull }?.asString?.let {
                                    if (it.isNotEmpty()) yield(ai_stream_event.reasoning(it))
                                }
                            }
                            "input_json_delta" -> {
                                val partial = delta.get("partial_json")?.takeIf { !it.isJsonNull }?.asString ?: ""
                                tool_blocks[idx]?.third?.append(partial)
                                current_index = idx
                            }
                        }
                    }
                    "message_stop" -> {
                        // 流结束，组装 tool_calls
                        yield(ai_stream_event.done(assemble_tool_calls(tool_blocks)))
                        return@sequence
                    }
                }
            }
        }
        // 兜底（没收到 message_stop）
        yield(ai_stream_event.done(assemble_tool_calls(tool_blocks)))
    }

    /** 把流中按序号累积的工具块组装成 tool_calls（按 index 排序，空参数补 {}） */
    private fun assemble_tool_calls(tool_blocks: Map<Int, Triple<String, String, StringBuilder>>): List<ai_tool_call> {
        return tool_blocks.toSortedMap().values.map { (id, name, args) ->
            ai_tool_call(id = id, name = name, arguments_json = args.toString().ifBlank { "{}" })
        }
    }

    /** 构造 GET /models?limit=1000（x-api-key 鉴权）的模型列表请求 */
    override fun models_request(): ai_http_request {
        // Anthropic 的 /v1/models 默认分页 20 条，带 limit 拉全量；响应与 OpenAI 一样是 data[].id
        return ai_http_request(
            method = "GET",
            url = base_url.trimEnd('/') + "/models" + "?limit=1000",
            headers = mapOf(
                "x-api-key" to api_key,
                "anthropic-version" to "2023-06-01",
                "Accept" to "application/json"
            )
        )
    }

    /** 构造 POST /messages 的连接测试请求（max_tokens=64，限定回复「可用」） */
    override fun quick_test_request(test_model: String): ai_http_request {
        val payload = linkedMapOf<String, Any>(
            "model" to test_model,
            "max_tokens" to 64,
            "messages" to listOf(mapOf("role" to "user", "content" to openai_compatible_protocol.QUICK_TEST_PROMPT))
        )
        return ai_http_request(
            method = "POST",
            url = base_url.trimEnd('/') + "/messages",
            headers = mapOf(
                "x-api-key" to api_key,
                "anthropic-version" to "2023-06-01",
                "Content-Type" to "application/json"
            ),
            body = gson.toJson(payload)
        )
    }

    /** 拼接响应 content blocks 中的 text 作为连接测试回复 */
    override fun parse_quick_test(body: String): String {
        val json = JsonParser.parseString(body).asJsonObject
        return json.getAsJsonArray("content")
            ?.mapNotNull { c -> c.asJsonObject.get("text")?.takeIf { !it.isJsonNull }?.asString }
            ?.joinToString("") ?: ""
    }
}

/**
 * AI API 客户端。按 provider.is_openai_compatible 选协议实现：
 * - OpenAI 兼容（智谱/DeepSeek/Kimi/OpenAI/xAI）：POST /chat/completions，标准 OpenAI 格式
 * - Anthropic：POST /messages，Messages API 格式（system 顶层、content blocks、tool_use）
 * HTTP 发送经 [ai_http_transport] 注入，协议层可用固定响应文本做单测。
 */
class ai_client(
    private val settings: ai_settings_state,
    private val transport: ai_http_transport = okhttp_http_transport(),
    private val test_transport: ai_http_transport =
        okhttp_http_transport(connect_timeout_seconds = 10, read_timeout_seconds = 20, call_timeout_seconds = 25)
) {
    // 粘贴的 key/URL/模型名常带首尾空格换行（旧数据也可能存了带空白的），发请求前统一裁掉
    private val base_url = settings.base_url.trim()
    private val api_key = settings.api_key.trim()
    private val model = settings.model.trim()

    private val protocol: ai_protocol = if (settings.provider.is_openai_compatible) {
        openai_compatible_protocol(base_url, api_key, model)
    } else {
        anthropic_protocol(base_url, api_key, model)
    }

    private val ai_http_response.isSuccessful: Boolean
        get() = code in 200..299

    suspend fun stream_chat(
        messages: List<ai_message>,
        tools: List<Map<String, Any>>,
        callback: ai_stream_callback
    ) {
        if (!settings.is_configured()) {
            callback.on_error("AI 未配置：请在设置里填写 base_url、model、api_key")
            return
        }
        try {
            val request = protocol.stream_request(messages, tools)
            transport.send(request).use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body_text?.take(500) ?: ""
                    Log.e("GoStudio_AI", "${protocol.display_name} 请求失败 ${response.code}\nURL: ${request.url}\n响应: $errBody")
                    callback.on_error(friendly_http_error("请求失败", response.code, errBody, response.message))
                    return
                }
                dispatch_events(protocol.parse_stream(response.body_lines ?: emptySequence()), callback)
            }
        } catch (e: Exception) {
            callback.on_error("网络错误: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** 把协议层事件流转发给回调（text/reasoning/done）；error 回调后终止，usage/finish 忽略 */
    private fun dispatch_events(events: Sequence<ai_stream_event>, callback: ai_stream_callback) {
        for (event in events) {
            when (event) {
                is ai_stream_event.text -> callback.on_text(event.delta)
                is ai_stream_event.reasoning -> callback.on_reasoning(event.delta)
                is ai_stream_event.done -> callback.on_done(event.tool_calls)
                is ai_stream_event.error -> {
                    callback.on_error(event.message)
                    return
                }
                is ai_stream_event.usage -> {}
                is ai_stream_event.finish -> {}
            }
        }
    }

    /**
     * 拉取可用模型列表。OpenAI 兼容端点 GET /models（Bearer）；
     * Anthropic 也有 /v1/models（x-api-key + anthropic-version，默认分页 20 条故带 limit）。
     * 两者的响应都是 data[].id 结构，解析方式一致。
     * @return 模型 id 排序列表；失败抛异常由调用方提示
     */
    fun fetch_models(): List<String> {
        val request = protocol.models_request()
        transport.send(request).use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body_text?.take(300) ?: ""
                throw RuntimeException(friendly_http_error("获取模型列表失败", response.code, errBody, response.message))
            }
            val body = response.body_text ?: throw RuntimeException("空响应")
            val json = JsonParser.parseString(body).asJsonObject
            val data = json.getAsJsonArray("data") ?: throw RuntimeException("响应无 data 字段")
            return data.mapNotNull { elem ->
                runCatching { elem.asJsonObject.get("id")?.takeIf { !it.isJsonNull }?.asString }.getOrNull()
            }.filter { it.isNotBlank() }.sorted()
        }
    }

    /**
     * 连接测试（参考 OpenMinis 的 ModelQuickTestSheet）：发一条最小非流式请求，
     * 确认「这个模型 + 这把密钥」真的能用。返回 (回复文本, 耗时毫秒)；失败抛异常。
     * [test_model] 允许临时测任意模型（模型列表批量测试），默认测当前配置的模型。
     */
    fun quick_test(test_model: String = model): Pair<String, Long> {
        val started = System.currentTimeMillis()
        val request = protocol.quick_test_request(test_model)
        test_transport.send(request).use { response ->
            if (!response.isSuccessful) {
                throw RuntimeException(friendly_http_error("连接测试失败", response.code, response.body_text?.take(300) ?: "", response.message))
            }
            val text = protocol.parse_quick_test(response.body_text ?: "")
            return text.trim() to (System.currentTimeMillis() - started)
        }
    }
}
