package com.jmwl.gostudio.pluginruntime.fixtures

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext

class broken_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        throw IllegalStateException("onLoad 故意失败")
    }
}

class unimplemented_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.logger.i("onLoad")
    }
}

class extra_registration_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.logger.i("onLoad")
        context.commands.register("ghost") { _ -> }
    }
}
