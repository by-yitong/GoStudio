package com.jmwl.gostudio.toolchain

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_detect_recipe
import com.jmwl.gostudio.toolchain.runtime.toolchain_runtime_paths
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class toolchain_environment_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var gostudio_dir: File
    private lateinit var home_dir: File
    private lateinit var rootfs_dir: File
    private lateinit var proot_tmp_dir: File

    @Before
    fun setUp() {
        gostudio_dir = tmp.newFolder("gostudio")
        home_dir = tmp.newFolder("home")
        rootfs_dir = tmp.newFolder("rootfs")
        proot_tmp_dir = tmp.newFolder("proot-tmp")
        toolchain_contributions.reset()
        toolchain_detector.paths_provider = { paths_of() }
        toolchain_installer.paths_provider = { paths_of() }
    }

    private fun paths_of() = toolchain_runtime_paths(
        gostudio_dir = gostudio_dir,
        home_dir = home_dir,
        rootfs_dir = rootfs_dir,
        proot_tmp_dir = proot_tmp_dir,
        external_storage_dir = null,
        native_library_dir = tmp.root
    )

    private fun def_of(
        id: String,
        owner: String = "com.example.test",
        version: String? = "1.0",
        path: List<String> = emptyList(),
        env: Map<String, String> = emptyMap(),
        detect_recipe: toolchain_detect_recipe? = null
    ): toolchain_def = toolchain_def(
        id = id,
        owner = owner,
        name = id,
        category = "development",
        description = "",
        version = version,
        path = path,
        env = env,
        requires = emptyList(),
        detect = { null },
        install = null,
        uninstall = null,
        install_recipe = null,
        uninstall_recipe = null,
        detect_recipe = detect_recipe
    )

    private val manual_go = go_toolchain_info(
        version = "",
        go_proot_dir = "/usr/local/go",
        go_bin_proot_dir = "/usr/local/go/bin",
        gopls_proot_path = "/usr/local/go/bin/gopls"
    )

    @Test
    fun `base_environment 手动安装与改造前逐项相同`() {
        val goproxy = goproxy_store.current()
        assertThat(toolchain_manager.base_environment(manual_go)).isEqualTo(
            linkedMapOf(
                "GOSTUDIO_HOME" to "/home/gostudio",
                "GOROOT" to "/usr/local/go",
                "GOPATH" to "/home/go",
                "GOBIN" to "/home/go/bin",
                "GOPROXY" to goproxy,
                "GOSUMDB" to goproxy_store.sumdb_for(goproxy),
                "GOTOOLCHAIN" to "local",
                "CGO_ENABLED" to "0",
                "PATH" to "/usr/local/go/bin:/home/go/bin:/home/.local/bin:/usr/local/sbin:/usr/local/bin:/bin:/usr/bin:/sbin:/usr/sbin"
            )
        )
    }

    @Test
    fun `base_environment apt 安装与未安装时 PATH 与 GOROOT 匹配`() {
        val apt_go = manual_go.copy(go_proot_dir = "/usr/lib/go", go_bin_proot_dir = "/usr/lib/go/bin")
        val apt_env = toolchain_manager.base_environment(apt_go)
        assertThat(apt_env["GOROOT"]).isEqualTo("/usr/lib/go")
        assertThat(apt_env["PATH"]).startsWith("/usr/lib/go/bin:/home/go/bin")

        val none_env = toolchain_manager.base_environment(null)
        assertThat(none_env["GOROOT"]).isEqualTo("/usr/local/go")
        assertThat(none_env["PATH"]).isEqualTo(
            "/home/go/bin:/usr/local/go/bin:/home/.local/bin:/usr/local/sbin:/usr/local/bin:/bin:/usr/bin:/sbin:/usr/sbin"
        )
    }

    @Test
    fun `guest 目标路径按三种前缀换算到宿主目录`() {
        assertThat(guest_path_to_host_path("/home/gostudio/tools/node", gostudio_dir, home_dir, rootfs_dir))
            .isEqualTo(File(gostudio_dir, "tools/node"))
        assertThat(guest_path_to_host_path("/home/gostudio", gostudio_dir, home_dir, rootfs_dir))
            .isEqualTo(gostudio_dir)
        assertThat(guest_path_to_host_path("/home/go/bin", gostudio_dir, home_dir, rootfs_dir))
            .isEqualTo(File(home_dir, "go/bin"))
        assertThat(guest_path_to_host_path("/home", gostudio_dir, home_dir, rootfs_dir))
            .isEqualTo(home_dir)
        assertThat(guest_path_to_host_path("/opt/node", gostudio_dir, home_dir, rootfs_dir))
            .isEqualTo(File(rootfs_dir, "opt/node"))
    }

    @Test
    fun `guest 路径先规范化再换算`() {
        assertThat(normalize_guest_path("/home/gostudio/../..")).isEqualTo("/")
        assertThat(normalize_guest_path("/opt/./node")).isEqualTo("/opt/node")
        assertThat(normalize_guest_path("/usr//local///bin/")).isEqualTo("/usr/local/bin")
        assertThat(guest_path_to_host_path("/opt/../opt/node", gostudio_dir, home_dir, rootfs_dir))
            .isEqualTo(File(rootfs_dir, "opt/node"))
    }

    @Test
    fun `删除护栏拒绝等于或包含三个根目录的目标`() {
        assertThrows(IOException::class.java) {
            safe_host_dir_of("/", gostudio_dir, home_dir, rootfs_dir)
        }
        assertThrows(IOException::class.java) {
            safe_host_dir_of("/home", gostudio_dir, home_dir, rootfs_dir)
        }
        assertThrows(IOException::class.java) {
            safe_host_dir_of("/home/gostudio", gostudio_dir, home_dir, rootfs_dir)
        }
        assertThrows(IOException::class.java) {
            safe_host_dir_of("/home/gostudio/../..", gostudio_dir, home_dir, rootfs_dir)
        }
        assertThrows(IOException::class.java) {
            safe_host_dir_of("/opt/../../..", gostudio_dir, home_dir, rootfs_dir)
        }
    }

    @Test
    fun `删除护栏放行正常子目录并返回规范路径`() {
        assertThat(safe_host_dir_of("/opt/node", gostudio_dir, home_dir, rootfs_dir))
            .isEqualTo(File(rootfs_dir, "opt/node").canonicalFile)
        assertThat(safe_host_dir_of("/home/gostudio/tools/x/", gostudio_dir, home_dir, rootfs_dir))
            .isEqualTo(File(gostudio_dir, "tools/x").canonicalFile)
    }

    @Test
    fun `删除护栏拒绝 gostudio 下的用户数据目录本身`() {
        for (name in protected_dirs_under_gostudio) {
            assertThrows(IOException::class.java) {
                safe_host_dir_of("/home/gostudio/$name", gostudio_dir, home_dir, rootfs_dir)
            }
        }
        assertThat(safe_host_dir_of("/home/gostudio/projects/demo/app", gostudio_dir, home_dir, rootfs_dir))
            .isEqualTo(File(gostudio_dir, "projects/demo/app").canonicalFile)
    }

    @Test
    fun `refresh 之前 installed 为空且 snapshot 等于基础环境`() {
        toolchain_contributions.set_provider { listOf(def_of("node", path = listOf("/node/bin"))) }

        assertThat(toolchain_contributions.installed()).isEmpty()

        val base = toolchain_manager.base_environment(null)
        val snapshot = toolchain_environment.snapshot(base)
        assertThat(snapshot.env).isEqualTo(base)
        assertThat(snapshot.path).isEqualTo(base["PATH"])
    }

    @Test
    fun `refresh 按 guest_file 配方重算已安装缓存`() = runBlocking<Unit> {
        File(gostudio_dir, "tools/node/bin").mkdirs()
        File(gostudio_dir, "tools/node/bin/node").writeText("binary")
        toolchain_contributions.set_provider {
            listOf(
                def_of("node", detect_recipe = toolchain_detect_recipe.guest_file("/home/gostudio/tools/node/bin/node")),
                def_of("deno", detect_recipe = toolchain_detect_recipe.guest_file("/home/gostudio/tools/deno/bin/deno"))
            )
        }

        toolchain_environment.refresh()

        assertThat(toolchain_contributions.installed().map { it.id }).containsExactly("node")
    }

    @Test
    fun `guest_file 命中但清单没写 version 时判为已安装且版本为空串`() = runBlocking {
        File(gostudio_dir, "tools/deno/bin").mkdirs()
        File(gostudio_dir, "tools/deno/bin/deno").writeText("binary")
        val def = def_of(
            "deno",
            version = null,
            detect_recipe = toolchain_detect_recipe.guest_file("/home/gostudio/tools/deno/bin/deno")
        )

        assertThat(toolchain_detector.installed_version(def)).isEmpty()
    }

    @Test
    fun `多个已安装工具链的 path 全部前置且顺序稳定`() {
        toolchain_contributions.set_provider {
            listOf(
                def_of("a", path = listOf("/a/bin", "/usr/bin")),
                def_of("b", path = listOf("/b/bin", "/b/bin2")),
                def_of("c", path = listOf("/c/bin"))
            )
        }
        toolchain_contributions.update_installed(
            mapOf(
                toolchain_key(def_of("a")) to "1",
                toolchain_key(def_of("b")) to "1"
            )
        )

        val snapshot = toolchain_environment.snapshot(linkedMapOf("PATH" to "/usr/bin:/bin"))

        assertThat(snapshot.path).isEqualTo("/a/bin:/usr/bin:/b/bin:/b/bin2:/bin")
    }

    @Test
    fun `env 合并时后面的工具链覆盖同名键`() {
        toolchain_contributions.set_provider {
            listOf(
                def_of("a", env = linkedMapOf("SHARED" to "va", "ONLY_A" to "1")),
                def_of("b", env = linkedMapOf("SHARED" to "vb"))
            )
        }
        toolchain_contributions.update_installed(
            mapOf(
                toolchain_key(def_of("a")) to "1",
                toolchain_key(def_of("b")) to "1"
            )
        )

        val snapshot = toolchain_environment.snapshot(
            linkedMapOf("PATH" to "/bin", "SHARED" to "base", "BASE_ONLY" to "x")
        )

        assertThat(snapshot.env)
            .containsExactly("PATH", "/bin", "SHARED", "vb", "BASE_ONLY", "x", "ONLY_A", "1")
            .inOrder()
        assertThat(snapshot.env["PATH"]).isEqualTo(snapshot.path)
    }

    @Test
    fun `未在已安装缓存里的工具链不贡献`() {
        toolchain_contributions.set_provider {
            listOf(
                def_of("installed", path = listOf("/yes/bin"), env = mapOf("YES" to "1")),
                def_of("missing", path = listOf("/no/bin"), env = mapOf("NO" to "1"))
            )
        }
        toolchain_contributions.update_installed(mapOf(toolchain_key(def_of("installed")) to "1"))

        val snapshot = toolchain_environment.snapshot(linkedMapOf("PATH" to "/bin"))

        assertThat(snapshot.path).isEqualTo("/yes/bin:/bin")
        assertThat(snapshot.env).doesNotContainKey("NO")
        assertThat(snapshot.env).containsEntry("YES", "1")
    }

    @Test
    fun `没有已安装工具链时合并结果与基础环境逐项相同`() {
        toolchain_contributions.set_provider { listOf(def_of("node", path = listOf("/node/bin"))) }

        val base = toolchain_manager.base_environment(manual_go)

        assertThat(toolchain_environment.apply_to(base)).isEqualTo(base)
    }

    @Test
    fun `并发 refresh 不让先开始的结果覆盖后开始的结果`() = runBlocking<Unit> {
        val probe_started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val release_probe = kotlinx.coroutines.CompletableDeferred<Unit>()
        val calls = java.util.concurrent.atomic.AtomicInteger(0)
        val gating_def = def_of("node").copy(detect = {
            if (calls.incrementAndGet() == 1) {
                probe_started.complete(Unit)
                kotlinx.coroutines.runBlocking { release_probe.await() }
                null
            } else {
                "1.0"
            }
        })
        toolchain_contributions.set_provider { listOf(gating_def) }

        kotlinx.coroutines.coroutineScope {
            val first = launch(kotlinx.coroutines.Dispatchers.IO) { toolchain_environment.refresh() }
            probe_started.await()
            val second = launch(kotlinx.coroutines.Dispatchers.IO) { toolchain_environment.refresh() }
            release_probe.complete(Unit)
            first.join()
            second.join()
        }

        assertThat(toolchain_contributions.installed().map { it.id }).containsExactly("node")
    }
}
