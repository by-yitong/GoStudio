package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.PluginEvent

object plugin_event_bus {

    @Volatile
    var dispatcher: suspend (PluginEvent) -> Unit = {}

    suspend fun publish(event: PluginEvent) {
        dispatcher(event)
    }
}
