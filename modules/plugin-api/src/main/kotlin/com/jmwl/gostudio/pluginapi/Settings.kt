package com.jmwl.gostudio.pluginapi

import kotlinx.coroutines.flow.Flow

interface Settings {
    operator fun get(key: String): Any?
    fun set(key: String, value: Any?)
    fun forProject(project: ProjectHandle): Settings
    fun changes(key: String): Flow<Any?>
}
