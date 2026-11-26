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
        assertThat(channel.lines.first().text).isEqualTo("2")
        assertThat(channel.lines.last().text).isEqualTo("1001")
    }

    @Test
    fun `通道按插件 id 与通道名唯一`() = runBlocking<Unit> {
        plugin_output_channels.log("pa", "A", "build", "a1", error = false)
        plugin_output_channels.log("pa", "A", "build", "a2", error = false)
        plugin_output_channels.log("pa", "A", "test", "t1", error = false)
        plugin_output_channels.log("pb", "B", "build", "b1", error = false)
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.plugin_id == "pb" } && channels.any { it.plugin_id == "pa" && it.name == "test" }
        }
        assertThat(channels.filter { it.plugin_id == "pa" }.map { it.name })
            .containsExactly("build", "test")
        assertThat(channels.first { it.plugin_id == "pb" }.plugin_name).isEqualTo("B")
        assertThat(channels.first { it.plugin_id == "pa" && it.name == "build" }.lines.map { it.text })
            .containsExactly("a1", "a2")
    }

    @Test
    fun `通道名含斜杠时与拼接出来的键不碰撞`() = runBlocking<Unit> {
        plugin_output_channels.log("pk", "K", "a/b", "行一", error = false)
        plugin_output_channels.log("pk/a", "K2", "b", "行二", error = false)
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.plugin_id == "pk" } && channels.any { it.plugin_id == "pk/a" }
        }
        val relevant = channels.filter { it.plugin_id == "pk" || it.plugin_id == "pk/a" }
        assertThat(relevant).hasSize(2)
        assertThat(relevant.map { it.key }.distinct()).containsExactly("pk/a/b")
        assertThat(relevant.first { it.plugin_id == "pk" }.lines.single().text).isEqualTo("行一")
        assertThat(relevant.first { it.plugin_id == "pk/a" }.lines.single().text).isEqualTo("行二")
    }

    @Test
    fun `多行文本按行拆分`() = runBlocking<Unit> {
        plugin_output_channels.log("pm", "M", "split", "第一行\n第二行", error = false)
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.plugin_id == "pm" }
        }
        assertThat(channels.first { it.plugin_id == "pm" }.lines.map { it.text })
            .containsExactly("第一行", "第二行")
    }

    @Test
    fun `用 error 写入的行带错误标记`() = runBlocking<Unit> {
        val sink = plugin_output_channels.channel_of("pe", "E", "mix")
        sink.log("正常行")
        sink.error("出错了")
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.plugin_id == "pe" && it.lines.size == 2 }
        }
        assertThat(channels.first { it.plugin_id == "pe" }.lines)
            .containsExactly(
                plugin_output_line("正常行", false),
                plugin_output_line("出错了", true)
            )
            .inOrder()
    }

    @Test
    fun `output service 的通道写入同一份通道列表`() = runBlocking<Unit> {
        val output = plugin_output_service("po", "输出插件")
        output.channel("build").log("普通行")
        output.channel("build").error("错误行")
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.plugin_id == "po" && it.lines.size == 2 }
        }
        val channel = channels.first { it.plugin_id == "po" }
        assertThat(channel.plugin_name).isEqualTo("输出插件")
        assertThat(channel.lines).containsExactly(
            plugin_output_line("普通行", false),
            plugin_output_line("错误行", true)
        )
    }

    @Test
    fun `任务通道的 sink 原样写入且名字是 tasks`() = runBlocking<Unit> {
        val sink = plugin_output_channels.task_sink("pt", "任务插件")
        sink.log("开始构建")
        sink.error("构建失败")
        val channels = plugin_output_channels.channels.first { channels ->
            channels.any { it.plugin_id == "pt" && it.lines.size == 2 }
        }
        assertThat(channels.first { it.plugin_id == "pt" }.name).isEqualTo("tasks")
        assertThat(channels.first { it.plugin_id == "pt" }.lines.map { it.text })
            .containsExactly("开始构建", "构建失败")
            .inOrder()
    }

    @Test
    fun `同一个 output service 的同名通道复用同一个 sink`() {
        val output = plugin_output_service("px", "X")
        assertThat(output.channel("a")).isSameInstanceAs(output.channel("a"))
    }
}
