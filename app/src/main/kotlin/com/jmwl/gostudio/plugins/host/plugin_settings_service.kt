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

class plugin_settings_service private constructor(
    private val plugin_id: String,
    private val file: File,
    private val project_scoped: Boolean,
    private val defs_of: () -> List<configuration_def>
) : Settings {

    private val json = GsonBuilder().setPrettyPrinting().create()
    private val lock = Any()
    private val values: LinkedHashMap<String, Any?>
    private val broken: Boolean
    private val changes_flows = ConcurrentHashMap<String, MutableSharedFlow<Any?>>()

    init {
        val parsed = read_json_object(file)
        broken = parsed == null
        values = parsed ?: LinkedHashMap()
    }

    override fun get(key: String): Any? {
        val def = def_of(key)
        require_file_scope(def)
        return synchronized(lock) { settings_value_of(values[def.key], def.default) }
    }

    override fun set(key: String, value: Any?) {
        val def = def_of(key)
        require_file_scope(def)
        write_value(key, value, label_of())
    }

    override fun forProject(project: ProjectHandle): Settings {
        if (project_scoped) throw IllegalStateException("项目设置不支持嵌套 forProject")
        return plugin_settings_router(this, of_project(plugin_id, project, defs_of))
    }

    override fun changes(key: String): Flow<Any?> {
        def_of(key)
        return changes_flow(key).asSharedFlow()
    }

    internal fun def_of(key: String): configuration_def {
        return defs_of().firstOrNull { it.key == key }
            ?: throw IllegalArgumentException("设置项 $key 没有在清单里声明")
    }

    private fun require_file_scope(def: configuration_def) {
        val wants_project = def.scope == "project"
        if (wants_project != project_scoped) {
            throw IllegalStateException(scope_error_message(def, wants_project))
        }
    }

    private fun scope_error_message(def: configuration_def, wants_project: Boolean): String =
        if (wants_project) {
            "设置项 ${def.key} 是项目级设置,必须先调用 forProject"
        } else {
            "设置项 ${def.key} 不是项目级设置,不能经 forProject 读写"
        }

    private fun label_of(): String = if (project_scoped) "项目设置" else "插件设置"

    private fun write_value(key: String, value: Any?, label: String) {
        val normalized = normalize_setting_value(value)
        synchronized(lock) {
            if (broken) throw IllegalStateException("$label 文件已损坏,拒绝写入: $file")
            val previous = values[key]
            if (value == null) values.remove(key) else values[key] = normalized
            if (!atomic_write_string(file, json.toJson(values))) {
                if (previous != null) values[key] = previous else values.remove(key)
                throw IllegalStateException("$label 写入失败: $file")
            }
        }
        emit_change(key, value)
    }

    private fun changes_flow(key: String): MutableSharedFlow<Any?> =
        changes_flows.getOrPut(key) {
            MutableSharedFlow(replay = 0, extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        }

    private fun emit_change(key: String, value: Any?) {
        changes_flow(key).tryEmit(normalize_setting_value(value))
    }

    companion object {

        private val shared_instances = ConcurrentHashMap<String, plugin_settings_service>()

        fun of_plugin(
            plugin_id: String,
            data_dir: File,
            defs_of: () -> List<configuration_def>
        ): plugin_settings_service = shared(plugin_id, File(data_dir, "settings.json"), project_scoped = false, defs_of)

        fun of_project(
            plugin_id: String,
            project: ProjectHandle,
            defs_of: () -> List<configuration_def>
        ): plugin_settings_service {
            val file = File(File(File(project.root, ".gostudio"), "plugins"), "$plugin_id/settings.json")
            return shared(plugin_id, file, project_scoped = true, defs_of)
        }

        private fun shared(
            plugin_id: String,
            file: File,
            project_scoped: Boolean,
            defs_of: () -> List<configuration_def>
        ): plugin_settings_service {
            val key = "$plugin_id\u0000${file.absolutePath}"
            return shared_instances.getOrPut(key) {
                plugin_settings_service(plugin_id, file, project_scoped, defs_of)
            }
        }

        internal fun forget_plugin(plugin_id: String) {
            val prefix = "$plugin_id\u0000"
            for (key in shared_instances.keys.toList()) {
                if (key.startsWith(prefix)) shared_instances.remove(key)
            }
        }
    }
}

private class plugin_settings_router(
    private val plugin: plugin_settings_service,
    private val project: plugin_settings_service
) : Settings {

    override fun get(key: String): Any? =
        if (is_project_key(key)) project.get(key) else plugin.get(key)

    override fun set(key: String, value: Any?) {
        if (is_project_key(key)) project.set(key, value) else plugin.set(key, value)
    }

    override fun forProject(project: ProjectHandle): Settings {
        throw IllegalStateException("项目设置不支持嵌套 forProject")
    }

    override fun changes(key: String): Flow<Any?> =
        if (is_project_key(key)) project.changes(key) else plugin.changes(key)

    private fun is_project_key(key: String): Boolean = plugin.def_of(key).scope == "project"
}
