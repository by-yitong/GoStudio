package com.jmwl.gostudio.pluginapi

import java.io.File

data class ProjectHandle(val root: File, val name: String, val kind: String?)

data class ProjectEntry(val name: String, val relativePath: String, val isDirectory: Boolean)

interface ProjectConfig {
    operator fun get(key: String): Any?
    fun set(key: String, value: Any?)
    fun save(): Boolean
}

interface Workspace {
    val currentProject: ProjectHandle?
    /** 宿主的项目根目录(「新建项目」「导入」的项目都放在它下面,克隆仓库也放到这里);拿不到时为 null。 */
    val projectsRoot: File? get() = null
    fun readFile(project: ProjectHandle, relativePath: String): String?
    fun writeFile(project: ProjectHandle, relativePath: String, content: String): Boolean
    fun list(project: ProjectHandle, relativeDir: String = ""): List<ProjectEntry>
    fun projectFile(project: ProjectHandle, name: String): File
    fun config(project: ProjectHandle): ProjectConfig
}
