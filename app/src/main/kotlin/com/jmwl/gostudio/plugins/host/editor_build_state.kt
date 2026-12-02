package com.jmwl.gostudio.plugins.host

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object editor_build_state {

    private val _building = MutableStateFlow(false)
    val building: StateFlow<Boolean> = _building

    fun begin() {
        _building.value = true
    }

    fun end() {
        _building.value = false
    }
}

object editor_project_state {

    private val lock = Any()
    private val _go_project = MutableStateFlow(false)
    val go_project: StateFlow<Boolean> = _go_project
    private val _plugin_build = MutableStateFlow(false)
    val plugin_build: StateFlow<Boolean> = _plugin_build
    private var owner: Any? = null

    fun update(owner: Any?, project_root: File?, plugin_build: Boolean = false) {
        synchronized(lock) { this.owner = owner }
        _go_project.value = is_go_project(project_root)
        _plugin_build.value = plugin_build
    }

    fun clear(owner: Any?) {
        synchronized(lock) {
            if (this.owner !== owner) return
            this.owner = null
            _go_project.value = false
            _plugin_build.value = false
        }
    }

    fun is_go_project(project_root: File?): Boolean =
        project_root != null && File(project_root, "go.mod").isFile
}
