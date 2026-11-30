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
    /** 编辑器服务(光标快照与诊断);宿主不支持时回退为 [unavailable_editor],查询返回 null / 空列表。 */
    val editor: Editor get() = unavailable_editor
    /** 本插件专属的加密键值存储;宿主不支持时回退为 [unavailable_secrets],读写为空操作。 */
    val secrets: Secrets get() = unavailable_secrets
    /** 其他已启用插件的列表;宿主不支持时回退为 [unavailable_peers],列表恒为空。 */
    val peers: Peers get() = unavailable_peers
    /** 本插件和其他已启用插件在清单里声明的教程;宿主不支持时回退为 [unavailable_tutorials],列表恒为空。 */
    val tutorials: Tutorials get() = unavailable_tutorials
}

/** editor 服务在宿主不支持(接口等级低于 2)时的兜底实现:所有查询返回空。 */
private object unavailable_editor : Editor {
    override suspend fun snapshot(): EditorSnapshot? = null
    override suspend fun diagnostics(project: ProjectHandle, relativePath: String?): List<Diagnostic> = emptyList()
}

/** secrets 服务在宿主不支持时的兜底实现:读返回 null、写为空操作。 */
private object unavailable_secrets : Secrets {
    override fun get(key: String): String? = null
    override fun set(key: String, value: String) = Unit
    override fun remove(key: String) = Unit
    override fun keys(): Set<String> = emptySet()
}

/** peers 服务在宿主不支持时的兜底实现:列表恒为空。 */
private object unavailable_peers : Peers {
    override val installed: List<PeerPlugin> = emptyList()
}

/** tutorials 服务在宿主不支持(接口等级低于 3)时的兜底实现:列表恒为空。 */
private object unavailable_tutorials : Tutorials {
    override val all: List<Tutorial> = emptyList()
}

data class PluginSelf(val id: String, val version: String, val dir: File, val assetsDir: File, val dataDir: File)
data class HostInfo(val appVersionName: String, val appVersionCode: Int, val apiLevel: Int)
