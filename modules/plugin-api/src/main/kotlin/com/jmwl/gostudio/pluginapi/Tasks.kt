package com.jmwl.gostudio.pluginapi

interface Tasks {
    suspend fun start(spec: TaskSpec): TaskHandle
}

data class TaskSpec(val title: String, val project: ProjectHandle?, val stop: suspend () -> Unit)

interface TaskHandle : OutputSink {
    fun finish(success: Boolean)
}
