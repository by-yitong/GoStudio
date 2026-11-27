package com.jmwl.gostudio.plugins.host

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.jmwl.gostudio.pluginapi.ProjectConfig
import com.jmwl.gostudio.pluginapi.ProjectEntry
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.Workspace
import java.io.File

object editor_project_holder {
    @Volatile
    var current: ProjectHandle? = null
}

internal fun resolve_within_root(root: File, relative_path: String): File? {
    val root_canonical = root.canonicalFile
    val segments = mutableListOf<String>()
    for (segment in relative_path.split('/')) {
        when (segment) {
            "", "." -> {}
            ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex) else return null
            else -> segments.add(segment)
        }
    }
    var candidate = root_canonical
    for (segment in segments) candidate = File(candidate, segment)
    val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
    return canonical.takeIf {
        it.path == root_canonical.path || it.path.startsWith(root_canonical.path + File.separator)
    }
}

internal fun json_element_of(value: Any?): JsonElement = when (value) {
    null -> JsonNull.INSTANCE
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is String -> JsonPrimitive(value)
    is JsonElement -> value
    else -> JsonPrimitive(value.toString())
}

internal fun json_value_of(element: JsonElement?): Any? = when {
    element == null || element.isJsonNull -> null
    !element.isJsonPrimitive -> element
    element.asJsonPrimitive.isBoolean -> element.asJsonPrimitive.asBoolean
    element.asJsonPrimitive.isNumber -> {
        val number = element.asJsonPrimitive.asDouble
        if (number % 1.0 == 0.0 && !number.isInfinite() && kotlin.math.abs(number) < 9.2E18) number.toLong() else number
    }
    else -> element.asJsonPrimitive.asString
}

internal fun json_element_at(root: JsonObject, dotted_key: String): JsonElement? {
    val segments = dotted_key.split('.').filter { it.isNotEmpty() }
    if (segments.isEmpty()) return null
    var current: JsonElement = root
    for (index in 0 until segments.lastIndex) {
        val next = (current as? JsonObject)?.get(segments[index]) ?: return null
        current = next
    }
    return (current as? JsonObject)?.get(segments.last())
}

internal fun json_element_set(root: JsonObject, dotted_key: String, value: JsonElement) {
    val segments = dotted_key.split('.').filter { it.isNotEmpty() }
    require(segments.isNotEmpty()) { "配置键不能为空" }
    var current = root
    for (index in 0 until segments.lastIndex) {
        val next = current.get(segments[index])
        val child = if (next is JsonObject) next else JsonObject()
        current.add(segments[index], child)
        current = child
    }
    current.add(segments.last(), value)
}

class plugin_workspace_service(private val plugin_id: String) : Workspace {

    private val json = GsonBuilder().setPrettyPrinting().create()

    override val currentProject: ProjectHandle? get() = editor_project_holder.current

    override fun readFile(project: ProjectHandle, relativePath: String): String? {
        val file = resolve_within_root(project.root, relativePath) ?: return null
        return runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull()
    }

    override fun writeFile(project: ProjectHandle, relativePath: String, content: String): Boolean {
        val file = resolve_within_root(project.root, relativePath) ?: return false
        if (file.exists() && file.isDirectory) return false
        return runCatching {
            file.parentFile?.mkdirs()
            atomic_write_string(file, content)
        }.getOrDefault(false)
    }

    override fun list(project: ProjectHandle, relativeDir: String): List<ProjectEntry> {
        val dir = resolve_within_root(project.root, relativeDir) ?: return emptyList()
        val base = dir.relativeToOrSelf(project.root.canonicalFile).path
        val children = runCatching { dir.listFiles()?.sortedBy { it.name } }.getOrNull() ?: return emptyList()
        return children.map { child ->
            ProjectEntry(
                name = child.name,
                relativePath = if (base == "") child.name else "$base/${child.name}",
                isDirectory = child.isDirectory
            )
        }
    }

    override fun projectFile(project: ProjectHandle, name: String): File {
        require(name.isNotEmpty() && name != "." && name != ".." &&
            !name.contains('/') && !name.contains(File.separatorChar)) {
            "插件文件名非法: $name"
        }
        val dir = File(File(File(project.root, ".gostudio"), "plugins"), plugin_id)
        dir.mkdirs()
        return File(dir, name)
    }

    override fun config(project: ProjectHandle): ProjectConfig = plugin_project_config(project)

    private inner class plugin_project_config(private val project: ProjectHandle) : ProjectConfig {

        private val config_file = File(File(project.root, ".gostudio"), ".gostudio-project.json")
        private val lock = Any()

        override fun get(key: String): Any? = synchronized(lock) {
            val root = parse_locked() ?: return null
            json_value_of(json_element_at(root, key))
        }

        override fun set(key: String, value: Any?) = synchronized(lock) {
            val root = parse_locked()
                ?: throw IllegalStateException("项目配置文件已损坏,拒绝写入: $config_file")
            json_element_set(root, key, json_element_of(value))
            if (!atomic_write_string(config_file, json.toJson(root))) {
                throw IllegalStateException("项目配置写入失败: $config_file")
            }
        }

        override fun save(): Boolean = synchronized(lock) {
            val root = parse_locked()
                ?: throw IllegalStateException("项目配置文件已损坏,拒绝写入: $config_file")
            atomic_write_string(config_file, json.toJson(root))
        }

        private fun parse_locked(): JsonObject? {
            if (!config_file.isFile) return JsonObject()
            return runCatching { JsonParser.parseString(config_file.readText()) }
                .getOrNull()
                ?.takeIf { it.isJsonObject }
                ?.asJsonObject
        }
    }
}
