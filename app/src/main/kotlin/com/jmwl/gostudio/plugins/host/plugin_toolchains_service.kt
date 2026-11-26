package com.jmwl.gostudio.plugins.host

import android.content.Context
import com.jmwl.gostudio.pluginapi.ToolchainState
import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginapi.Toolchains
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_log
import com.jmwl.gostudio.toolchain.toolchain_key
import com.jmwl.gostudio.toolchain.toolchain_contributions
import com.jmwl.gostudio.toolchain.toolchain_installer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class plugin_toolchains_service(context: Context) : Toolchains {

    private val installing = MutableStateFlow(emptySet<String>())
    private val _states = MutableStateFlow(compute_states())
    override val states: StateFlow<List<ToolchainState>> = _states

    internal fun refresh() {
        _states.value = compute_states()
    }

    override suspend fun ensureInstalled(id: String): Boolean {
        val def = toolchain_contributions.all().firstOrNull { it.id == id } ?: return false
        if (is_installed(def)) return true
        val activity = foreground_activity_tracker.current_activity()
        if (activity == null) {
            com.jmwl.gostudio.core.logging.logger_manager.e("plugin-host", "没有前台界面,无法安装工具链 ${def.name}")
            return false
        }
        installing.value = installing.value + toolchain_key(def)
        refresh()
        try {
            val ok = plugin_dialog_overlay.install_progress(activity, "安装 ${def.name}") { on_log, on_progress ->
                toolchain_installer.install(def, log_of(on_log, on_progress))
            }
            return ok && is_installed(def)
        } finally {
            installing.value = installing.value - toolchain_key(def)
            refresh()
        }
    }

    private fun is_installed(def: toolchain_def): Boolean =
        toolchain_contributions.installed().any { toolchain_key(it) == toolchain_key(def) }

    private fun compute_states(): List<ToolchainState> {
        val installing_ids = installing.value
        val installed_ids = toolchain_contributions.installed().map { toolchain_key(it) }.toSet()
        return toolchain_contributions.all().map { def ->
            val key = toolchain_key(def)
            val status = when {
                key in installing_ids -> ToolchainStatus.INSTALLING
                key in installed_ids -> ToolchainStatus.INSTALLED
                else -> ToolchainStatus.NOT_INSTALLED
            }
            ToolchainState(
                id = def.id,
                name = def.name,
                installedVersion = def.version?.takeIf { status == ToolchainStatus.INSTALLED },
                status = status
            )
        }
    }

    private fun log_of(on_log: (String) -> Unit, on_progress: (Int) -> Unit): toolchain_log {
        return object : toolchain_log {
            override fun log(line: String) {
                on_log(line)
            }

            override fun progress(percent: Int) {
                on_progress(percent)
            }
        }
    }
}
