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
    fun readFile(project: ProjectHandle, relativePath: String): String?
    fun writeFile(project: ProjectHandle, relativePath: String, content: String): Boolean
    fun list(project: ProjectHandle, relativeDir: String = ""): List<ProjectEntry>
    fun projectFile(project: ProjectHandle, name: String): File
    fun config(project: ProjectHandle): ProjectConfig
}
