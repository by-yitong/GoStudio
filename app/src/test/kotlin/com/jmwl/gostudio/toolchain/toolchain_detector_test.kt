package com.jmwl.gostudio.toolchain

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_detect_recipe
import com.jmwl.gostudio.toolchain.runtime.guest_process_runner
import com.jmwl.gostudio.toolchain.runtime.toolchain_environment_snapshot
import com.jmwl.gostudio.toolchain.runtime.toolchain_runtime_paths
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class toolchain_detector_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val previous_runner_provider = toolchain_detector.guest_runner_provider
    private val previous_base_path_provider = toolchain_detector.base_path_provider
    private val captured_paths = AtomicReference<String?>(null)

    @Before
    fun setUp() {
        toolchain_contributions.reset()
        toolchain_detector.paths_provider = { paths_of() }
        toolchain_detector.base_path_provider = { "/bin" }
        captured_paths.set(null)
    }

    @After
    fun tearDown() {
        toolchain_contributions.reset()
        toolchain_detector.guest_runner_provider = previous_runner_provider
        toolchain_detector.base_path_provider = previous_base_path_provider
    }

    private fun paths_of() = toolchain_runtime_paths(
        gostudio_dir = tmp.newFolder("gostudio"),
        home_dir = tmp.newFolder("home"),
        rootfs_dir = tmp.newFolder("rootfs"),
        proot_tmp_dir = tmp.newFolder("proot-tmp"),
        external_storage_dir = null,
        native_library_dir = tmp.root
    )

    private fun def_of(id: String, path: List<String>, version: String? = "22"): toolchain_def = toolchain_def(
        id = id,
        owner = "com.example.test",
        name = id,
        category = "development",
        description = "",
        version = version,
        path = path,
        env = emptyMap(),
        requires = emptyList(),
        detect = { null },
        install = null,
        uninstall = null,
        install_recipe = null,
        uninstall_recipe = null,
        detect_recipe = toolchain_detect_recipe.guest_command(listOf(id, "--version"), "([0-9.]+)")
    )

    @Test
    fun `guest_command 探测的 PATH 含全部已登记工具链的 path 而不依赖已安装缓存`() = runBlocking {
        toolchain_contributions.set_provider { listOf(def_of("zig", path = listOf("/opt/zig/bin"))) }
        toolchain_detector.guest_runner_provider = {
            guest_process_runner(
                paths = paths_of(),
                environment = { toolchain_environment_snapshot("/bin", linkedMapOf("PATH" to "/bin")) },
                process_factory = { _, host_environment ->
                    captured_paths.set(host_environment["PATH"])
                    ProcessBuilder("sh", "-c", "echo 0.10.0").start()
                }
            )
        }

        val version = toolchain_detector.installed_version(def_of("zig", path = listOf("/opt/zig/bin")))

        assertThat(version).isEqualTo("0.10.0")
        assertThat(captured_paths.get()).contains("/opt/zig/bin")
        assertThat(captured_paths.get()).contains("/bin")
    }

    @Test
    fun `探测 PATH 以登记顺序前置且不包含未登记路径`() {
        toolchain_contributions.set_provider {
            listOf(
                def_of("a", path = listOf("/a/bin")),
                def_of("b", path = listOf("/b/bin", "/b/bin2"))
            )
        }

        val detect_path = toolchain_detector.detect_path_of("/usr/bin:/bin")

        assertThat(detect_path).isEqualTo("/a/bin:/b/bin:/b/bin2:/usr/bin:/bin")
    }
}
