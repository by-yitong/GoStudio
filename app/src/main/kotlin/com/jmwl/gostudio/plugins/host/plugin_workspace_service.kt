package com.jmwl.gostudio.plugins.host

import com.google.gson.GsonBuilder
import com.jmwl.gostudio.pluginapi.ProjectConfig
import com.jmwl.gostudio.pluginapi.ProjectEntry
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.Workspace
import com.jmwl.gostudio.project.atomic_write_string
import com.jmwl.gostudio.project.json_element_at
import com.jmwl.gostudio.project.json_element_of
import com.jmwl.gostudio.project.json_element_set
import com.jmwl.gostudio.project.json_value_of
import com.jmwl.gostudio.project.parse_project_config_root
import com.jmwl.gostudio.project.project_config_lock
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

class plugin_workspace_service(private val plugin_id: String) : Workspace {

    private val json = GsonBuilder().setPrettyPrinting().create()

    override val currentProject: ProjectHandle? get() = editor_project_holder.current

    /** 宿主默认项目根目录,读取失败时为 null。 */
    override val projectsRoot: File?
        get() = runCatching { com.jmwl.gostudio.project.project_manager.default_projects_dir() }.getOrNull()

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

        override fun get(key: String): Any? = synchronized(project_config_lock) {
            val root = parse_locked() ?: return null
            json_value_of(json_element_at(root, key))
        }

        override fun set(key: String, value: Any?) = synchronized(project_config_lock) {
            val root = parse_locked()
                ?: throw IllegalStateException("项目配置文件已损坏,拒绝写入: $config_file")
            json_element_set(root, key, json_element_of(value))
            if (!atomic_write_string(config_file, json.toJson(root))) {
                throw IllegalStateException("项目配置写入失败: $config_file")
            }
        }

        override fun save(): Boolean = synchronized(project_config_lock) {
            val root = parse_locked()
                ?: throw IllegalStateException("项目配置文件已损坏,拒绝写入: $config_file")
            atomic_write_string(config_file, json.toJson(root))
        }

        private fun parse_locked(): com.google.gson.JsonObject? {
            if (!config_file.isFile) return com.google.gson.JsonObject()
            return parse_project_config_root(config_file)
        }
    }
}
