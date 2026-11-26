package com.jmwl.gostudio.pluginapi

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.StateFlow
import java.io.OutputStream

interface Processes {
    fun guestPath(hostPath: String): String?
    suspend fun run(spec: ProcessSpec): ProcessResult
    suspend fun start(spec: ProcessSpec): ProcessHandle
}

data class ProcessSpec(
    val command: String,
    val workingDir: String? = null,
    val env: Map<String, String> = emptyMap(),
    val stdin: Boolean = false,
    val timeoutMillis: Long = 0L
)

data class ProcessResult(val exitCode: Int, val stdout: String, val stderr: String, val timedOut: Boolean)

interface ProcessHandle {
    val stdin: OutputStream?
    val stdout: ReceiveChannel<String>
    val stderr: ReceiveChannel<String>
    val exitCode: StateFlow<Int?>
    suspend fun awaitExit(): Int
    fun stop()
}
