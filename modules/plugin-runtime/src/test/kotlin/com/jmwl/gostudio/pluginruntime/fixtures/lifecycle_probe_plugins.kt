package com.jmwl.gostudio.pluginruntime.fixtures

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

class blocking_unload_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.logger.i("onLoad")
        context.commands.register("hi") { _ ->
            context.logger.i("hi")
        }
    }

    override suspend fun onUnload() {
        Thread.sleep(60_000)
    }
}

class timeout_on_load_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.logger.i("onLoad")
        withTimeout(50) {
            delay(10_000)
        }
    }
}

class cancelling_plugin : GostudioPlugin {

    private var context_ref: PluginContext? = null

    override suspend fun onLoad(context: PluginContext) {
        context_ref = context
        context.logger.i("onLoad:start")
        delay(60_000)
        context.logger.i("onLoad:end")
        context.commands.register("hi") { _ ->
            context.logger.i("hi")
        }
    }

    override suspend fun onUnload() {
        context_ref?.logger?.i("onUnload")
    }
}

class startup_unload_plugin : GostudioPlugin {

    private var context_ref: PluginContext? = null

    override suspend fun onLoad(context: PluginContext) {
        context_ref = context
        context.logger.i("onLoad")
        context.commands.register("hi") { _ ->
            context.logger.i("hi")
        }
    }

    override suspend fun onUnload() {
        context_ref?.logger?.i("onUnload:start")
        delay(300)
        context_ref?.logger?.i("onUnload:end")
    }
}
