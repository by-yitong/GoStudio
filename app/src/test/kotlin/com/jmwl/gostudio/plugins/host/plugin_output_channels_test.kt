package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test

class plugin_output_channels_test {

    @Test
    fun `超过 1000 行只保留最后 1000 行`() = runBlocking<Unit> {
        plugin_output_channels.log("p1", "插件一", "build", "", error = false)
        for (index in 1..1001) {
            plugin_output_channels.log("p1", "插件一", "build", index.toString(), error = false)
        }
        val channel = plugin_output_channels.channels.first { it.isNotEmpty() }.first { it.key == "p1/build" }
        assertThat(channel.lines).hasSize(1000)
        assertThat(channel.lines.first()).isEqualTo("2")
        assertThat(channel.lines.last()).isEqualTo("1001")
    }

    @Test
    fun `通道按插件 id 与通道名唯一`() = runBlocking<Unit> {
        plugin_output_channels.log("pa", "A", "build", "a1", error = false)
        plugin_output_channels.log("pa", "A", "build", "a2", error = false)
        plugin_output_channels.log("pa", "A", "test", "t1", error = false)
        plugin_output_channels.log("pb", "B", "build", "b1", error = false)
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.key == "pb/build" } && channels.any { it.key == "pa/test" }
        }
        assertThat(channels.filter { it.plugin_id == "pa" }.map { it.name })
            .containsExactly("build", "test")
        assertThat(channels.first { it.key == "pb/build" }.plugin_name).isEqualTo("B")
        assertThat(channels.first { it.key == "pa/build" }.lines).containsExactly("a1", "a2")
    }

    @Test
    fun `多行文本按行拆分`() = runBlocking<Unit> {
        plugin_output_channels.log("pm", "M", "split", "第一行\n第二行", error = false)
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.key == "pm/split" }
        }
        assertThat(channels.first { it.key == "pm/split" }.lines)
            .containsExactly("第一行", "第二行")
    }

    @Test
    fun `output service 的通道写入同一份通道列表`() = runBlocking<Unit> {
        val output = plugin_output_service("po", "输出插件")
        output.channel("build").log("普通行")
        output.channel("build").error("错误行")
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.key == "po/build" && it.lines.size == 2 }
        }
        val channel = channels.first { it.key == "po/build" }
        assertThat(channel.plugin_name).isEqualTo("输出插件")
        assertThat(channel.lines).containsExactly("普通行", "错误行")
    }

    @Test
    fun `任务通道的 sink 原样写入且名字是 tasks`() = runBlocking<Unit> {
        val sink = plugin_output_channels.task_sink("pt", "任务插件")
        sink.log("开始构建")
        sink.error("构建失败")
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.key == "pt/tasks" && it.lines.size == 2 }
        }
        assertThat(channels.first { it.key == "pt/tasks" }.name).isEqualTo("tasks")
        assertThat(channels.first { it.key == "pt/tasks" }.lines)
            .containsExactly("开始构建", "构建失败")
            .inOrder()
    }

    @Test
    fun `同一个 output service 的同名通道复用同一个 sink`() {
        val output = plugin_output_service("px", "X")
        assertThat(output.channel("a")).isSameInstanceAs(output.channel("a"))
    }
}
