package com.jmwl.gostudio.plugins.host

import android.content.Context
import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.plugins.plugin_install_source
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.plugins.plugin_manifest
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipFile

object builtin_code_plugins {

    private const val LOG_TAG = "builtin_code_plugins"
    private const val ASSETS_DIR = "plugins-code"

    internal var staging_dir: File? = null

    fun release(context: Context) {
        val names = runCatching { context.assets.list(ASSETS_DIR) }.getOrNull()
        if (names.isNullOrEmpty()) return
        release_from(
            context,
            names.map { name -> name to { context.assets.open("$ASSETS_DIR/$name") } }
        )
    }

    internal fun release_from(context: Context, plugins: List<Pair<String, () -> InputStream>>) {
        for ((name, open_zip) in plugins) {
            val id = name.removeSuffix(".zip")
            runCatching { release_one(context, id, open_zip) }.onFailure { error ->
                logger_manager.e(LOG_TAG, "内置代码插件 $id 释放失败: ${error.message}", error)
            }
        }
    }

    private fun release_one(context: Context, id: String, open_zip: () -> InputStream) {
        val installed_version = plugin_manager.all().firstOrNull { it.id == id }?.manifest?.version
        val record = plugin_manager.released_record_of(id)
        val digest = stream_digest(open_zip)
        if (record != null &&
            installed_version == record.version &&
            record.digest == digest &&
            plugin_manager.host_version(context) == record.app_version_code
        ) {
            return
        }
        val parent = staging_dir ?: context.cacheDir
        val staging = File(parent, "builtin-code-$id-${System.nanoTime()}.zip")
        try {
            copy_stream(open_zip, staging)
            val manifest = manifest_text_of(staging)?.let { plugin_manifest.from_json(it) }
            if (manifest == null) {
                logger_manager.w(LOG_TAG, "内置代码插件 $id 缺少有效的 manifest.json,跳过")
                return
            }
            if (manifest.id != id) {
                logger_manager.w(LOG_TAG, "内置代码插件 $id 与 manifest id ${manifest.id} 不一致,跳过")
                return
            }
            val host_version = plugin_manager.host_version(context)
            val comparison = installed_version?.let { compare_versions(manifest.version, it) }
            when {
                comparison == null || comparison > 0 ->
                    install(context, staging, id, manifest, digest, host_version)
                comparison < 0 ->
                    logger_manager.i(
                        LOG_TAG,
                        "内置代码插件 $id v${manifest.version} 低于已安装 v$installed_version,跳过"
                    )
                record?.digest == digest ->
                    plugin_manager.set_released_record(id, manifest.version, host_version, digest)
                else ->
                    install(context, staging, id, manifest, digest, host_version)
            }
        } finally {
            staging.delete()
        }
    }

    private fun install(
        context: Context,
        staging: File,
        id: String,
        manifest: plugin_manifest,
        digest: String,
        host_version: Int
    ) {
        val result = staging.inputStream().use { stream ->
            plugin_manager.install(context, stream, plugin_install_source.BUILTIN)
        }
        if (result.isFailure) {
            logger_manager.e(LOG_TAG, "内置代码插件 $id 安装失败: ${result.exceptionOrNull()?.message}")
            return
        }
        if (plugin_manager.released_record_of(id) == null) {
            plugin_manager.set_enabled(id, true)
        }
        plugin_manager.set_released_record(id, manifest.version, host_version, digest)
        logger_manager.i(LOG_TAG, "内置代码插件已释放: $id v${manifest.version}")
    }

    internal fun zip_digest(bytes: ByteArray): String {
        val crc = CRC32()
        crc.update(bytes)
        return "${bytes.size}-${crc.value}"
    }

    private fun stream_digest(open_zip: () -> InputStream): String {
        val crc = CRC32()
        var length = 0L
        open_zip().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                crc.update(buffer, 0, read)
                length += read
            }
        }
        return "$length-${crc.value}"
    }

    private fun copy_stream(open_zip: () -> InputStream, target: File) {
        open_zip().use { input ->
            target.outputStream().use { output ->
                input.copyTo(output)
            }
        }
    }

    internal fun compare_versions(left: String, right: String): Int {
        val left_parts = left.split(".")
        val right_parts = right.split(".")
        for (index in 0 until maxOf(left_parts.size, right_parts.size)) {
            val a = left_parts.getOrElse(index) { "" }
            val b = right_parts.getOrElse(index) { "" }
            val na = if (a.isEmpty()) 0 else a.toIntOrNull()
            val nb = if (b.isEmpty()) 0 else b.toIntOrNull()
            if (na != null && nb != null) {
                if (na != nb) return na.compareTo(nb)
            } else if (a != b) {
                return a.compareTo(b)
            }
        }
        return 0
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
