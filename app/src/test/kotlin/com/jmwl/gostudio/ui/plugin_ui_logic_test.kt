package com.jmwl.gostudio.ui

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.view_def
import com.jmwl.gostudio.ui.screens.editor.editor_output_line_level
import com.jmwl.gostudio.plugins.host.plugin_output_channels
import com.jmwl.gostudio.ui.components.number_to_text
import com.jmwl.gostudio.ui.components.parse_setting_value
import com.jmwl.gostudio.ui.screens.editor.drain_plugin_output_into
import com.jmwl.gostudio.ui.screens.editor.editor_limited_views
import com.jmwl.gostudio.ui.screens.editor.editor_output_panel_state
import com.jmwl.gostudio.ui.screens.editor.skip_plugin_output_before
import com.jmwl.gostudio.ui.screens.main.match_plugin_host_log_line
import com.jmwl.gostudio.ui.screens.main.plugin_host_log_match
import org.junit.Test

class editor_limited_views_test {

    private fun view(owner: String, id: String, container: String) =
        view_def(owner, id, "标题-$id", "Notes", container)

    @Test
    fun `同插件超过两个页签时只保留前两个`() {
        val views = listOf(
            view("p", "a", "editor.panel"),
            view("p", "b", "editor.panel"),
            view("p", "c", "editor.panel"),
            view("p", "d", "editor.output")
        )
        val limited = editor_limited_views(views, "editor.panel")
        assertThat(limited.map { it.id }).containsExactly("a", "b").inOrder()
    }

    @Test
    fun `不同插件各自占两个名额且顺序稳定`() {
        val views = listOf(
            view("p", "a", "editor.panel"),
            view("q", "x", "editor.panel"),
            view("p", "b", "editor.panel"),
            view("q", "y", "editor.panel"),
            view("p", "c", "editor.panel")
        )
        val limited = editor_limited_views(views, "editor.panel")
        assertThat(limited.map { it.key }).containsExactly("p/a", "q/x", "p/b", "q/y").inOrder()
    }
}

class drain_plugin_output_into_test {

    private fun state() = editor_output_panel_state()

    private fun channels_of(plugin_id: String) =
        plugin_output_channels.channels.value.filter { it.plugin_id == plugin_id }

    private val first_id = "ui-drain-a"
    private val truncate_id = "ui-drain-b"
    private val error_id = "ui-drain-c"
    private val tagged_id = "ui-drain-d"
    private val channel_id = "ui-drain-e"

    @Test
    fun `编辑器开始收集之前的旧输出不会进入这个编辑器的面板`() {
        val target = state()
        val id = "ui-skip-a"
        plugin_output_channels.log(id, "插件P", "tasks", "old-1", error = false)
        plugin_output_channels.log(id, "Git", "git", "old-2", error = true)

        skip_plugin_output_before(target, channels_of(id))
        drain_plugin_output_into(target, channels_of(id))

        assertThat(target.output_lines).isEmpty()
        assertThat(target.plugin_lines).isEmpty()

        plugin_output_channels.log(id, "插件P", "tasks", "new-1", error = false)
        plugin_output_channels.log(id, "Git", "git", "new-2", error = true)
        drain_plugin_output_into(target, channels_of(id))

        assertThat(target.output_lines.map { it.text }).containsExactly("new-1")
        assertThat(target.plugin_lines.map { it.text }).containsExactly("Git / git: new-2")
    }

    @Test
    fun `首次合并全量行且重复收集不重复追加`() {
        val target = state()
        plugin_output_channels.log(first_id, "插件P", "tasks", "line1\nline2", error = false)

        drain_plugin_output_into(target, channels_of(first_id))
        assertThat(target.output_lines.map { it.text }).containsExactly("line1", "line2").inOrder()

        drain_plugin_output_into(target, channels_of(first_id))
        assertThat(target.output_lines.map { it.text }).containsExactly("line1", "line2").inOrder()
    }

    @Test
    fun `通道截头后新行仍持续进入且不重复旧行`() {
        val target = state()
        for (i in 0 until 1000) {
            plugin_output_channels.log(truncate_id, "插件P", "tasks", "old-$i", error = false)
        }
        drain_plugin_output_into(target, channels_of(truncate_id))
        assertThat(target.output_lines.size).isEqualTo(1000)

        plugin_output_channels.log(truncate_id, "插件P", "tasks", "new-1", error = false)
        plugin_output_channels.log(truncate_id, "插件P", "tasks", "new-2", error = false)
        drain_plugin_output_into(target, channels_of(truncate_id))

        assertThat(target.output_lines.size).isEqualTo(1000)
        val texts = target.output_lines.map { it.text }
        assertThat(texts.last()).isEqualTo("new-2")
        assertThat(texts[texts.size - 2]).isEqualTo("new-1")
        assertThat(texts.toSet()).hasSize(texts.size)
    }

    @Test
    fun `错误行带错误标记`() {
        val target = state()
        plugin_output_channels.log(error_id, "插件P", "tasks", "boom", error = true)
        drain_plugin_output_into(target, channels_of(error_id))
        assertThat(target.output_lines.single().level).isEqualTo(editor_output_line_level.ERROR)
    }

    @Test
    fun `任务的输出进「输出」页签并去掉插件名前缀,别的通道仍带前缀进「日志」`() {
        val target = state()
        plugin_output_channels.log(tagged_id, "插件P", "tasks", "[插件P] 运行 demo\n[插件P] 编译完成", error = false)
        plugin_output_channels.log(channel_id, "插件P", "pack", "打包失败", error = true)

        drain_plugin_output_into(target, channels_of(tagged_id) + channels_of(channel_id))

        assertThat(target.output_lines.map { it.text }).containsExactly("运行 demo", "编译完成").inOrder()
        assertThat(target.plugin_lines.map { it.text }).containsExactly("插件P / pack: 打包失败")
    }
}

class plugin_host_log_match_test {

    private val tag = "plugin/com.example.p"

    @Test
    fun `错误级日志行被识别为错误`() {
        val raw = "2026-11-27 10:00:00.000 E/$tag: 出错了"
        val match = match_plugin_host_log_line(raw, tag, previous_hit = false)
        assertThat(match).isEqualTo(plugin_host_log_match(true, true))
    }

    @Test
    fun `信息级日志行不是错误`() {
        val raw = "2026-11-27 10:00:00.000 I/$tag: 正常"
        val match = match_plugin_host_log_line(raw, tag, previous_hit = false)
        assertThat(match).isEqualTo(plugin_host_log_match(true, false))
    }

    @Test
    fun `同前缀的更长插件 id 不误命中`() {
        val raw = "2026-11-27 10:00:00.000 I/plugin/com.example.p.long: 别家的日志"
        val match = match_plugin_host_log_line(raw, tag, previous_hit = false)
        assertThat(match.include).isFalse()
    }

    @Test
    fun `命中后的缩进续行一并收录`() {
        val stack_line = "\tat com.example.Foo.bar(Foo.java:1)"
        val match = match_plugin_host_log_line(stack_line, tag, previous_hit = true)
        assertThat(match).isEqualTo(plugin_host_log_match(true, false))
        val without_hit = match_plugin_host_log_line(stack_line, tag, previous_hit = false)
        assertThat(without_hit.include).isFalse()
    }

    @Test
    fun `命中后的 Caused by 行收录并按错误显示`() {
        val caused_by = "Caused by: java.lang.IllegalStateException: 根因"
        val match = match_plugin_host_log_line(caused_by, tag, previous_hit = true)
        assertThat(match).isEqualTo(plugin_host_log_match(true, true))
        val without_hit = match_plugin_host_log_line(caused_by, tag, previous_hit = false)
        assertThat(without_hit.include).isFalse()
    }

    @Test
    fun `命中后的 more 省略行收录`() {
        val more_line = "... 12 more"
        val match = match_plugin_host_log_line(more_line, tag, previous_hit = true)
        assertThat(match).isEqualTo(plugin_host_log_match(true, false))
        val indented_more = "    ... 12 more"
        assertThat(match_plugin_host_log_line(indented_more, tag, previous_hit = true).include).isTrue()
        val without_hit = match_plugin_host_log_line(more_line, tag, previous_hit = false)
        assertThat(without_hit.include).isFalse()
    }

    @Test
    fun `别的 tag 行中断续行收集`() {
        val raw = "2026-11-27 10:00:00.001 I/other.tag: 别人的"
        val match = match_plugin_host_log_line(raw, tag, previous_hit = true)
        assertThat(match.include).isFalse()
    }
}

class setting_value_parse_test {

    @Test
    fun `整数字符串解析为 Long`() {
        val value = parse_setting_value("3", is_number = true)
        assertThat(value).isInstanceOf(Long::class.java)
        assertThat(value).isEqualTo(3L)
    }

    @Test
    fun `小数字符串解析为 Double`() {
        val value = parse_setting_value("3.5", is_number = true)
        assertThat(value).isInstanceOf(Double::class.java)
        assertThat(value).isEqualTo(3.5)
    }

    @Test
    fun `整值 Double 转文本不带小数点`() {
        assertThat(number_to_text(3.0)).isEqualTo("3")
        assertThat(number_to_text(3L)).isEqualTo("3")
        assertThat(number_to_text(3.5)).isEqualTo("3.5")
    }

    @Test
    fun `非法数字不保存返回 null`() {
        assertThat(parse_setting_value("abc", is_number = true)).isNull()
        assertThat(parse_setting_value("", is_number = true)).isNull()
    }

    @Test
    fun `文本设置原样返回`() {
        assertThat(parse_setting_value(" go run . ", is_number = false)).isEqualTo("go run .")
    }
}
