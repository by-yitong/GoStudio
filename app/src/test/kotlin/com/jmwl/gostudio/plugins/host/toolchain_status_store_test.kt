package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.toolchain.toolchain_contributions
import com.jmwl.gostudio.toolchain.toolchain_key
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test

class toolchain_status_store_test {

    private val previous_install = toolchain_status_store.run_install
    private val previous_uninstall = toolchain_status_store.run_uninstall
    private val versions = LinkedHashMap<String, String>()
    private val install_calls = AtomicInteger(0)
    private val uninstall_calls = AtomicInteger(0)
    private var install_result = true
    private var uninstall_result = true

    @Before
    fun setUp() {
        toolchain_contributions.reset()
        versions.clear()
        install_calls.set(0)
        uninstall_calls.set(0)
        install_result = true
        uninstall_result = true
        toolchain_status_store.probe_version = { def -> versions[def.id] }
        toolchain_status_store.run_install = { _, _ ->
            install_calls.incrementAndGet()
            install_result
        }
        toolchain_status_store.run_uninstall = { _, _ ->
            uninstall_calls.incrementAndGet()
            uninstall_result
        }
    }

    @After
    fun tearDown() {
        toolchain_contributions.reset()
        toolchain_status_store.probe_version = null
        toolchain_status_store.run_install = previous_install
        toolchain_status_store.run_uninstall = previous_uninstall
        toolchain_status_store.reset_for_tests()
    }

    private fun def_of(id: String): toolchain_def = toolchain_def(
        id = id,
        owner = "test",
        name = id,
        category = "development",
        description = "",
        version = null,
        path = emptyList(),
        env = emptyMap(),
        requires = emptyList(),
        detect = { null },
        install = null,
        uninstall = null,
        install_recipe = null,
        uninstall_recipe = null
    )

    @Test
    fun `探测结果映射到已安装与未安装状态`() = runBlocking {
        toolchain_contributions.set_provider { listOf(def_of("go"), def_of("git")) }
        versions["go"] = "1.26.3"
        toolchain_status_store.refresh_once()
        val states = toolchain_status_store.states.value.associateBy { it.id }
        assertThat(states.getValue("go").status).isEqualTo(ToolchainStatus.INSTALLED)
        assertThat(states.getValue("go").installed_version).isEqualTo("1.26.3")
        assertThat(states.getValue("git").status).isEqualTo(ToolchainStatus.NOT_INSTALLED)
        assertThat(states.getValue("git").installed_version).isNull()
    }

    @Test
    fun `安装期间状态为安装中 结束后刷新为已安装`() = runBlocking {
        val install_started = CompletableDeferred<Unit>()
        val release_install = CompletableDeferred<Unit>()
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        toolchain_status_store.run_install = { _, _ ->
            install_calls.incrementAndGet()
            install_started.complete(Unit)
            release_install.await()
            versions["node"] = "22.1.0"
            true
        }
        val result = CompletableDeferred<Boolean>()
        val job = launch(Dispatchers.IO) { result.complete(toolchain_status_store.install("node", {}, {})) }
        withTimeout(5000) { install_started.await() }
        assertThat(toolchain_status_store.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLING)
        assertThat(toolchain_status_store.states.value.single().installed_version).isNull()
        release_install.complete(Unit)
        job.join()
        assertThat(result.await()).isTrue()
        assertThat(toolchain_status_store.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLED)
        assertThat(toolchain_status_store.states.value.single().installed_version).isEqualTo("22.1.0")
    }

    @Test
    fun `安装失败后回到未安装`() = runBlocking {
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        install_result = false
        val ok = toolchain_status_store.install("node", {}, {})
        assertThat(ok).isFalse()
        assertThat(install_calls.get()).isEqualTo(1)
        val state = toolchain_status_store.states.value.single()
        assertThat(state.status).isEqualTo(ToolchainStatus.NOT_INSTALLED)
        assertThat(state.installed_version).isNull()
    }

    @Test
    fun `卸载成功后回到未安装`() = runBlocking {
        toolchain_contributions.set_provider { listOf(def_of("go")) }
        versions["go"] = "1.26.3"
        toolchain_status_store.refresh_once()
        assertThat(toolchain_status_store.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLED)
        versions.remove("go")
        val ok = toolchain_status_store.uninstall("go") {}
        assertThat(ok).isTrue()
        assertThat(uninstall_calls.get()).isEqualTo(1)
        assertThat(toolchain_status_store.states.value.single().status).isEqualTo(ToolchainStatus.NOT_INSTALLED)
    }

    @Test
    fun `刷新结果同步给插件侧共享状态`() = runBlocking {
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        versions["node"] = "22.1.0"
        toolchain_status_store.refresh_once()
        val plugin_state = plugin_toolchains_state.states.value.single()
        assertThat(plugin_state.status).isEqualTo(ToolchainStatus.INSTALLED)
        assertThat(plugin_state.installedVersion).isEqualTo("22.1.0")
    }

    @Test
    fun `注册表里没有的工具链直接返回 false`() = runBlocking {
        toolchain_contributions.set_provider { emptyList() }
        assertThat(toolchain_status_store.install("missing", {}, {})).isFalse()
        assertThat(toolchain_status_store.uninstall("missing") {}).isFalse()
        assertThat(install_calls.get()).isEqualTo(0)
        assertThat(uninstall_calls.get()).isEqualTo(0)
    }

    @Test
    fun `工具页与插件入口并发安装时共用同一把锁只装一次`() = runBlocking {
        val install_started = CompletableDeferred<Unit>()
        val release_install = CompletableDeferred<Unit>()
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        toolchain_status_store.probe_version = { _ -> if (install_calls.get() > 0) "22.1.0" else null }
        toolchain_status_store.run_install = { _, _ ->
            install_calls.incrementAndGet()
            install_started.complete(Unit)
            release_install.await()
            true
        }
        val tool_page_result = CompletableDeferred<Boolean>()
        val plugin_result = CompletableDeferred<Boolean>()
        val first = launch(Dispatchers.IO) { tool_page_result.complete(toolchain_status_store.install("node", {}, {})) }
        withTimeout(5000) { install_started.await() }
        val second = launch(Dispatchers.IO) { plugin_result.complete(plugin_toolchains_state.ensure_installed("node")) }
        delay(300)
        assertThat(install_calls.get()).isEqualTo(1)

        release_install.complete(Unit)
        first.join()
        second.join()

        assertThat(tool_page_result.await()).isTrue()
        assertThat(plugin_result.await()).isTrue()
        assertThat(install_calls.get()).isEqualTo(1)
    }

    @Test
    fun `已安装且版本相同时工具页安装直接返回成功`() = runBlocking {
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        toolchain_status_store.probe_version = { _ -> "22.1.0" }
        toolchain_status_store.refresh_once()

        val ok = toolchain_status_store.install("node", {}, {})

        assertThat(ok).isTrue()
        assertThat(install_calls.get()).isEqualTo(0)
    }

    @Test
    fun `一个入口安装时两个状态流都显示安装中`() = runBlocking {
        val install_started = CompletableDeferred<Unit>()
        val release_install = CompletableDeferred<Unit>()
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        toolchain_status_store.probe_version = { _ -> null }
        toolchain_status_store.run_install = { _, _ ->
            install_calls.incrementAndGet()
            install_started.complete(Unit)
            release_install.await()
            true
        }
        val job = launch(Dispatchers.IO) { toolchain_status_store.install("node", {}, {}) }
        withTimeout(5000) { install_started.await() }

        assertThat(toolchain_status_store.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLING)
        plugin_toolchains_state.refresh()
        assertThat(plugin_toolchains_state.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLING)

        release_install.complete(Unit)
        job.join()
    }

    @Test
    fun `已安装缓存先于探测结果时直接作为状态来源`() = runBlocking {
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        plugin_toolchains_state.accept_installed(mapOf(toolchain_key(def_of("node")) to "22.1.0"))

        toolchain_status_store.publish_cached()

        val state = toolchain_status_store.states.value.single()
        assertThat(state.status).isEqualTo(ToolchainStatus.INSTALLED)
        assertThat(state.installed_version).isEqualTo("22.1.0")
    }

    @Test
    fun `首次探测完成前状态为未探测 完成后置位`() = runBlocking {
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        toolchain_status_store.reset_for_tests()
        assertThat(toolchain_status_store.probed.value).isFalse()

        versions["node"] = "22.1.0"
        toolchain_status_store.refresh_once()

        assertThat(toolchain_status_store.probed.value).isTrue()
    }

    @Test
    fun `缓存发布也算有可用状态`() = runBlocking {
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        toolchain_status_store.reset_for_tests()
        assertThat(toolchain_status_store.probed.value).isFalse()

        toolchain_status_store.publish_cached()

        assertThat(toolchain_status_store.probed.value).isTrue()
    }

    @Test
    fun `安装只探测一次而不重复探测`() = runBlocking {
        val probes = AtomicInteger(0)
        val node = toolchain_def(
            id = "node",
            owner = "test",
            name = "node",
            category = "development",
            description = "",
            version = null,
            path = emptyList(),
            env = emptyMap(),
            requires = emptyList(),
            detect = { probes.incrementAndGet(); null },
            install = { true },
            uninstall = null,
            install_recipe = null,
            uninstall_recipe = null
        )
        toolchain_contributions.set_provider { listOf(node) }
        toolchain_status_store.probe_version = null
        toolchain_status_store.run_install = previous_install
        toolchain_status_store.reset_for_tests()

        val ok = toolchain_status_store.install("node", {}, {})

        assertThat(ok).isTrue()
        assertThat(probes.get()).isEqualTo(1)
    }

    @Test
    fun `声明版本带 v 前缀时与探测到的版本视为同一版本`() = runBlocking {
        val gopls = toolchain_def(
            id = "gopls",
            owner = "test",
            name = "gopls",
            category = "languageServer",
            description = "",
            version = "v0.21.1",
            path = emptyList(),
            env = emptyMap(),
            requires = emptyList(),
            detect = { null },
            install = null,
            uninstall = null,
            install_recipe = null,
            uninstall_recipe = null
        )
        toolchain_contributions.set_provider { listOf(gopls) }
        versions["gopls"] = "0.21.1"
        toolchain_status_store.refresh_once()

        val ok = toolchain_status_store.install("gopls", {}, {})

        assertThat(ok).isTrue()
        assertThat(install_calls.get()).isEqualTo(0)
    }

    @Test
    fun `状态在安装期间同步给插件侧观察者而不需要手动刷新`() = runBlocking {
        val install_started = CompletableDeferred<Unit>()
        val release_install = CompletableDeferred<Unit>()
        toolchain_contributions.set_provider { listOf(def_of("node")) }
        toolchain_status_store.probe_version = { _ -> null }
        toolchain_status_store.run_install = { _, _ ->
            install_calls.incrementAndGet()
            install_started.complete(Unit)
            release_install.await()
            true
        }
        val job = launch(Dispatchers.IO) { toolchain_status_store.install("node", {}, {}) }
        withTimeout(5000) { install_started.await() }

        assertThat(plugin_toolchains_state.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLING)

        release_install.complete(Unit)
        job.join()
        assertThat(plugin_toolchains_state.states.value.single().status).isEqualTo(ToolchainStatus.NOT_INSTALLED)
    }
}
