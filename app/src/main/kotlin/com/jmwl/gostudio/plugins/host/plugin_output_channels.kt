package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.pluginapi.Output
import com.jmwl.gostudio.pluginapi.OutputSink
import com.jmwl.gostudio.pluginapi.PluginLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class plugin_output_channel(
    val key: String,
    val plugin_id: String,
    val plugin_name: String,
    val name: String,
    val lines: List<String>
)

object plugin_output_channels {

    private const val max_lines_per_channel = 1000
    private const val tasks_channel_name = "tasks"

    private val lock = Any()
    private val lines_by_key = LinkedHashMap<String, MutableList<String>>()
    private val names_by_key = LinkedHashMap<String, Pair<String, String>>()
    private val _channels = MutableStateFlow<List<plugin_output_channel>>(emptyList())
    val channels: StateFlow<List<plugin_output_channel>> = _channels

    fun log(plugin_id: String, plugin_name: String, channel: String, line: String, error: Boolean) {
        val key = "$plugin_id/$channel"
        synchronized(lock) {
            names_by_key[key] = plugin_id to plugin_name
            val buffer = lines_by_key.getOrPut(key) { mutableListOf() }
            for (part in line.split('\n')) {
                buffer.add(part)
            }
            while (buffer.size > max_lines_per_channel) {
                buffer.removeAt(0)
            }
            publish_locked()
        }
    }

    fun channel_of(plugin_id: String, plugin_name: String, channel: String): OutputSink {
        return object : OutputSink {
            override fun log(line: String) {
                plugin_output_channels.log(plugin_id, plugin_name, channel, line, error = false)
            }

            override fun error(line: String) {
                plugin_output_channels.log(plugin_id, plugin_name, channel, line, error = true)
            }
        }
    }

    fun task_sink(plugin_id: String, plugin_name: String): OutputSink {
        return channel_of(plugin_id, plugin_name, tasks_channel_name)
    }

    private fun publish_locked() {
        _channels.value = names_by_key.map { (key, meta) ->
            plugin_output_channel(
                key = key,
                plugin_id = meta.first,
                plugin_name = meta.second,
                name = key.substringAfter('/'),
                lines = lines_by_key[key].orEmpty().toList()
            )
        }
    }
}

class plugin_output_service(
    private val plugin_id: String,
    private val plugin_name: String
) : Output {

    private val sinks = HashMap<String, OutputSink>()
    private val lock = Any()

    override fun channel(name: String): OutputSink = synchronized(lock) {
        sinks.getOrPut(name) { plugin_output_channels.channel_of(plugin_id, plugin_name, name) }
    }
}

class plugin_logger_impl(private val plugin_id: String) : PluginLogger {

    private val tag = "plugin/$plugin_id"

    override fun i(message: String) {
        logger_manager.i(tag, message)
    }

    override fun w(message: String) {
        logger_manager.w(tag, message)
    }

    override fun e(message: String, error: Throwable?) {
        if (error == null) {
            logger_manager.e(tag, message)
        } else {
            logger_manager.e(tag, message, error)
        }
    }
}
