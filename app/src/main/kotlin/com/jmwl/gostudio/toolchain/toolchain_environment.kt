package com.jmwl.gostudio.toolchain

import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.toolchain.runtime.toolchain_environment_snapshot
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object toolchain_contributions {

    private val provider = AtomicReference<() -> List<toolchain_def>> { emptyList() }
    private val installed_versions = AtomicReference<Map<String, String>>(emptyMap())

    fun set_provider(provider: () -> List<toolchain_def>) {
        this.provider.set(provider)
    }

    fun all(): List<toolchain_def> = provider.get().invoke()

    fun installed(): List<toolchain_def> {
        val cached = installed_versions.get()
        return all().filter { toolchain_key(it) in cached }
    }

    fun installed_version_of(def: toolchain_def): String? {
        return installed_versions.get()[toolchain_key(def)]
    }

    internal fun update_installed(versions: Map<String, String>) {
        installed_versions.set(versions)
    }

    internal fun reset() {
        provider.set { emptyList() }
        installed_versions.set(emptyMap())
    }
}

internal fun merge_path(toolchain_paths: List<String>, base_path: String): String =
    (toolchain_paths + base_path.split(':'))
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(":")

object toolchain_environment {

    private val refresh_mutex = Mutex()

    fun snapshot(): toolchain_environment_snapshot = snapshot(toolchain_manager.base_environment())

    internal fun snapshot(base: Map<String, String>): toolchain_environment_snapshot {
        val installed = toolchain_contributions.installed()
        val path = merge_path(installed.flatMap { it.path }, base["PATH"].orEmpty())
        val env = LinkedHashMap(base)
        for (def in installed) env.putAll(def.env)
        env["PATH"] = path
        return toolchain_environment_snapshot(path = path, env = env)
    }

    internal fun apply_to(base: Map<String, String>): Map<String, String> = snapshot(base).env

    suspend fun refresh() = refresh_mutex.withLock {
        val versions = LinkedHashMap<String, String>()
        for (def in toolchain_contributions.all()) {
            val version = toolchain_detector.installed_version(def) ?: continue
            versions[toolchain_key(def)] = version
        }
        toolchain_contributions.update_installed(versions)
    }
}
