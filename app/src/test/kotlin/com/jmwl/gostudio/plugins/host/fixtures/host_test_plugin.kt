package com.jmwl.gostudio.plugins.host.fixtures

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.TaskHandle
import com.jmwl.gostudio.pluginapi.TaskSpec
import java.io.File

class host_test_plugin : GostudioPlugin {

    override suspend fun onLoad(context: PluginContext) {
        context.commands.register("hello") { }
        context.views.register("panel") { }
        runCatching {
            context.tools.register("echo") { _, _ ->
                java.util.zip.ZipFile(File(context.plugin.dir, "code.jar")).use { zip ->
                    zip.getInputStream(zip.getEntry("classes.dex")).readBytes().joinToString(",") { it.toString() }
                }
            }
        }
        var handle: TaskHandle? = null
        handle = context.tasks.start(TaskSpec(title = "夹具任务", project = null) {
            host_test_events.lifecycle.add("task_stop")
            handle?.finish(true)
        })
    }

    override suspend fun onUnload() {
        host_test_events.lifecycle.add("unload")
    }
}
