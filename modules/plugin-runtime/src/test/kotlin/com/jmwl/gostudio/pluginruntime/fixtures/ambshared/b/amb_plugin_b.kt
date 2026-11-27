package com.jmwl.gostudio.pluginruntime.fixtures.ambshared.b

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginruntime.fixtures.ambshared.common.amb_boom

class amb_plugin_b : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.commands.register("boom") { _ ->
            amb_boom().explode()
        }
    }
}
