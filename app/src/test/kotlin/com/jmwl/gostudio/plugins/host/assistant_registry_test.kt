package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.assistant_def
import com.jmwl.gostudio.pluginruntime.plugin_state
import com.jmwl.gostudio.pluginruntime.plugin_status
import org.junit.After
import org.junit.Test

class assistant_registry_test {

    private var remembered_owner: String? = null
    private var saved_owner: String? = null
    private var fixed_assistants: List<assistant_def> = emptyList()

    @After
    fun restore() {
        remembered_owner = null
        saved_owner = null
        fixed_assistants = emptyList()
        assistant_registry.default_owner_reader = { null }
        assistant_registry.default_owner_writer = {}
        assistant_registry.assistants_source = { emptyList() }
    }

    @Test
    fun `已激活和尚未激活但可用的插件都算助手 停用与损坏的不算`() {
        val all = listOf(def("a.one"), def("a.two"), def("a.three"), def("a.four"))
        val states = listOf(
            state("a.one", plugin_status.ACTIVE),
            state("a.two", plugin_status.READY),
            state("a.three", plugin_status.BROKEN),
            state("a.four", plugin_status.DISABLED)
        )

        val result = assistant_registry.available_assistants(all, states)

        assertThat(result.map { it.owner }).containsExactly("a.one", "a.two").inOrder()
    }

    @Test
    fun `记住的 owner 在列表里时默认就是它`() {
        fixed_assistants = listOf(def("a.one"), def("a.two"))
        remembered_owner = "a.two"
        inject()

        assertThat(assistant_registry.default()!!.owner).isEqualTo("a.two")
    }

    @Test
    fun `记住的 owner 不在列表里时回退到第一个`() {
        fixed_assistants = listOf(def("a.one"), def("a.two"))
        remembered_owner = "a.gone"
        inject()

        assertThat(assistant_registry.default()!!.owner).isEqualTo("a.one")
    }

    @Test
    fun `没有记住 owner 时默认取第一个`() {
        fixed_assistants = listOf(def("a.one"), def("a.two"))
        remembered_owner = null
        inject()

        assertThat(assistant_registry.default()!!.owner).isEqualTo("a.one")
    }

    @Test
    fun `列表为空时默认为 null`() {
        fixed_assistants = emptyList()
        remembered_owner = "a.one"
        inject()

        assertThat(assistant_registry.default()).isNull()
    }

    @Test
    fun `set_default 把 owner 写进存储且可清空`() {
        var written: String? = null
        assistant_registry.default_owner_reader = { remembered_owner }
        assistant_registry.default_owner_writer = { written = it }
        assistant_registry.assistants_source = { emptyList() }

        assistant_registry.set_default("a.two")
        assertThat(written).isEqualTo("a.two")

        assistant_registry.set_default(null)
        assertThat(written).isNull()
    }

    private fun inject() {
        assistant_registry.default_owner_reader = { remembered_owner }
        assistant_registry.default_owner_writer = { saved_owner = it }
        assistant_registry.assistants_source = { fixed_assistants }
    }

    @Test
    fun `工具栏入口路由到默认助手的 open 命令`() {
        val assistant = def("a.one", explain = "explain", fix = "fix", settings = "settings")

        assertThat(ai_entry_route_of(ai_entry_action.toolbar, assistant))
            .isEqualTo(ai_entry_route("a.one", "open"))
    }

    @Test
    fun `选区入口只在声明了 explain 时走插件`() {
        assertThat(ai_entry_route_of(ai_entry_action.selection, def("a.one"))).isNull()
        assertThat(ai_entry_route_of(ai_entry_action.selection, def("a.one", explain = "explain")))
            .isEqualTo(ai_entry_route("a.one", "explain"))
    }

    @Test
    fun `诊断入口只在声明了 fix 时走插件`() {
        assertThat(ai_entry_route_of(ai_entry_action.diagnostics, def("a.one"))).isNull()
        assertThat(ai_entry_route_of(ai_entry_action.diagnostics, def("a.one", fix = "fix")))
            .isEqualTo(ai_entry_route("a.one", "fix"))
    }

    @Test
    fun `设置入口只在声明了 settings 时走插件`() {
        assertThat(ai_entry_route_of(ai_entry_action.settings, def("a.one"))).isNull()
        assertThat(ai_entry_route_of(ai_entry_action.settings, def("a.one", settings = "settings")))
            .isEqualTo(ai_entry_route("a.one", "settings"))
    }

    @Test
    fun `没有默认助手时所有入口都没有路由`() {
        for (action in ai_entry_action.entries) {
            assertThat(ai_entry_route_of(action, null)).isNull()
        }
    }

    @Test
    fun `入口可见性按动作要求判断`() {
        val bare = def("a.one")
        val full = def("a.one", explain = "explain", fix = "fix", settings = "settings")

        assertThat(ai_entry_visible(ai_entry_action.toolbar, bare)).isTrue()
        assertThat(ai_entry_visible(ai_entry_action.toolbar, null)).isFalse()

        assertThat(ai_entry_visible(ai_entry_action.selection, bare)).isFalse()
        assertThat(ai_entry_visible(ai_entry_action.selection, full)).isTrue()

        assertThat(ai_entry_visible(ai_entry_action.diagnostics, full)).isTrue()
        assertThat(ai_entry_visible(ai_entry_action.diagnostics, bare)).isFalse()

        assertThat(ai_entry_visible(ai_entry_action.settings, full)).isTrue()
        assertThat(ai_entry_visible(ai_entry_action.settings, bare)).isFalse()
    }

    @Test
    fun `没有默认助手时四个入口全部不可见`() {
        for (action in ai_entry_action.entries) {
            assertThat(ai_entry_visible(action, null)).isFalse()
        }
    }

    private fun def(
        owner: String,
        explain: String? = null,
        fix: String? = null,
        settings: String? = null
    ): assistant_def =
        assistant_def(owner = owner, name = "助手-$owner", open = "open", explain = explain, fix = fix, settings = settings)

    private fun state(id: String, status: plugin_status): plugin_state =
        plugin_state(id = id, name = id, version = "1.0.0", status = status, error = null, error_at = null)
}
