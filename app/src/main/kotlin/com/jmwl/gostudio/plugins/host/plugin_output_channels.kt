package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.pluginapi.Output
import com.jmwl.gostudio.pluginapi.OutputSink
import com.jmwl.gostudio.pluginapi.PluginLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class plugin_output_line(val text: String, val error: Boolean)

data class plugin_output_channel(
    val key: String,
    val plugin_id: String,
    val plugin_name: String,
    val name: String,
    val lines: List<plugin_output_line>,
    val total: Long
)

object plugin_output_channels {

    private const val max_lines_per_channel = 1000
    internal const val tasks_channel_name = "tasks"

    private val lock = Any()
    private class channel_entry(
        val plugin_id: String,
        var plugin_name: String,
        val name: String,
        val lines: ArrayDeque<plugin_output_line>,
        var total: Long
    )

    private val entries = LinkedHashMap<Pair<String, String>, channel_entry>()
    private val _channels = MutableStateFlow<List<plugin_output_channel>>(emptyList())
    val channels: StateFlow<List<plugin_output_channel>> = _channels

    fun log(plugin_id: String, plugin_name: String, channel: String, line: String, error: Boolean) {
        val map_key = plugin_id to channel
        synchronized(lock) {
            val entry = entries.getOrPut(map_key) {
                channel_entry(plugin_id, plugin_name, channel, ArrayDeque(), 0L)
            }
            entry.plugin_name = plugin_name
            for (part in line.split('\n')) {
                entry.lines.addLast(plugin_output_line(part, error))
                entry.total += 1
            }
            while (entry.lines.size > max_lines_per_channel) {
                entry.lines.removeFirst()
            }
            publish_locked(map_key, entry)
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

    private fun publish_locked(map_key: Pair<String, String>, entry: channel_entry) {
        val updated = plugin_output_channel(
            key = "${entry.plugin_id}/${entry.name}",
            plugin_id = entry.plugin_id,
            plugin_name = entry.plugin_name,
            name = entry.name,
            lines = entry.lines.toList(),
            total = entry.total
        )
        val current = _channels.value
        val index = current.indexOfFirst { it.plugin_id == map_key.first && it.name == map_key.second }
        _channels.value = if (index >= 0) {
            current.toMutableList().also { it[index] = updated }
        } else {
            current + updated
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
