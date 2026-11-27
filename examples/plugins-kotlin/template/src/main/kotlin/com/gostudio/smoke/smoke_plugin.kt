package com.gostudio.smoke

import androidx.compose.foundation.text.BasicText
import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.ProcessSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SmokePlugin : GostudioPlugin {
    override suspend fun onLoad(context: PluginContext) {
        val storage = context.storage
        storage.set("loaded", "1")
        storage.set("app_version", context.host.appVersionName)
        storage.set("api_level", context.host.apiLevel.toString())
        storage.set("plugin_dir_exists", if (context.plugin.dir.exists()) "1" else "0")
        storage.set("assets_dir_exists", if (context.plugin.assetsDir.exists()) "1" else "0")
        context.commands.register("smoke") { _ ->
            storage.set("smoke_command", "ok")
        }
        context.views.register("smoke-view") { _ ->
            BasicText("GoStudio 冒烟插件已加载")
        }
        context.scope.launch {
            processChecks(context)
        }
    }

    private suspend fun processChecks(context: PluginContext) {
        val storage = context.storage
        try {
            val result = context.processes.run(ProcessSpec(command = "echo gostudio-smoke"))
            storage.set("run_exit", result.exitCode.toString())
            storage.set("run_out", result.stdout.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            storage.set("run_exit", "error")
            storage.set("run_out", e.message ?: e.javaClass.name)
        }
        try {
            val handle = context.processes.start(ProcessSpec(command = "sh -c 'sleep 600'"))
            delay(2000)
            handle.stop()
            delay(1000)
            storage.set("process_stop_exit", handle.exitCode.value?.toString() ?: "none")
            val outLines = drainLines(handle.stdout)
            val errLines = drainLines(handle.stderr)
            storage.set("process_out_lines", outLines.size.toString())
            storage.set("process_err_lines", errLines.size.toString())
            storage.set("process_err_first", errLines.firstOrNull() ?: "")
            val closed = handle.stdout.isClosedForReceive && handle.stderr.isClosedForReceive
            storage.set("process_channels_closed", if (closed) "1" else "0")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            storage.set("process_stop_exit", "error")
            storage.set("process_channels_closed", e.message ?: e.javaClass.name)
        }
    }

    private fun drainLines(channel: ReceiveChannel<String>): List<String> {
        val lines = mutableListOf<String>()
        while (true) {
            val result = channel.tryReceive()
            if (result.isClosed || result.isFailure) break
            result.getOrNull()?.let { lines.add(it) }
        }
        return lines
    }
}
