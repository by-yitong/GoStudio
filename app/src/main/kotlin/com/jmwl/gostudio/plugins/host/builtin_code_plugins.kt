package com.jmwl.gostudio.plugins.host

import android.content.Context
import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.plugins.plugin_install_source
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.plugins.plugin_manifest
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

object builtin_code_plugins {

    private const val LOG_TAG = "builtin_code_plugins"
    private const val ASSETS_DIR = "plugins-code"

    internal var staging_dir: File? = null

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
        val installed_version = plugin_manager.all().firstOrNull { it.id == id }?.manifest?.version
        val record = plugin_manager.released_record_of(id)
        if (record != null &&
            installed_version == record.version &&
            plugin_manager.host_version(context) == record.app_version_code
        ) {
            return
        }
        val parent = staging_dir ?: context.cacheDir
        val staging = File(parent, "builtin-code-$id-${System.nanoTime()}.zip")
        try {
            open_zip().use { input -> staging.outputStream().use { input.copyTo(it) } }
            val manifest = manifest_text_of(staging)?.let { plugin_manifest.from_json(it) }
            if (manifest == null) {
                logger_manager.w(LOG_TAG, "内置代码插件 $id 缺少有效的 manifest.json,跳过")
                return
            }
            if (manifest.id != id) {
                logger_manager.w(LOG_TAG, "内置代码插件 $id 与 manifest id ${manifest.id} 不一致,跳过")
                return
            }
            if (installed_version != manifest.version) {
                val result = staging.inputStream().use { stream ->
                    plugin_manager.install(context, stream, plugin_install_source.BUILTIN)
                }
                if (result.isFailure) {
                    logger_manager.e(LOG_TAG, "内置代码插件 $id 安装失败: ${result.exceptionOrNull()?.message}")
                    return
                }
                plugin_manager.set_enabled(id, true)
                logger_manager.i(LOG_TAG, "内置代码插件已释放: $id v${manifest.version}")
            }
            plugin_manager.set_released_record(id, manifest.version, plugin_manager.host_version(context))
        } finally {
            staging.delete()
        }
    }

    private fun manifest_text_of(zip_file: File): String? = runCatching {
        ZipFile(zip_file).use { zip ->
            val entry = zip.getEntry("manifest.json")
                ?: zip.entries().asSequence().firstOrNull {
                    !it.isDirectory && Regex("[^/]+/manifest\\.json").matches(it.name)
                }
                ?: return@use null
            zip.getInputStream(entry).bufferedReader().use { it.readText() }
        }
    }.getOrNull()
}
