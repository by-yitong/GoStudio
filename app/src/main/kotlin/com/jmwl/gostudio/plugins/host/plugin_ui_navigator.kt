package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.FloatingHandle

interface plugin_ui_navigator {
    suspend fun open_sheet(owner: String, view_id: String, title: String?, input: Any?): Any?
    suspend fun open_page(owner: String, view_id: String, input: Any?): Any?
    suspend fun open_screen(owner: String, view_id: String, input: Any?): Any?
    /** 在编辑器右侧面板打开视图并等它关闭;宿主实现不在编辑器里时应回落为 [open_page]。 */
    suspend fun open_side(owner: String, view_id: String, input: Any?): Any?
    suspend fun open_web(url: String, title: String?)
    fun open_file(file: String, symbol: String?)
    /** 把目录登记为项目并打开编辑器,成功返回 true。 */
    suspend fun import_project(path: String): Boolean
    fun show_floating(owner: String, view_id: String, input: Any?): FloatingHandle
}

object plugin_ui_navigator_holder {
    @Volatile
    var navigator: plugin_ui_navigator? = null
}

internal object closed_floating_handle : FloatingHandle {
    override fun close() {}
}
