package com.jmwl.gostudio.ui.screens.main

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_log
import com.jmwl.gostudio.plugins.host.toolchain_state
import org.junit.Test

class toolchain_card_view_test {

    private fun def(version: String? = null, uninstallable: Boolean = false): toolchain_def {
        val uninstall_fn: (suspend (toolchain_log) -> Boolean)? = if (uninstallable) { _ -> true } else null
        return toolchain_def(
            id = "go",
            owner = "builtin",
            name = "Go",
            category = "core",
            description = "",
            version = version,
            path = emptyList(),
            env = emptyMap(),
            requires = emptyList(),
            detect = { null },
            install = null,
            uninstall = uninstall_fn,
            install_recipe = null,
            uninstall_recipe = null
        )
    }

    private fun state(status: ToolchainStatus, installed_version: String? = null) =
        toolchain_state(id = "go", status = status, installed_version = installed_version)

    @Test
    fun `探测未完成时显示检测中且不给安装入口`() {
        val view = toolchain_card_view_of(def(version = "1.22.0"), null, probing = true)
        assertThat(view.status_text).isEqualTo("检测中")
        assertThat(view.action).isEqualTo(toolchain_card_action.PROBING)
        assertThat(view.status_danger).isFalse()
    }

    @Test
    fun `探测中优先于已安装可更新`() {
        val view = toolchain_card_view_of(
            def(version = "1.22.0"),
            state(ToolchainStatus.INSTALLED, installed_version = "1.20.0"),
            probing = true
        )
        assertThat(view.status_text).isEqualTo("检测中")
        assertThat(view.action).isEqualTo(toolchain_card_action.PROBING)
    }

    @Test
    fun `未安装时可点安装`() {
        val view = toolchain_card_view_of(def(version = "1.22.0"), null, probing = false)
        assertThat(view.status_text).isEqualTo("未安装")
        assertThat(view.action).isEqualTo(toolchain_card_action.INSTALL)
        assertThat(view.show_uninstall).isFalse()
    }

    @Test
    fun `安装中显示进度且不再给按钮`() {
        val view = toolchain_card_view_of(
            def(version = "1.22.0"),
            state(ToolchainStatus.INSTALLING),
            probing = false
        )
        assertThat(view.status_text).isEqualTo("安装中")
        assertThat(view.installing).isTrue()
        assertThat(view.action).isNull()
    }

    @Test
    fun `已安装同版本不出更新按钮且可卸载`() {
        val view = toolchain_card_view_of(
            def(version = "v1.22.0", uninstallable = true),
            state(ToolchainStatus.INSTALLED, installed_version = "1.22.0"),
            probing = false
        )
        assertThat(view.status_text).isEqualTo("已安装 · 1.22.0")
        assertThat(view.action).isNull()
        assertThat(view.status_danger).isFalse()
        assertThat(view.show_uninstall).isTrue()
    }

    @Test
    fun `已安装版本不符时提示更新`() {
        val view = toolchain_card_view_of(
            def(version = "1.22.0"),
            state(ToolchainStatus.INSTALLED, installed_version = "1.20.0"),
            probing = false
        )
        assertThat(view.status_text).isEqualTo("可更新")
        assertThat(view.status_danger).isTrue()
        assertThat(view.action).isEqualTo(toolchain_card_action.UPDATE)
        assertThat(view.show_uninstall).isFalse()
    }
}
