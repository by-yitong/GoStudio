package com.jmwl.gostudio.pluginruntime.fixtures

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginruntime.activation_gate

class gated_plugin : GostudioPlugin {

    private var context_ref: PluginContext? = null

    override suspend fun onLoad(context: PluginContext) {
        context_ref = context
        context.logger.i("onLoad:start")
        activation_gate.await("load")
        context.logger.i("onLoad:end")
        context.commands.register("hi") { _ ->
            context.logger.i("hi")
        }
        context.events.subscribe("project.opened") { _ ->
            activation_gate.await("event")
            context.logger.i("event:project.opened")
        }
    }
}
