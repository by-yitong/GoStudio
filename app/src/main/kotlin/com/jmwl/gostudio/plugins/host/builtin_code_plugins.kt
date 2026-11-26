package com.jmwl.gostudio.plugins.host

import android.content.Context
import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.plugins.plugin_install_source
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.plugins.plugin_manifest
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

object builtin_code_plugins {

    private const val LOG_TAG = "builtin_code_plugins"
    private const val ASSETS_DIR = "plugins-code"

    /** 释放随 APK 发布的内置代码插件(assets/plugins-code/<id>.zip);目录不存在时安全空转 */
    fun release(context: Context) {
        val names = runCatching { context.assets.list(ASSETS_DIR) }.getOrNull()
        if (names.isNullOrEmpty()) return
        release_from(context, names.map { id -> id to { context.assets.open("$ASSETS_DIR/$id") } })
    }

    internal fun release_from(context: Context, plugins: List<Pair<String, () -> InputStream>>) {
        for ((id, open_zip) in plugins) {
            runCatching { release_one(context, id, open_zip) }.onFailure { error ->
                logger_manager.e(LOG_TAG, "内置代码插件 $id 释放失败: ${error.message}", error)
            }
        }
    }

    private fun release_one(context: Context, id: String, open_zip: () -> InputStream) {
        val bytes = open_zip().use { it.readBytes() }
        val manifest = manifest_text_of(bytes)?.let { plugin_manifest.from_json(it) }
        if (manifest == null) {
            logger_manager.w(LOG_TAG, "内置代码插件 $id 缺少有效的 manifest.json,跳过")
            return
        }
        if (manifest.id != id) {
            logger_manager.w(LOG_TAG, "内置代码插件 $id 与 manifest id ${manifest.id} 不一致,跳过")
            return
        }
        val installed_version = plugin_manager.all().firstOrNull { it.id == id }?.manifest?.version
        if (installed_version == manifest.version) return
        bytes.inputStream().use { stream ->
            plugin_manager.install(context, stream, plugin_install_source.BUILTIN)
                .onFailure { error ->
                    logger_manager.e(LOG_TAG, "内置代码插件 $id 安装失败: ${error.message}", error)
                }
        }
        plugin_manager.set_enabled(id, true)
        logger_manager.i(LOG_TAG, "内置代码插件已释放: $id v${manifest.version}")
    }

    private fun manifest_text_of(zip_bytes: ByteArray): String? = runCatching {
        ZipInputStream(ByteArrayInputStream(zip_bytes).buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory &&
                    (entry.name == "manifest.json" || entry.name.endsWith("/manifest.json"))
                ) {
                    return@use zip.readBytes().toString(Charsets.UTF_8)
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
            null
        }
    }.getOrNull()
}
