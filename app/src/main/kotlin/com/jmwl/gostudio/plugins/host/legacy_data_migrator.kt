package com.jmwl.gostudio.plugins.host

import android.content.Context
import java.io.File

internal object legacy_data_migrator {

    private const val SETTINGS_PREFS = "app_settings"
    private const val DONE_KEY = "legacy_plugin_migration_done"
    private const val LEGACY_PREFIX = "legacy."
    private const val AI_PREFS = "ai_settings"
    private const val GIT_PREFS = "gostudio_git_auth"
    private const val LEARN_PREFS = "learn_progress"
    private const val AI_PLUGIN_ID = "com.gostudio.ai"
    private const val GIT_PLUGIN_ID = "com.gostudio.git"
    private const val LEARN_PLUGIN_ID = "com.gostudio.learn"
    /** EncryptedSharedPreferences 底层文件里固定占用的内部条目数(加密键集两条),按原始条数与可解条数比对时扣除。 */
    private const val keyset_entries_in_encrypted_prefs = 2

    internal var done_reader: (Context) -> Boolean = { context ->
        context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE).getBoolean(DONE_KEY, false)
    }

    internal var done_writer: (Context) -> Boolean = { context ->
        context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(DONE_KEY, true).commit()
    }

    internal var secret_reader: (Context, String) -> Map<String, Any?>? = { context, name ->
        runCatching { plugin_secrets_store.encrypted_prefs(context, name).all }.getOrNull()
    }

    internal var plain_reader: (Context, String) -> Map<String, Any?>? = { context, name ->
        runCatching { context.getSharedPreferences(name, Context.MODE_PRIVATE).all }.getOrNull()
    }

    /** 直接读旧偏好文件统计原始条目总数(含解不开的条目),读取失败按 0 计;用于和能解出的条数比对,发现解不出的残留。 */
    internal var raw_entry_count: (Context, String) -> Int = { context, name ->
        runCatching { context.getSharedPreferences(name, Context.MODE_PRIVATE).all.size }.getOrDefault(0)
    }

    /** 写一条迁移进展的 INFO 日志(tag 为 legacy_data_migrator);抽成可替换变量便于测试。 */
    internal var info_logger: (String) -> Unit = { message ->
        android.util.Log.i("legacy_data_migrator", message)
    }

    /** 统计指定插件 storage 里当前的键数,用于迁移写入后的回读校验。 */
    internal var storage_key_count: (Context, String) -> Int = { context, plugin_id ->
        plugin_storage_service(plugin_data_dir(context, plugin_id)).keys().size
    }

    internal var secret_writer: (Context, String, String, String) -> Boolean = { context, prefs_name, key, value ->
        plugin_secrets_store.prefs_factory(context, prefs_name).edit().putString(key, value).commit()
    }

    internal var storage_writer: (Context, String, String, String) -> Boolean = { context, plugin_id, key, value ->
        plugin_storage_service(plugin_data_dir(context, plugin_id)).set(key, value)
        true
    }

    internal var prefs_deleter: (Context, String) -> Unit = { context, name ->
        runCatching { context.deleteSharedPreferences(name) }
    }

    internal var error_logger: (String, Throwable?) -> Unit = { message, error ->
        com.jmwl.gostudio.core.logging.logger_manager.e("legacy_data_migrator", message, error)
    }

    /** 执行一次性迁移:旧 AI/Git 插件偏好迁入各自 secrets、学习进度迁入插件 storage,全部成功后写完成标记;失败不标记,下次启动重试。 */
    fun run(context: Context) {
        try {
            if (done_reader(context)) return
            if (!migrate_to_secrets(context, AI_PLUGIN_ID, AI_PREFS)) return
            if (!migrate_to_secrets(context, GIT_PLUGIN_ID, GIT_PREFS)) return
            if (!migrate_to_storage(context, LEARN_PLUGIN_ID, LEARN_PREFS)) return
            if (!done_writer(context)) return
        } catch (error: Throwable) {
            error_logger("旧插件数据迁移失败,将在下次启动重试: ${error.message}", error)
        }
    }

    /** 把旧的明文回退存储与加密存储里的标量值以 legacy. 前缀写进插件 secrets;读取失败、有解不出的条目、写入失败或回读条数不对都中止并保留旧数据返回 false,全部成功才删除旧文件。 */
    private fun migrate_to_secrets(context: Context, plugin_id: String, old_name: String): Boolean {
        val entries = LinkedHashMap<String, String>()
        val fallback_entries = plain_reader(context, "${old_name}_fallback")
            ?: return abort(context, old_name, "读取旧的明文回退存储失败")
        for ((key, value) in fallback_entries) {
            scalar_text_of(value)?.let { text -> entries[LEGACY_PREFIX + key] = text }
        }
        val encrypted_entries = secret_reader(context, old_name)
            ?: return abort(context, old_name, "读取旧的加密存储失败")
        val unread = raw_entry_count(context, old_name) - encrypted_entries.size - keyset_entries_in_encrypted_prefs
        if (unread > 0) return abort(context, old_name, "旧的加密存储有 $unread 项解不出来")
        for ((key, value) in encrypted_entries) {
            scalar_text_of(value)?.let { text -> entries[LEGACY_PREFIX + key] = text }
        }
        val target_prefs = plugin_secrets_service.prefs_name_of(plugin_id)
        for ((key, value) in entries) {
            if (!secret_writer(context, target_prefs, key, value)) return abort(context, old_name, "写入插件的加密存储失败")
        }
        val written = secret_reader(context, target_prefs)
            ?.count { it.key.startsWith(LEGACY_PREFIX) }
            ?: return abort(context, old_name, "回读插件的加密存储失败")
        if (written < entries.size) return abort(context, old_name, "回读到的条数不对(写入 ${entries.size},回读 $written)")
        prefs_deleter(context, old_name)
        prefs_deleter(context, "${old_name}_fallback")
        info_logger("旧存储 $old_name 已迁入插件 $plugin_id,共 ${entries.size} 项")
        return true
    }

    /** 把旧偏好文件里的标量值写进插件 storage;读取失败、写入失败或回读条数不对都中止并保留旧数据返回 false,全部成功才删除旧文件。 */
    private fun migrate_to_storage(context: Context, plugin_id: String, old_name: String): Boolean {
        val entries = plain_reader(context, old_name) ?: return abort(context, old_name, "读取旧的明文存储失败")
        for ((key, value) in entries) {
            val text = scalar_text_of(value) ?: continue
            if (!storage_writer(context, plugin_id, key, text)) return abort(context, old_name, "写入插件的存储失败")
        }
        val stored = storage_key_count(context, plugin_id)
        if (stored < entries.count { scalar_text_of(it.value) != null }) {
            return abort(context, old_name, "回读插件的存储条数不对")
        }
        prefs_deleter(context, old_name)
        info_logger("旧存储 $old_name 已迁入插件 $plugin_id,共 ${entries.size} 项")
        return true
    }

    /** 记录中止原因并返回 false 表示本次迁移失败:旧数据原样保留,下次启动重试。 */
    private fun abort(context: Context, old_name: String, reason: String): Boolean {
        error_logger("旧存储 $old_name 迁移中止(保留旧数据,下次启动重试): $reason", null)
        return false
    }

    /** 把偏好值转成能写进文本存储的内容:字符串原样,数值与布尔转字面文本,null 和不认识的类型返回 null。 */
    internal fun scalar_text_of(value: Any?): String? = when (value) {
        null -> null
        is String -> value
        is Boolean -> value.toString()
        is Int -> value.toString()
        is Long -> value.toString()
        is Float -> value.toString()
        is Double -> value.toString()
        else -> null
    }

    private fun plugin_data_dir(context: Context, plugin_id: String): File =
        File(File(context.filesDir, "home/gostudio/plugin-data"), plugin_id)
}
