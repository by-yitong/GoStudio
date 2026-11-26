package com.jmwl.gostudio.pluginapi

import kotlinx.coroutines.flow.StateFlow

interface Toolchains {
    val states: StateFlow<List<ToolchainState>>
    suspend fun ensureInstalled(id: String): Boolean
}

data class ToolchainState(val id: String, val name: String, val installedVersion: String?, val status: ToolchainStatus)

enum class ToolchainStatus { NOT_INSTALLED, INSTALLED, INSTALLING, FAILED }
