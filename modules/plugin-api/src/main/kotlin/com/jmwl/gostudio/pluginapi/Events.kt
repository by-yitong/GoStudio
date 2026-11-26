package com.jmwl.gostudio.pluginapi

interface Events {
    fun subscribe(name: String, handler: suspend (PluginEvent) -> Unit)
}

data class PluginEvent(val name: String, val project: ProjectHandle?, val data: Map<String, Any?>)

object PluginEvents {
    const val APP_STARTED = "app.started"
    const val PROJECT_OPENED = "project.opened"
    const val PROJECT_CLOSED = "project.closed"
    const val FILE_SAVED = "file.saved"
    const val FILES_CHANGED = "files.changed"
    const val EDITOR_FILE_OPENED = "editor.file.opened"
    const val EDITOR_FILE_CLOSED = "editor.file.closed"
}
