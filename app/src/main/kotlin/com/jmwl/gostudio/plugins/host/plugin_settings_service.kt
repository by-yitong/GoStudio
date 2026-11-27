package com.jmwl.gostudio.plugins.host

import com.google.gson.GsonBuilder
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.Settings
import com.jmwl.gostudio.pluginruntime.configuration_def
import com.jmwl.gostudio.project.atomic_write_string
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

internal fun normalize_setting_value(value: Any?): Any? = when (value) {
    is Int -> value.toLong()
    is Short -> value.toLong()
    is Byte -> value.toLong()
    is Float -> value.toDouble()
    else -> value
}

internal fun settings_value_of(raw: Any?, default: Any?): Any? = when (raw) {
    is Boolean, is String -> raw
    is Double -> if (raw % 1.0 == 0.0 && !raw.isInfinite() && kotlin.math.abs(raw) < 9.2E18) {
        raw.toLong()
    } else {
        raw
    }
    else -> normalize_setting_value(default)
}

class plugin_settings_service(
    private val plugin_id: String,
    data_dir: File,
    private val defs: List<configuration_def>
) : Settings {

    private val file = File(data_dir, "settings.json")
    private val json = GsonBuilder().setPrettyPrinting().create()
    private val lock = Any()
    private val changes_flows = ConcurrentHashMap<String, MutableSharedFlow<Any?>>()

    override fun get(key: String): Any? {
        val def = def_of(key)
        require_plugin_scope(def)
        return synchronized(lock) { read_value(file, def) }
    }

    override fun set(key: String, value: Any?) {
        val def = def_of(key)
        require_plugin_scope(def)
        write_value(file, key, value, "插件设置")
    }

    override fun forProject(project: ProjectHandle): Settings = plugin_project_settings(this, project)

    override fun changes(key: String): Flow<Any?> {
        def_of(key)
        return changes_flow(key).asSharedFlow()
    }

    internal fun get_project_value(project: ProjectHandle, key: String): Any? {
        val def = def_of(key)
        require_project_scope(def)
        return synchronized(lock) { read_value(settings_file_of(project), def) }
    }

    internal fun set_project_value(project: ProjectHandle, key: String, value: Any?) {
        val def = def_of(key)
        require_project_scope(def)
        write_value(settings_file_of(project), key, value, "项目设置")
    }

    private class plugin_project_settings(
        val owner: plugin_settings_service,
        val project: ProjectHandle
    ) : Settings {

        override fun get(key: String): Any? {
            val def = owner.def_of(key)
            return if (def.scope == "project") {
                owner.get_project_value(project, key)
            } else {
                owner.get(key)
            }
        }

        override fun set(key: String, value: Any?) {
            val def = owner.def_of(key)
            if (def.scope == "project") {
                owner.set_project_value(project, key, value)
            } else {
                owner.set(key, value)
            }
        }

        override fun forProject(project: ProjectHandle): Settings {
            throw IllegalStateException("项目设置不支持嵌套 forProject")
        }

        override fun changes(key: String): Flow<Any?> = owner.changes(key)
    }

    internal fun def_of(key: String): configuration_def {
        return defs.firstOrNull { it.key == key }
            ?: throw IllegalArgumentException("设置项 $key 没有在清单里声明")
    }

    private fun require_plugin_scope(def: configuration_def) {
        if (def.scope == "project") {
            throw IllegalStateException("设置项 ${def.key} 是项目级设置,必须先调用 forProject")
        }
    }

    private fun require_project_scope(def: configuration_def) {
        if (def.scope != "project") {
            throw IllegalStateException("设置项 ${def.key} 不是项目级设置,不能经 forProject 读写")
        }
    }

    private fun read_value(target: File, def: configuration_def): Any? {
        val root = read_json_object(target) ?: return def.default
        return settings_value_of(root[def.key], def.default)
    }

    private fun write_value(target: File, key: String, value: Any?, label: String) {
        synchronized(lock) {
            val root = read_json_object(target) ?: throw IllegalStateException("$label 文件已损坏,拒绝写入: $target")
            if (value == null) root.remove(key) else root[key] = normalize_setting_value(value)
            if (!atomic_write_string(target, json.toJson(root))) {
                throw IllegalStateException("$label 写入失败: $target")
            }
        }
        emit_change(key, value)
    }

    private fun settings_file_of(project: ProjectHandle): File {
        return File(File(File(project.root, ".gostudio"), "plugins"), "$plugin_id/settings.json")
    }

    private fun changes_flow(key: String): MutableSharedFlow<Any?> =
        changes_flows.getOrPut(key) {
            MutableSharedFlow(replay = 0, extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        }

    private fun emit_change(key: String, value: Any?) {
        changes_flow(key).tryEmit(normalize_setting_value(value))
    }
}
