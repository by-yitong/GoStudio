package com.jmwl.gostudio.pluginruntime.fixtures

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import kotlinx.coroutines.delay

class serial_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.logger.i("onLoad")
        context.commands.register("work") { args ->
            val word = args.params["word"] ?: ""
            context.logger.i("work:start:$word:${Thread.currentThread().name}")
            delay(150)
            context.logger.i("work:end:$word")
        }
        context.commands.register("slow") { args ->
            val word = args.params["word"] ?: ""
            context.logger.i("slow:start:$word")
            delay(2000)
            context.logger.i("slow:end:$word")
        }
    }
}
