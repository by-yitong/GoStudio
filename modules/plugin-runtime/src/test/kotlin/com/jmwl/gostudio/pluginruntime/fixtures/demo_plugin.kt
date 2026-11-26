package com.jmwl.gostudio.pluginruntime.fixtures

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext

class demo_plugin : GostudioPlugin {

    private var context_ref: PluginContext? = null

    override suspend fun onLoad(context: PluginContext) {
        context_ref = context
        context.logger.i("onLoad")
        context.commands.register("hello") { args ->
            context.logger.i("hello:${args.params["word"]}")
        }
        context.views.register("panel") { }
        context.views.register("private-view") { }
        context.tools.register("echo") { input, _ -> input }
        context.events.subscribe("project.opened") { event ->
            context.logger.i("event:${event.name}")
        }
    }

    override suspend fun onUnload() {
        context_ref?.logger?.i("onUnload")
        context_ref?.logger?.i("unload-thread:${Thread.currentThread().name}")
    }
}

class startup_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.logger.i("onLoad")
        context.commands.register("hi") { _ ->
            context.logger.i("hi")
        }
    }
}

class unload_boom_plugin : GostudioPlugin {

    private var context_ref: PluginContext? = null

    override suspend fun onLoad(context: PluginContext) {
        context_ref = context
        context.logger.i("onLoad")
        context.commands.register("hi") { _ ->
            context.logger.i("hi")
        }
    }

    override suspend fun onUnload() {
        context_ref?.logger?.i("onUnload")
        throw IllegalStateException("onUnload 故意失败")
    }
}
