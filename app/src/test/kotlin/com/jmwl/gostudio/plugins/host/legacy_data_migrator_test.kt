package com.jmwl.gostudio.plugins.host

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test

class legacy_data_migrator_test {

    private val plain_stores = LinkedHashMap<String, test_memory_prefs>()
    private val secret_stores = LinkedHashMap<String, test_memory_prefs>()
    private val storage_values = LinkedHashMap<String, LinkedHashMap<String, String>>()
    private val deleted = LinkedHashSet<String>()
    private val written_secret_keys = LinkedHashSet<String>()
    private var write_should_fail = false
    private var done = false
    private var run_count = 0
    private val info_logs = mutableListOf<String>()

    private val context = ContextWrapper(null)

    @Before
    fun inject() {
        deleted.clear()
        written_secret_keys.clear()
        write_should_fail = false
        done = false
        run_count = 0

        legacy_data_migrator.done_reader = { done }
        legacy_data_migrator.done_writer = {
            if (write_should_fail) false else {
                done = true
                true
            }
        }
        legacy_data_migrator.plain_reader = { _, name ->
            (plain_stores[name] ?: test_memory_prefs().also { plain_stores[name] = it }).all
        }
        legacy_data_migrator.secret_reader = { _, name ->
            (secret_stores[name] ?: test_memory_prefs().also { secret_stores[name] = it }).all
        }
        legacy_data_migrator.secret_writer = { _, prefs_name, key, _ ->
            if (write_should_fail) {
                false
            } else {
                written_secret_keys.add("$prefs_name/$key")
                (secret_stores[prefs_name] ?: test_memory_prefs().also { secret_stores[prefs_name] = it })
                    .edit().putString(key, "written").apply()
                true
            }
        }
        legacy_data_migrator.storage_writer = { _, plugin_id, key, value ->
            if (write_should_fail) {
                false
            } else {
                storage_values.getOrPut(plugin_id) { LinkedHashMap() }[key] = value
                true
            }
        }
        legacy_data_migrator.prefs_deleter = { _, name -> deleted.add(name) }
        legacy_data_migrator.error_logger = { _, _ -> }
        legacy_data_migrator.raw_entry_count = { _, name -> secret_stores[name]?.all?.size ?: 0 }
        legacy_data_migrator.storage_key_count = { _, plugin_id -> storage_values[plugin_id]?.size ?: 0 }
        legacy_data_migrator.info_logger = { info_logs.add(it) }
        info_logs.clear()
    }

    @After
    fun restore() {
        plain_stores.clear()
        secret_stores.clear()
        storage_values.clear()
    }

    private fun run() {
        run_count++
        legacy_data_migrator.run(context)
    }

    private fun plain(name: String, seed: Map<String, Any?>): test_memory_prefs {
        val prefs = plain_stores.getOrPut(name) { test_memory_prefs() }
        seed.forEach { (key, value) ->
            when (value) {
                is String -> prefs.edit().putString(key, value).apply()
                is Boolean -> prefs.edit().putBoolean(key, value).apply()
                is Int -> prefs.edit().putInt(key, value).apply()
                is Long -> prefs.edit().putLong(key, value).apply()
                is Float -> prefs.edit().putFloat(key, value).apply()
                else -> Unit
            }
        }
        return prefs
    }

    private fun encrypted(name: String, seed: Map<String, Any?>): test_memory_prefs {
        val prefs = secret_stores.getOrPut(name) { test_memory_prefs() }
        seed.forEach { (key, value) ->
            when (value) {
                is String -> prefs.edit().putString(key, value).apply()
                is Boolean -> prefs.edit().putBoolean(key, value).apply()
                is Int -> prefs.edit().putInt(key, value).apply()
                else -> Unit
            }
        }
        return prefs
    }

    @Test
    fun `旧 AI 设置三类值都搬成字符串且键带 legacy 前缀`() {
        val store = encrypted("ai_settings", mapOf("provider" to "ZHIPU", "enable_tools" to true, "max_context_chars" to 200_000))
        store.edit().putStringSet("tags", mutableSetOf("a")).apply()

        run()

        val target = "plugin_secrets_com_002egostudio_002eai"
        assertThat(written_secret_keys).containsAtLeast(
            "$target/legacy.provider",
            "$target/legacy.enable_tools",
            "$target/legacy.max_context_chars"
        )
        assertThat(written_secret_keys.none { it.endsWith("legacy.tags") }).isTrue()
        assertThat(deleted).containsAtLeast("ai_settings", "ai_settings_fallback")
        assertThat(done).isTrue()
    }

    @Test
    fun `旧 Git 凭据搬进 Git 插件加密存储`() {
        encrypted("gostudio_git_auth", mapOf("git_auth_config" to "{}", "extra_flag" to false))

        run()

        assertThat(written_secret_keys).containsAtLeast(
            "plugin_secrets_com_002egostudio_002egit/legacy.git_auth_config",
            "plugin_secrets_com_002egostudio_002egit/legacy.extra_flag"
        )
        assertThat(deleted).containsAtLeast("gostudio_git_auth", "gostudio_git_auth_fallback")
    }

    @Test
    fun `加密存储初始化失败时的明文回退数据也会被搬走`() {
        plain("ai_settings_fallback", mapOf("api_key" to "sk-legacy"))

        run()

        assertThat(written_secret_keys).contains("plugin_secrets_com_002egostudio_002eai/legacy.api_key")
    }

    @Test
    fun `旧学习进度转成字符串进学习插件 storage`() {
        plain("learn_progress", mapOf("learn.completed.lesson_1" to "step1,step2", "learn.resume.step" to 3))

        run()

        val values = storage_values.getValue("com.gostudio.learn")
        assertThat(values["learn.completed.lesson_1"]).isEqualTo("step1,step2")
        assertThat(values["learn.resume.step"]).isEqualTo("3")
        assertThat(deleted).contains("learn_progress")
    }

    @Test
    fun `写失败不删旧也不标记完成 重跑能成功`() {
        encrypted("ai_settings", mapOf("provider" to "ZHIPU"))
        write_should_fail = true

        run()

        assertThat(deleted).isEmpty()
        assertThat(done).isFalse()

        write_should_fail = false
        run()

        assertThat(written_secret_keys).contains("plugin_secrets_com_002egostudio_002eai/legacy.provider")
        assertThat(deleted).containsAtLeast("ai_settings", "ai_settings_fallback", "learn_progress")
        assertThat(done).isTrue()
    }

    @Test
    fun `读取旧的加密存储失败时中止 不删旧数据 不写完成标记 下次重跑`() {
        encrypted("ai_settings", mapOf("api_key" to "sk-old"))
        val normal_reader: (android.content.Context, String) -> Map<String, Any?>? = { _, name ->
            (secret_stores[name] ?: test_memory_prefs().also { secret_stores[name] = it }).all
        }
        legacy_data_migrator.secret_reader = { ctx, name -> if (name == "ai_settings") null else normal_reader(ctx, name) }

        run()

        assertThat(deleted).isEmpty()
        assertThat(done).isFalse()
        assertThat(written_secret_keys).isEmpty()

        legacy_data_migrator.secret_reader = normal_reader
        run()

        assertThat(written_secret_keys).contains("plugin_secrets_com_002egostudio_002eai/legacy.api_key")
        assertThat(deleted).containsAtLeast("ai_settings", "ai_settings_fallback")
        assertThat(done).isTrue()
    }

    @Test
    fun `旧的加密存储有解不出来的条目时中止`() {
        encrypted("ai_settings", mapOf("provider" to "ZHIPU"))
        legacy_data_migrator.raw_entry_count = { _, name -> if (name == "ai_settings") 9 else 0 }

        run()

        assertThat(deleted).isEmpty()
        assertThat(done).isFalse()
        assertThat(written_secret_keys).isEmpty()
    }

    @Test
    fun `写入后回读条数不对时中止 不删旧数据`() {
        encrypted("ai_settings", mapOf("provider" to "ZHIPU", "api_key" to "sk-old"))
        legacy_data_migrator.secret_reader = { _, name ->
            if (name.startsWith("plugin_secrets_")) emptyMap() else secret_stores[name]?.all
        }

        run()

        assertThat(written_secret_keys).hasSize(2)
        assertThat(deleted).isEmpty()
        assertThat(done).isFalse()
    }

    @Test
    fun `迁移成功时记录每个存储迁入的条数`() {
        encrypted("ai_settings", mapOf("provider" to "ZHIPU", "api_key" to "sk-old"))
        plain("learn_progress", mapOf("learn.resume.step" to 2))

        run()

        assertThat(info_logs).containsExactly(
            "旧存储 ai_settings 已迁入插件 com.gostudio.ai,共 2 项",
            "旧存储 gostudio_git_auth 已迁入插件 com.gostudio.git,共 0 项",
            "旧存储 learn_progress 已迁入插件 com.gostudio.learn,共 1 项"
        )
    }

    @Test
    fun `已标记完成则不再跑`() {
        done = true

        run()

        assertThat(written_secret_keys).isEmpty()
        assertThat(deleted).isEmpty()
        assertThat(storage_values).isEmpty()
        assertThat(run_count).isEqualTo(1)
    }

    @Test
    fun `旧存储不存在时安静通过`() {
        run()

        assertThat(written_secret_keys).isEmpty()
        assertThat(storage_values).isEmpty()
        assertThat(done).isTrue()
    }

    @Test
    fun `标量值统一转十进制字符串 其他类型跳过`() {
        assertThat(legacy_data_migrator.scalar_text_of("text")).isEqualTo("text")
        assertThat(legacy_data_migrator.scalar_text_of(false)).isEqualTo("false")
        assertThat(legacy_data_migrator.scalar_text_of(42)).isEqualTo("42")
        assertThat(legacy_data_migrator.scalar_text_of(7L)).isEqualTo("7")
        assertThat(legacy_data_migrator.scalar_text_of(1.5f)).isEqualTo("1.5")
        assertThat(legacy_data_migrator.scalar_text_of(2.25)).isEqualTo("2.25")
        assertThat(legacy_data_migrator.scalar_text_of(setOf("a"))).isNull()
        assertThat(legacy_data_migrator.scalar_text_of(null)).isNull()
    }
}
