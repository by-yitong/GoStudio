package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.PluginSelf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal data class side_panel_request(
    val owner: String,
    val view_id: String,
    val input: Any?,
    val plugin: PluginSelf,
    val token: String
)

internal object editor_side_panel_host {

    private val _attached = MutableStateFlow(false)
    val attached: StateFlow<Boolean> = _attached

    private val _current = MutableStateFlow<side_panel_request?>(null)
    val current: StateFlow<side_panel_request?> = _current

    internal var resolver: (String) -> PluginSelf? = { plugin_self_of(it) }

    internal var before_attached_check_hook: () -> Unit = {}

    /** 标记编辑器侧栏面板已挂载;未挂载时 [open] 会立即返回 null。 */
    fun attach() {
        _attached.value = true
    }

    /** 标记面板不再挂载,并关闭当前面板(等待中的 open 收到 null)。 */
    fun detach() {
        _attached.value = false
        close(null)
    }

    /** 在编辑器右侧面板打开指定视图并等它关闭:已有面板时替换内容(前一次立即以 null 结束),面板未挂载或拥有者插件不存在时返回 null,否则返回视图 close(result) 传出的结果。 */
    suspend fun open(owner: String, view_id: String, input: Any?): Any? {
        val plugin = resolver(owner) ?: return null
        val token = plugin_view_transfers.put(plugin_view_request(owner, view_id, null, input, plugin))
        val deferred = plugin_view_transfers.await_result(token)
        val request = side_panel_request(owner, view_id, input, plugin, token)
        while (true) {
            val previous = _current.value
            if (!_current.compareAndSet(previous, request)) continue
            previous?.let {
                plugin_view_transfers.complete_result(it.token, null)
                plugin_view_transfers.clear(it.token)
            }
            break
        }
        before_attached_check_hook()
        if (!_attached.value) {
            plugin_view_transfers.complete_result(token, null)
            plugin_view_transfers.clear(token)
            _current.compareAndSet(request, null)
            return null
        }
        return try {
            deferred.await()
        } finally {
            plugin_view_transfers.clear(token)
            if (_current.value?.token == token) _current.value = null
        }
    }

    /** 关闭当前面板,把 [result] 作为等待中 open 的返回值;没有打开的面板时什么都不做。 */
    fun close(result: Any? = null) {
        while (true) {
            val request = _current.value ?: return
            if (_current.compareAndSet(request, null)) {
                plugin_view_transfers.complete_result(request.token, result)
                return
            }
        }
    }

    /** 测试复位:结清当前面板、清空挂载状态并恢复默认钩子。 */
    internal fun reset() {
        _current.value?.let { plugin_view_transfers.complete_result(it.token, null) }
        _current.value = null
        _attached.value = false
        resolver = { plugin_self_of(it) }
        before_attached_check_hook = {}
    }
}
