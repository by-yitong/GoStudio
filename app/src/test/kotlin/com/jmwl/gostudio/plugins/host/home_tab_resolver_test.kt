package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.home_tab_def
import org.junit.Test

class home_tab_resolver_test {

    private fun tab(owner: String, id: String): home_tab_def =
        home_tab_def(owner = owner, id = id, title = "$owner/$id", icon = "Extension", view = id)

    @Test
    fun `plugin 页签的键是 owner 斜杠 id 加前缀`() {
        assertThat(plugin_home_tab_key(tab("a.b", "tools"))).isEqualTo("plugin:a.b/tools")
    }

    @Test
    fun `最多只显示三个插件页签`() {
        val tabs = listOf(
            tab("a.one", "t1"),
            tab("a.two", "t2"),
            tab("a.three", "t3"),
            tab("a.four", "t4")
        )

        assertThat(displayed_home_tabs(tabs).map { plugin_home_tab_key(it) }).containsExactly(
            "plugin:a.one/t1",
            "plugin:a.two/t2",
            "plugin:a.three/t3"
        ).inOrder()
    }

    @Test
    fun `内置键原样保留`() {
        assertThat(resolved_home_tab("projects", emptyList())).isEqualTo("projects")
        assertThat(resolved_home_tab("settings", emptyList())).isEqualTo("settings")
    }

    @Test
    fun `已移除的内置键回到项目`() {
        assertThat(resolved_home_tab("learn", emptyList())).isEqualTo("projects")
    }

    @Test
    fun `选中的插件页签还在列表里时保留`() {
        val tabs = listOf(tab("a.one", "t1"))

        assertThat(resolved_home_tab("plugin:a.one/t1", tabs)).isEqualTo("plugin:a.one/t1")
    }

    @Test
    fun `选中的插件页签不存在时回到项目`() {
        assertThat(resolved_home_tab("plugin:a.gone/t1", listOf(tab("a.one", "t1"))))
            .isEqualTo("projects")
    }

    @Test
    fun `选中的插件页签超出显示上限时回到项目`() {
        val tabs = listOf(
            tab("a.one", "t1"),
            tab("a.two", "t2"),
            tab("a.three", "t3"),
            tab("a.four", "t4")
        )

        assertThat(resolved_home_tab("plugin:a.four/t4", tabs)).isEqualTo("projects")
    }

    @Test
    fun `空选择与未知键都回到项目`() {
        assertThat(resolved_home_tab(null, emptyList())).isEqualTo("projects")
        assertThat(resolved_home_tab("plugin:", emptyList())).isEqualTo("projects")
        assertThat(resolved_home_tab("unknown", listOf(tab("a.one", "t1")))).isEqualTo("projects")
    }
}
