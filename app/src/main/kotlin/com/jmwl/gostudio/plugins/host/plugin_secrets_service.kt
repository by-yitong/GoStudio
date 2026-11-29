package com.jmwl.gostudio.plugins.host

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.jmwl.gostudio.pluginapi.Secrets

internal class plugin_secrets_service(private val prefs: SharedPreferences) : Secrets {

    private val lock = Any()

    override fun get(key: String): String? = synchronized(lock) { prefs.getString(key, null) }

    override fun set(key: String, value: String) {
        synchronized(lock) { prefs.edit().putString(key, value).apply() }
    }

    override fun remove(key: String) {
        synchronized(lock) { prefs.edit().remove(key).apply() }
    }

    override fun keys(): Set<String> = synchronized(lock) { prefs.all.keys.toSet() }

    companion object {
        /** 把插件 id 编码成安全的 SharedPreferences 文件名:字母数字下划线保留,其余字符转成下划线加四位十六进制码。 */
        fun prefs_name_of(plugin_id: String): String {
            val encoded = StringBuilder("plugin_secrets_")
            for (unit in plugin_id) {
                if (unit in 'a'..'z' || unit in 'A'..'Z' || unit in '0'..'9' || unit == '_') {
                    encoded.append(unit)
                } else {
                    encoded.append('_')
                    encoded.append(unit.code.toString(16).padStart(4, '0'))
                }
            }
            return encoded.toString()
        }
    }
}

internal object plugin_secrets_store {

    var prefs_factory: (Context, String) -> SharedPreferences = { context, name -> encrypted_prefs(context, name) }

    /** 删除插件的所有 secrets 存储(含加密初始化失败留下的回退存储),卸载插件时调用。 */
    fun delete(context: Context, plugin_id: String) {
        val name = plugin_secrets_service.prefs_name_of(plugin_id)
        runCatching { context.deleteSharedPreferences(name) }
        runCatching { context.deleteSharedPreferences("${name}_fallback") }
    }

    /** 创建 Android 加密 SharedPreferences;加密组件初始化失败时回退到普通私有存储(文件名加 _fallback 后缀)。 */
    internal fun encrypted_prefs(context: Context, name: String): SharedPreferences = runCatching {
        EncryptedSharedPreferences.create(
            context,
            name,
            MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrElse {
        context.getSharedPreferences("${name}_fallback", Context.MODE_PRIVATE)
    }
}
