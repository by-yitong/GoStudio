package com.gostudio.ai

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.Secrets
import org.junit.Test

private class fake_secrets : Secrets {
    val map = linkedMapOf<String, String>()
    override fun get(key: String): String? = map[key]
    override fun set(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    override fun keys(): Set<String> = map.keys.toSet()
}

class ai_settings_store_test {

    @Test
    fun `保存后重新加载一致`() {
        val secrets = fake_secrets()
        val store = ai_settings_store(secrets)
        val state = ai_settings_state(
            provider = ai_provider.DEEPSEEK,
            base_url = "https://api.example.com/v1",
            model = "deepseek-chat",
            api_key = "sk-test-123",
            api_keys = mapOf(ai_provider.ZHIPU to "zhipu-key", ai_provider.DEEPSEEK to "sk-test-123"),
            active_instance_id = "",
            custom_models = mapOf("https://api.example.com/v1" to listOf("deepseek-chat", "deepseek-reasoner")),
            max_context_chars = 123_456,
            auto_compact = false,
            compact_threshold_percent = 70,
            enable_tools = false,
            enable_bash = false,
            enable_write = false,
            max_agent_iterations = 9,
            thinking_depth = 2,
            custom_system_prompt = "始终用中文",
            conversation_tone = "concise",
            show_thinking_process = false,
            auto_expand_thinking = true,
            instances = listOf(
                provider_instance(
                    id = "inst-1",
                    label = "自定义中转",
                    provider = ai_provider.CUSTOM,
                    base_url = "https://relay.example.com/v1",
                    model = "my-model",
                    api_key = " relay key ",
                    enabled = false,
                    models = listOf("my-model", "other"),
                    hidden_models = listOf("other"),
                    model_caps = mapOf("my-model" to model_capabilities(context_tokens = 128_000, supports_image = true))
                )
            )
        )

        store.save_ai_settings(state)
        val loaded = store.load_ai_settings()

        assertThat(loaded.provider).isEqualTo(ai_provider.DEEPSEEK)
        assertThat(loaded.base_url).isEqualTo("https://api.example.com/v1")
        assertThat(loaded.model).isEqualTo("deepseek-chat")
        assertThat(loaded.api_key).isEqualTo("sk-test-123")
        assertThat(loaded.api_keys).containsExactlyEntriesIn(mapOf(ai_provider.ZHIPU to "zhipu-key", ai_provider.DEEPSEEK to "sk-test-123"))
        assertThat(loaded.custom_models).containsExactlyEntriesIn(mapOf("https://api.example.com/v1" to listOf("deepseek-chat", "deepseek-reasoner")))
        assertThat(loaded.max_context_chars).isEqualTo(123_456)
        assertThat(loaded.auto_compact).isFalse()
        assertThat(loaded.compact_threshold_percent).isEqualTo(70)
        assertThat(loaded.enable_tools).isFalse()
        assertThat(loaded.enable_bash).isFalse()
        assertThat(loaded.enable_write).isFalse()
        assertThat(loaded.max_agent_iterations).isEqualTo(9)
        assertThat(loaded.thinking_depth).isEqualTo(2)
        assertThat(loaded.custom_system_prompt).isEqualTo("始终用中文")
        assertThat(loaded.conversation_tone).isEqualTo("concise")
        assertThat(loaded.show_thinking_process).isFalse()
        assertThat(loaded.auto_expand_thinking).isTrue()
        assertThat(loaded.instances).hasSize(1)
        val inst = loaded.instances.first()
        assertThat(inst.id).isEqualTo("inst-1")
        assertThat(inst.provider).isEqualTo(ai_provider.CUSTOM)
        assertThat(inst.base_url).isEqualTo("https://relay.example.com/v1")
        assertThat(inst.api_key).isEqualTo("relaykey")
        assertThat(inst.enabled).isFalse()
        assertThat(inst.models).containsExactly("my-model", "other")
        assertThat(inst.hidden_models).containsExactly("other")
        assertThat(inst.model_caps["my-model"]!!.context_tokens).isEqualTo(128_000)
        assertThat(inst.model_caps["my-model"]!!.supports_image).isTrue()
    }

    @Test
    fun `确实写进了注入的加密存储`() {
        val secrets = fake_secrets()
        val store = ai_settings_store(secrets)

        store.save_ai_settings(ai_settings_state(api_key = "sk-abc"))

        assertThat(secrets.keys()).containsExactly("settings")
        val raw = secrets["settings"]!!
        assertThat(raw).contains("\"api_key\"")
        assertThat(raw).contains("sk-abc")
    }

    @Test
    fun `保存后缓存同步更新_读取走缓存不再读存储`() {
        val secrets = fake_secrets()
        val store = ai_settings_store(secrets)
        val first = ai_settings_state(model = "glm-4.6")
        store.save_ai_settings(first)

        assertThat(store.cached_ai_settings()).isSameInstanceAs(first)

        // 绕过 store 直接改底层存储：缓存没失效前读到的还是缓存值
        secrets.set("settings", "{\"model\":\"changed-model\"}")
        assertThat(store.cached_ai_settings().model).isEqualTo("glm-4.6")

        val second = store.load_ai_settings()
        assertThat(second.model).isEqualTo("changed-model")
        assertThat(second.active_instance_id).isEmpty()
    }

    @Test
    fun `首次加载返回默认状态并带一个当前提供商的实例`() {
        val store = ai_settings_store(fake_secrets())

        val state = store.load_ai_settings()

        assertThat(state.provider).isEqualTo(ai_provider.ZHIPU)
        assertThat(state.instances).hasSize(1)
        assertThat(state.instances.first().provider).isEqualTo(ai_provider.ZHIPU)
        assertThat(state.active_instance_id).isEqualTo(state.instances.first().id)
        assertThat(state.is_configured()).isFalse()
    }

    @Test
    fun `存储内容损坏时回退默认状态`() {
        val secrets = fake_secrets()
        secrets.set("settings", "not-json{{{")
        val store = ai_settings_store(secrets)

        val state = store.load_ai_settings()

        assertThat(state.provider).isEqualTo(ai_provider.ZHIPU)
        assertThat(state.api_key).isEmpty()
        assertThat(state.instances).hasSize(1)
    }

    @Test
    fun `有 legacy 无新键时还原旧设置并删除 legacy 键`() {
        val secrets = fake_secrets()
        secrets.set("legacy.provider", "DEEPSEEK")
        secrets.set("legacy.base_url", "https://api.example.com/v1")
        secrets.set("legacy.model", "deepseek-chat")
        secrets.set("legacy.api_key", "sk-old")
        secrets.set("legacy.api_keys_json", """{"DEEPSEEK":"sk-old","ZHIPU":"zhipu-key"}""")
        secrets.set("legacy.custom_models_json", """{"https://api.example.com/v1":["deepseek-chat","deepseek-reasoner"]}""")
        secrets.set("legacy.max_context_chars", "123456")
        secrets.set("legacy.enable_tools", "false")
        secrets.set("legacy.thinking_depth", "2")
        secrets.set("legacy.show_thinking_process", "false")
        secrets.set("legacy.custom_system_prompt", "始终用中文")
        secrets.set("legacy.auto_expand_thinking", "true")
        val store = ai_settings_store(secrets)

        val state = store.load_ai_settings()

        assertThat(state.provider).isEqualTo(ai_provider.DEEPSEEK)
        assertThat(state.base_url).isEqualTo("https://api.example.com/v1")
        assertThat(state.model).isEqualTo("deepseek-chat")
        assertThat(state.api_key).isEqualTo("sk-old")
        assertThat(state.api_keys).containsExactlyEntriesIn(
            mapOf(ai_provider.DEEPSEEK to "sk-old", ai_provider.ZHIPU to "zhipu-key")
        )
        assertThat(state.custom_models).containsExactlyEntriesIn(
            mapOf("https://api.example.com/v1" to listOf("deepseek-chat", "deepseek-reasoner"))
        )
        assertThat(state.max_context_chars).isEqualTo(123_456)
        assertThat(state.enable_tools).isFalse()
        assertThat(state.thinking_depth).isEqualTo(2)
        assertThat(state.show_thinking_process).isFalse()
        assertThat(state.custom_system_prompt).isEqualTo("始终用中文")
        assertThat(state.auto_expand_thinking).isTrue()
        // 无 instances_json：按旧版规则迁出多实例（当前提供商带 base_url/model/key/模型缓存，其余有 key 的各一个）
        assertThat(state.instances).hasSize(2)
        val active = state.instances.first()
        assertThat(active.provider).isEqualTo(ai_provider.DEEPSEEK)
        assertThat(active.base_url).isEqualTo("https://api.example.com/v1")
        assertThat(active.model).isEqualTo("deepseek-chat")
        assertThat(active.api_key).isEqualTo("sk-old")
        assertThat(active.models).containsExactly("deepseek-chat", "deepseek-reasoner")
        val zhipu = state.instances[1]
        assertThat(zhipu.provider).isEqualTo(ai_provider.ZHIPU)
        assertThat(zhipu.api_key).isEqualTo("zhipu-key")
        assertThat(state.active_instance_id).isEqualTo(active.id)
        // 导入是一次性的：settings 键已写入，legacy.* 全部清除
        assertThat(secrets.keys()).containsExactly("settings")
        val reloaded = ai_settings_store(secrets).load_ai_settings()
        assertThat(reloaded.model).isEqualTo("deepseek-chat")
        assertThat(reloaded.instances).hasSize(2)
    }

    @Test
    fun `已有 settings 新键时不导入也不动 legacy 键`() {
        val secrets = fake_secrets()
        val store = ai_settings_store(secrets)
        store.save_ai_settings(ai_settings_state(model = "glm-4.6"))
        secrets.set("legacy.model", "old-model")
        secrets.set("legacy.api_key", "sk-old")

        val state = store.load_ai_settings()

        assertThat(state.model).isEqualTo("glm-4.6")
        assertThat(state.api_key).isEmpty()
        assertThat(secrets.keys()).containsExactly("settings", "legacy.model", "legacy.api_key")
        assertThat(secrets["legacy.model"]).isEqualTo("old-model")
    }

    @Test
    fun `legacy 单个 JSON 坏_明文值保留并删除 legacy 键`() {
        val secrets = fake_secrets()
        secrets.set("legacy.instances_json", "not-json{{{")
        secrets.set("legacy.api_keys_json", "not-json{{{")
        secrets.set("legacy.custom_models_json", "not-json{{{")
        secrets.set("legacy.api_key", "sk-old")
        secrets.set("legacy.model", "deepseek-chat")
        val store = ai_settings_store(secrets)

        val state = store.load_ai_settings()

        assertThat(state.provider).isEqualTo(ai_provider.ZHIPU)
        assertThat(state.api_key).isEqualTo("sk-old")
        assertThat(state.model).isEqualTo("deepseek-chat")
        assertThat(state.base_url).isEqualTo(ai_provider.ZHIPU.base_url)
        assertThat(state.api_keys).isEmpty()
        assertThat(state.instances).isEmpty()
        assertThat(state.active_instance_id).isEmpty()
        assertThat(secrets.keys()).containsExactly("settings")
        assertThat(ai_settings_store(secrets).load_ai_settings().api_key).isEqualTo("sk-old")
    }

    @Test
    fun `legacy provider 无法解析_整体回默认并删除 legacy 键`() {
        val secrets = fake_secrets()
        secrets.set("legacy.provider", "NOT_A_PROVIDER")
        secrets.set("legacy.api_key", "sk-old")
        val store = ai_settings_store(secrets)

        val state = store.load_ai_settings()

        assertThat(state.provider).isEqualTo(ai_provider.ZHIPU)
        assertThat(state.api_key).isEmpty()
        assertThat(state.instances).hasSize(1)
        assertThat(state.instances.first().provider).isEqualTo(ai_provider.ZHIPU)
        assertThat(state.active_instance_id).isEqualTo(state.instances.first().id)
        assertThat(secrets.keys()).containsExactly("settings")
    }

    @Test
    fun `导入落盘失败时保留 legacy 键下次再试`() {
        val backing = linkedMapOf(
            "legacy.provider" to "DEEPSEEK",
            "legacy.model" to "deepseek-chat",
            "legacy.api_key" to "sk-old"
        )
        val secrets = object : Secrets {
            override fun get(key: String): String? = backing[key]
            override fun set(key: String, value: String) { throw IllegalStateException("io") }
            override fun remove(key: String) { backing.remove(key) }
            override fun keys(): Set<String> = backing.keys.toSet()
        }
        val store = ai_settings_store(secrets)

        val state = store.load_ai_settings()

        assertThat(state.provider).isEqualTo(ai_provider.DEEPSEEK)
        assertThat(state.api_key).isEqualTo("sk-old")
        assertThat(backing.keys).contains("legacy.api_key")
        assertThat(backing.keys).doesNotContain("settings")
    }

    @Test
    fun `保存失败时不更新内存缓存并返回 false`() {
        val secrets = object : Secrets {
            override fun get(key: String): String? = null
            override fun set(key: String, value: String) { throw IllegalStateException("io") }
            override fun remove(key: String) {}
            override fun keys(): Set<String> = emptySet()
        }
        val store = ai_settings_store(secrets)

        val ok = store.save_ai_settings(ai_settings_state(model = "some-other-model"))

        assertThat(ok).isFalse()
        assertThat(store.cached_ai_settings().model).isEqualTo("glm-4.6")
    }
}
