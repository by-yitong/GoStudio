package com.jmwl.gostudio.pluginruntime.fixtures

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import kotlinx.coroutines.delay

class slow_tool_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.logger.i("onLoad")
        context.tools.register("slow") { input, _ ->
            delay(2000)
            input
        }
    }
}

class event_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.logger.i("onLoad")
        context.commands.register("ping") { _ ->
            context.logger.i("ping")
        }
        context.events.subscribe("project.opened") { event ->
            context.logger.i("event:${event.name}")
        }
    }
}
