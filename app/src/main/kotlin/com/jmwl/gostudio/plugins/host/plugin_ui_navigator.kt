package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.FloatingHandle

interface plugin_ui_navigator {
    suspend fun open_sheet(owner: String, view_id: String, title: String?, input: Any?): Any?
    suspend fun open_page(owner: String, view_id: String, input: Any?): Any?
    suspend fun open_screen(owner: String, view_id: String, input: Any?): Any?
    suspend fun open_web(url: String, title: String?)
    fun open_file(file: String, symbol: String?)
    fun show_floating(owner: String, view_id: String, input: Any?): FloatingHandle
}

object plugin_ui_navigator_holder {
    @Volatile
    var navigator: plugin_ui_navigator? = null
}

internal object closed_floating_handle : FloatingHandle {
    override fun close() {}
}
