package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_log
import com.jmwl.gostudio.toolchain.toolchain_contributions
import com.jmwl.gostudio.toolchain.toolchain_detector
import com.jmwl.gostudio.toolchain.toolchain_installer
import com.jmwl.gostudio.toolchain.toolchain_key
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class toolchain_state(
    val id: String,
    val status: ToolchainStatus,
    val installed_version: String?
)

internal fun normalized_version(value: String?): String? =
    value?.trim()?.removePrefix("v")?.takeIf { it.isNotEmpty() }

object toolchain_status_store {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refresh_mutex = Mutex()
    private val operation_locks = ConcurrentHashMap<String, Mutex>()
    private val operating = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var last_versions: Map<String, String> = emptyMap()
    private val _states = MutableStateFlow(compute_states(emptyMap()))
    val states: StateFlow<List<toolchain_state>> = _states

    private val _probed = MutableStateFlow(false)
    val probed: StateFlow<Boolean> = _probed

    internal var probe_version: (suspend (toolchain_def) -> String?)? = null
    internal var run_install: suspend (toolchain_def, toolchain_log) -> Boolean = { def, log ->
        toolchain_installer.install(def, log, refresh_environment = false)
    }
    internal var run_uninstall: suspend (toolchain_def, toolchain_log) -> Boolean = { def, log ->
        toolchain_installer.uninstall(def, log, refresh_environment = false)
    }

    fun refresh() {
        scope.launch { refresh_once() }
    }

    suspend fun install(id: String, on_log: (String) -> Unit, on_progress: (Int) -> Unit): Boolean {
        val def = def_of(id) ?: return false
        return operate(def) {
            if (installed_and_same_version(def)) {
                true
            } else {
                run_install(def, log_of(on_log, on_progress))
            }
        }
    }

    suspend fun uninstall(id: String, on_log: (String) -> Unit): Boolean {
        val def = def_of(id) ?: return false
        return operate(def) { run_uninstall(def, log_of(on_log, {})) }
    }

    internal fun installing_keys(): Set<String> = operating.toSet()

    internal fun publish_cached() {
        _probed.value = true
        publish()
    }

    internal fun reset_probed() {
        _probed.value = false
    }

    internal fun reset_for_tests() {
        last_versions = emptyMap()
        operating.clear()
        _probed.value = false
        _states.value = compute_states(emptyMap())
    }

    internal suspend fun refresh_once() = refresh_mutex.withLock {
        withContext(Dispatchers.IO) {
            val versions = LinkedHashMap<String, String>()
            for (def in toolchain_contributions.all()) {
                val version = probe_of(def) ?: continue
                versions[toolchain_key(def)] = version
            }
            last_versions = versions
            plugin_toolchains_state.accept_installed(versions)
            _probed.value = true
            publish()
        }
    }

    internal suspend fun await_ready(id: String): Boolean {
        val def = def_of(id) ?: return false
        return lock_of(toolchain_key(def)).withLock {
            installed_version_of(def) != null
        }
    }

    private fun installed_version_of(def: toolchain_def): String? =
        last_versions[toolchain_key(def)] ?: toolchain_contributions.installed_version_of(def)

    private suspend fun probe_of(def: toolchain_def): String? =
        probe_version?.invoke(def) ?: toolchain_detector.installed_version(def)

    private fun installed_and_same_version(def: toolchain_def): Boolean {
        val installed = installed_version_of(def) ?: return false
        return def.version == null || normalized_version(def.version) == normalized_version(installed)
    }

    private suspend fun operate(def: toolchain_def, operation: suspend () -> Boolean): Boolean {
        val key = toolchain_key(def)
        return lock_of(key).withLock {
            operating.add(key)
            publish()
            try {
                val ok = withContext(Dispatchers.IO) { operation() }
                refresh_once()
                ok
            } finally {
                operating.remove(key)
                publish()
            }
        }
    }

    private fun def_of(id: String): toolchain_def? =
        toolchain_contributions.all().firstOrNull { it.id == id }

    private fun lock_of(key: String): Mutex =
        operation_locks.getOrPut(key) { Mutex() }

    private fun publish() {
        _states.update { compute_states(last_versions) }
        plugin_toolchains_state.refresh()
    }

    private fun compute_states(versions: Map<String, String>): List<toolchain_state> {
        val installing_keys = installing_keys()
        return toolchain_contributions.all().map { def ->
            val key = toolchain_key(def)
            val version = versions[key] ?: toolchain_contributions.installed_version_of(def)
            val status = when {
                key in installing_keys -> ToolchainStatus.INSTALLING
                version != null -> ToolchainStatus.INSTALLED
                else -> ToolchainStatus.NOT_INSTALLED
            }
            toolchain_state(
                id = def.id,
                status = status,
                installed_version = version.takeIf { status == ToolchainStatus.INSTALLED }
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

