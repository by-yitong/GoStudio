package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.pluginapi.PluginEvent
import com.jmwl.gostudio.pluginapi.PluginEvents
import com.jmwl.gostudio.pluginapi.ProjectHandle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

object editor_plugin_events {

    private const val LOG_TAG = "editor_plugin_events"

    fun project_opened(project: ProjectHandle) {
        publish(PluginEvents.PROJECT_OPENED, project, emptyMap())
    }

    fun project_closed(project: ProjectHandle) {
        publish(PluginEvents.PROJECT_CLOSED, project, emptyMap())
    }

    fun file_saved(project: ProjectHandle, file: String) {
        publish(PluginEvents.FILE_SAVED, project, mapOf("file" to file))
    }

    fun files_changed(project: ProjectHandle, files: List<String>) {
        publish(PluginEvents.FILES_CHANGED, project, mapOf("files" to files))
    }

    fun file_opened(project: ProjectHandle, file: String) {
        publish(PluginEvents.EDITOR_FILE_OPENED, project, mapOf("file" to file))
    }

    fun file_closed(project: ProjectHandle, file: String) {
        publish(PluginEvents.EDITOR_FILE_CLOSED, project, mapOf("file" to file))
    }

    private fun publish(name: String, project: ProjectHandle?, data: Map<String, Any?>) {
        plugin_host.scope.launch {
            try {
                plugin_event_bus.publish(PluginEvent(name, project, data))
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                logger_manager.e(LOG_TAG, "派发 $name 失败: ${error.message}", error)
            }
        }
    }
}

internal fun editor_project_kind_of(project_root: java.io.File): String =
    com.jmwl.gostudio.project.project_manager.read_project_template(project_root.absolutePath)
        .takeIf { it.isNotBlank() } ?: "go"
