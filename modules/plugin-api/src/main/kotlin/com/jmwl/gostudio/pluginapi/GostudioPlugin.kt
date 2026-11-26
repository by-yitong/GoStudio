package com.jmwl.gostudio.pluginapi

import kotlinx.coroutines.CoroutineScope
import java.io.File

interface GostudioPlugin {
    suspend fun onLoad(context: PluginContext)
    suspend fun onUnload() {}
}

interface PluginContext {
    val plugin: PluginSelf
    val host: HostInfo
    val scope: CoroutineScope
    val commands: Commands
    val views: Views
    val tools: Tools
    val events: Events
    val processes: Processes
    val tasks: Tasks
    val terminals: Terminals
    val workspace: Workspace
    val toolchains: Toolchains
    val ui: Ui
    val storage: Storage
    val settings: Settings
    val output: Output
    val logger: PluginLogger
    val clipboard: Clipboard
}

data class PluginSelf(val id: String, val version: String, val dir: File, val assetsDir: File, val dataDir: File)
data class HostInfo(val appVersionName: String, val appVersionCode: Int, val apiLevel: Int)
