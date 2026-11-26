package com.jmwl.gostudio.pluginruntime.fixtures

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginruntime.host_exception_wrapper

class fixture_exception(message: String) : RuntimeException(message)

class crash_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.commands.register("boom") { _ ->
            throw fixture_exception("爆炸")
        }
        context.commands.register("wrapped") { _ ->
            throw host_exception_wrapper.wrap(fixture_exception("深层"))
        }
        context.events.subscribe("project.opened") { _ ->
            throw fixture_exception("事件爆炸")
        }
    }
}
