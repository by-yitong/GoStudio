package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.toolchain.toolchain_contributions
import com.jmwl.gostudio.toolchain.toolchain_installer
import com.jmwl.gostudio.toolchain.runtime.toolchain_runtime_paths
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_toolchains_service_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val previous_paths_provider = toolchain_installer.paths_provider
    private val previous_plugin_dir_of = toolchain_installer.plugin_dir_of

    @Before
    fun setUp() {
        toolchain_contributions.reset()
        toolchain_installer.paths_provider = {
            toolchain_runtime_paths(
                gostudio_dir = tmp.root,
                home_dir = tmp.root,
                rootfs_dir = tmp.root,
                proot_tmp_dir = tmp.root,
                external_storage_dir = null,
                native_library_dir = tmp.root
            )
        }
        toolchain_installer.plugin_dir_of = { null }
    }

    @After
    fun tearDown() {
        toolchain_contributions.reset()
        toolchain_status_store.reset_for_tests()
        toolchain_installer.paths_provider = previous_paths_provider
        toolchain_installer.plugin_dir_of = previous_plugin_dir_of
    }

    private fun def_of(
        install_calls: AtomicInteger,
        first_started: CompletableDeferred<Unit>? = null,
        release_first: CompletableDeferred<Unit>? = null
    ): toolchain_def = toolchain_def(
        id = "node",
        owner = "test",
        name = "Node.js",
        category = "development",
        description = "",
        version = "22",
        path = emptyList(),
        env = emptyMap(),
        requires = emptyList(),
        detect = { if (install_calls.get() > 0) "22" else null },
        install = { _ ->
            install_calls.incrementAndGet()
            first_started?.complete(Unit)
            release_first?.await()
            true
        },
        uninstall = null,
        install_recipe = null,
        uninstall_recipe = null
    )

    private fun service() = plugin_toolchains_service()

    @Test
    fun `同一个工具链的并发安装只执行一次安装`() = runBlocking {
        val install_calls = AtomicInteger(0)
        val first_started = CompletableDeferred<Unit>()
        val release_first = CompletableDeferred<Unit>()
        toolchain_contributions.set_provider { listOf(def_of(install_calls, first_started, release_first)) }
        val first_result = CompletableDeferred<Boolean>()
        val second_result = CompletableDeferred<Boolean>()
        val first = launch(Dispatchers.IO) {
            first_result.complete(service().ensureInstalled("node"))
        }
        withTimeout(5000) { first_started.await() }
        plugin_toolchains_state.refresh()
        assertThat(plugin_toolchains_state.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLING)
        val second = launch(Dispatchers.IO) {
            second_result.complete(service().ensureInstalled("node"))
        }
        release_first.complete(Unit)
        first.join()
        second.join()
        assertThat(first_result.await()).isTrue()
        assertThat(second_result.await()).isTrue()
        assertThat(install_calls.get()).isEqualTo(1)
        assertThat(plugin_toolchains_state.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLED)
        assertThat(plugin_toolchains_state.states.value.single().installedVersion).isEqualTo("22")
    }

    @Test
    fun `没有前台界面时静默安装并返回真实结果`() = runBlocking {
        val install_calls = AtomicInteger(0)
        toolchain_contributions.set_provider { listOf(def_of(install_calls)) }
        val ok = service().ensureInstalled("node")
        assertThat(ok).isTrue()
        assertThat(install_calls.get()).isEqualTo(1)
        assertThat(plugin_toolchains_state.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLED)
    }

    @Test
    fun `清单里没有的工具链返回 false`() = runBlocking {
        toolchain_contributions.set_provider { emptyList() }
        assertThat(service().ensureInstalled("missing")).isFalse()
    }

    @Test
    fun `插件入口先开始安装时工具页入口排队且不重复安装`() = runBlocking {
        val install_calls = AtomicInteger(0)
        val first_started = CompletableDeferred<Unit>()
        val release_first = CompletableDeferred<Unit>()
        toolchain_contributions.set_provider { listOf(def_of(install_calls, first_started, release_first)) }
        val plugin_result = CompletableDeferred<Boolean>()
        val tool_page_result = CompletableDeferred<Boolean>()
        val first = launch(Dispatchers.IO) { plugin_result.complete(service().ensureInstalled("node")) }
        withTimeout(5000) { first_started.await() }
        val second = launch(Dispatchers.IO) {
            tool_page_result.complete(toolchain_status_store.install("node", {}, {}))
        }
        release_first.complete(Unit)
        first.join()
        second.join()

        assertThat(plugin_result.await()).isTrue()
        assertThat(tool_page_result.await()).isTrue()
        assertThat(install_calls.get()).isEqualTo(1)
        plugin_toolchains_state.refresh()
        assertThat(plugin_toolchains_state.states.value.single().status).isEqualTo(ToolchainStatus.INSTALLED)
    }
}
