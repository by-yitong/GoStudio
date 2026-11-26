package com.jmwl.gostudio.plugins.host.fixtures

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext

class host_test_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.commands.register("hello") { }
        context.views.register("panel") { }
    }

    override suspend fun onUnload() {}
}
