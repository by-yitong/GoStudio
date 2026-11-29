package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.lsp.gopls.gopls_diagnostic
import com.jmwl.gostudio.pluginapi.ProjectHandle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal data class editor_cursor_state(
    val project: ProjectHandle,
    val file: String,
    val line: Int,
    val column: Int,
    val selection: String,
)

internal data class editor_diagnostics_snapshot(val file: String, val items: List<gopls_diagnostic>)

internal object editor_state_holder {

    @Volatile
    var snapshot_provider: (() -> editor_cursor_state?)? = null

    @Volatile
    var diagnostics_provider: (suspend (String?) -> editor_diagnostics_snapshot?)? = null

    @Volatile
    var read_dispatcher: CoroutineDispatcher = Dispatchers.Main

    /** 清空快照与诊断提供者,编辑器界面销毁时调用;之后插件侧查询返回 null / 空列表。 */
    fun clear() {
        snapshot_provider = null
        diagnostics_provider = null
    }
}
