package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.plugins.plugin_broken_record
import com.jmwl.gostudio.plugins.plugin_install_source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class plugin_card_model_test {

    @Test
    fun `六种状态的判定`() {
        assertEquals(plugin_card_state.ENABLED, plugin_card_state_of(enabled = true, broken = false, incompatible = false))
        assertEquals(plugin_card_state.DISABLED, plugin_card_state_of(enabled = false, broken = false, incompatible = false))
        assertEquals(plugin_card_state.BROKEN, plugin_card_state_of(enabled = false, broken = true, incompatible = false))
        assertEquals(plugin_card_state.INCOMPATIBLE, plugin_card_state_of(enabled = false, broken = false, incompatible = true))
    }

    @Test
    fun `不兼容优先于出错与启用`() {
        assertEquals(plugin_card_state.INCOMPATIBLE, plugin_card_state_of(enabled = true, broken = true, incompatible = true))
        assertEquals(plugin_card_state.INCOMPATIBLE, plugin_card_state_of(enabled = true, broken = false, incompatible = true))
    }

    @Test
    fun `出错优先于启用`() {
        assertEquals(plugin_card_state.BROKEN, plugin_card_state_of(enabled = true, broken = true, incompatible = false))
    }

    @Test
    fun `卡片模型的状态与内置判断`() {
        val broken = plugin_broken_record(reason = "onLoad 失败", at = 100L, version = "1.0.0")
        val model = plugin_card_model(
            id = "com.example.demo",
            name = "演示插件",
            version = "1.0.0",
            author = "dev",
            description = "",
            source = plugin_install_source.LOCAL,
            enabled = false,
            broken = broken,
            incompatible = false,
            contributions = emptyMap()
        )
        assertEquals(plugin_card_state.BROKEN, model.state)
        assertFalse(model.builtin)
        assertEquals("本地导入", model.source_label)
        assertEquals("onLoad 失败", model.broken?.reason)

        val builtin_model = model.copy(source = plugin_install_source.BUILTIN, broken = null, enabled = true)
        assertEquals(plugin_card_state.ENABLED, builtin_model.state)
        assertTrue(builtin_model.builtin)
        assertEquals("内置", builtin_model.source_label)
    }

    @Test
    fun `市场更新后的内置插件仍按内置处理不可卸载`() {
        val model = plugin_card_model(
            id = "com.example.builtin",
            name = "内置插件",
            version = "1.1.0",
            author = "dev",
            description = "",
            source = plugin_install_source.MARKET,
            enabled = true,
            broken = null,
            incompatible = false,
            contributions = emptyMap(),
            category = "builtin"
        )

        assertTrue(model.builtin)
        assertEquals("市场", model.source_label)
    }

    @Test
    fun `非内置来源且清单没有 builtin 分类时按普通插件处理`() {
        val model = plugin_card_model(
            id = "com.example.market",
            name = "市场插件",
            version = "1.0.0",
            author = "dev",
            description = "",
            source = plugin_install_source.MARKET,
            enabled = true,
            broken = null,
            incompatible = false,
            contributions = emptyMap(),
            category = ""
        )

        assertFalse(model.builtin)
    }

    @Test
    fun `贡献数量只保留非零键`() {
        val contributions = plugin_card_contributions(
            plugin_contribution_counts(
                commands = 2,
                views = 1,
                tools = 0,
                project_templates = 3,
                languages = 0,
                toolchains = 1,
                configurations = 4,
                skills = 2
            )
        )
        assertEquals(
            linkedMapOf(
                "命令" to 2,
                "界面" to 1,
                "项目模板" to 3,
                "工具链" to 1,
                "设置项" to 4,
                "AI 技能" to 2
            ),
            contributions
        )
    }

    @Test
    fun `全部为零时贡献为空`() {
        assertTrue(plugin_card_contributions(plugin_contribution_counts()).isEmpty())
    }

    @Test
    fun `权限声明文案`() {
        assertEquals(
            "此插件在 App 内运行,拥有 App 的全部权限:读写你的项目文件、访问网络、执行命令。仅安装可信来源的插件。",
            plugin_permission_text(emptyList())
        )
        assertEquals(
            "此插件声明了以下能力:执行命令、访问网络、悬浮窗。仅安装可信来源的插件。",
            plugin_permission_text(listOf("processes", "network", "floatingWindow"))
        )
        assertEquals(
            "此插件声明了以下能力:自定义能力。仅安装可信来源的插件。",
            plugin_permission_text(listOf("自定义能力"))
        )
    }

    @Test
    fun `视图挂载位置描述`() {
        val view = com.jmwl.gostudio.pluginruntime.view_def(
            owner = "com.example.demo",
            id = "browser",
            title = "数据库",
            icon = "Storage",
            container = "editor.panel"
        )
        assertEquals("编辑器侧边页签", view_location_label(view))
        assertEquals(
            "全屏页面",
            view_location_label(view.copy(container = "screen"))
        )
    }

    @Test
    fun `市场条目兼容判定`() {
        val level = com.jmwl.gostudio.pluginapi.PluginApi.LEVEL
        assertTrue(marketplace_entry_compatible(api = 0, min_app_version = 0, host_version_code = 100))
        assertTrue(marketplace_entry_compatible(api = level, min_app_version = 100, host_version_code = 100))
        assertFalse(marketplace_entry_compatible(api = level + 1, min_app_version = 0, host_version_code = 100))
        assertFalse(marketplace_entry_compatible(api = 0, min_app_version = 101, host_version_code = 100))
    }
}
