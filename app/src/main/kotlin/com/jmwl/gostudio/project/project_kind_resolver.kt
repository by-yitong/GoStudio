package com.jmwl.gostudio.project

import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.project_kind_def
import java.io.File

object project_kind_resolver {

    const val default_kind_id = "go"

    fun resolve(project_dir: File, config_template: String?): project_kind_def =
        resolve(project_dir, config_template, registered_kinds())

    fun resolve(project_dir: File, config_template: String?, kinds: List<project_kind_def>): project_kind_def {
        val template = config_template?.trim().orEmpty()
        if (template.isNotEmpty()) {
            kinds.firstOrNull { it.template != null && it.template == template }?.let { return it }
        }
        kinds.firstOrNull { kind ->
            kind.markers.isNotEmpty() && kind.markers.all { marker -> marker_exists(project_dir, marker) }
        }?.let { return it }
        return kinds.firstOrNull { it.id == default_kind_id } ?: default_kind()
    }

    private fun marker_exists(project_dir: File, marker: String): Boolean {
        val file = File(project_dir, marker)
        return file.isFile || file.isDirectory
    }

    private fun registered_kinds(): List<project_kind_def> =
        runCatching { com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry.project_kinds.value }
            .getOrDefault(emptyList())

    private fun default_kind(): project_kind_def =
        project_kind_def(owner = builtin_owner, id = default_kind_id, title = "Go", template = null,
            icon = null, markers = emptyList(), actions = emptyMap())
}
