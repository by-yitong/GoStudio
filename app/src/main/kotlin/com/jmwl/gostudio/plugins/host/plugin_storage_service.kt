package com.jmwl.gostudio.plugins.host

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.jmwl.gostudio.pluginapi.Storage
import java.io.File

internal fun atomic_write_string(target: File, content: String): Boolean {
    return runCatching {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        try {
            temp.writeText(content)
            if (temp.renameTo(target)) return true
            if (!target.isFile) return false
            if (!target.delete()) return false
            temp.renameTo(target)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }.getOrDefault(false)
}

private val any_map_type = object : TypeToken<LinkedHashMap<String, Any?>>() {}.type

internal fun read_json_object(file: File): LinkedHashMap<String, Any?>? {
    if (!file.isFile) return LinkedHashMap()
    return runCatching {
        val text = file.readText()
        if (text.isBlank()) {
            LinkedHashMap<String, Any?>()
        } else {
            Gson().fromJson<LinkedHashMap<String, Any?>>(text, any_map_type)
        }
    }.getOrNull()
}

class plugin_storage_service(dir: File) : Storage {

    private val file = File(dir, "storage.json")
    private val lock = Any()
    private val values: MutableMap<String, String>
    private val broken: Boolean

    init {
        val parsed = read_json_object(file)
        var failed = parsed == null
        val strings = LinkedHashMap<String, String>()
        for ((key, value) in parsed.orEmpty()) {
            if (value is String) strings[key] = value else failed = true
        }
        broken = failed
        values = strings
    }

    override fun get(key: String): String? = synchronized(lock) { values[key] }

    override fun set(key: String, value: String) {
        synchronized(lock) {
            if (broken) return
            values[key] = value
            persist_locked()
        }
    }

    override fun remove(key: String) {
        synchronized(lock) {
            if (broken) return
            values.remove(key)
            persist_locked()
        }
    }

    override fun keys(): Set<String> = synchronized(lock) { values.keys.toSet() }

    private fun persist_locked() {
        val json = Gson().toJson(values)
        if (!atomic_write_string(file, json)) {
            throw IllegalStateException("插件存储写入失败: $file")
        }
    }
}
