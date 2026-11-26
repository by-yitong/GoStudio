package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.ToolchainState
import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginapi.Toolchains
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_log
import com.jmwl.gostudio.toolchain.toolchain_contributions
import com.jmwl.gostudio.toolchain.toolchain_installer
import com.jmwl.gostudio.toolchain.toolchain_key
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class plugin_toolchains_service : Toolchains {

    override val states: StateFlow<List<ToolchainState>>
        get() = plugin_toolchains_state.states

    override suspend fun ensureInstalled(id: String): Boolean {
        return plugin_toolchains_state.ensure_installed(id)
    }
}

internal object plugin_toolchains_state {

    private val install_locks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val installing_counts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val _states = MutableStateFlow(compute_states(emptySet()))
    val states: StateFlow<List<ToolchainState>> = _states

    fun refresh() {
        _states.value = compute_states(installing_counts.keys)
    }

    suspend fun ensure_installed(id: String): Boolean {
        val def = toolchain_contributions.all().firstOrNull { it.id == id } ?: return false
        val key = toolchain_key(def)
        return lock_of(key).withLock {
            if (is_installed(def)) return@withLock true
            val activity = foreground_activity_tracker.current_activity()
            add_installing(key)
            try {
                val ok = plugin_dialog_overlay.install_progress(activity, "安装 ${def.name}") { on_log, on_progress ->
                    withContext(Dispatchers.IO) {
                        toolchain_installer.install(def, log_of(on_log, on_progress))
                    }
                }
                refresh()
                ok && is_installed(def)
            } finally {
                remove_installing(key)
                refresh()
            }
        }
    }

    private fun lock_of(key: String): Mutex =
        install_locks.getOrPut(key) { Mutex() }

    private fun add_installing(key: String) {
        installing_counts.merge(key, 1) { old, _ -> old + 1 }
        refresh()
    }

    private fun remove_installing(key: String) {
        installing_counts.compute(key) { _, count -> (count ?: 1) - 1 }
        val remaining = installing_counts[key] ?: 0
        if (remaining <= 0) installing_counts.remove(key, remaining)
        refresh()
    }

    private fun is_installed(def: toolchain_def): Boolean =
        toolchain_contributions.installed().any { toolchain_key(it) == toolchain_key(def) }

    private fun compute_states(installing_ids: Set<String>): List<ToolchainState> {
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
                installedVersion = when (status) {
                    ToolchainStatus.INSTALLED -> toolchain_contributions.installed_version_of(def) ?: ""
                    else -> null
                },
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
