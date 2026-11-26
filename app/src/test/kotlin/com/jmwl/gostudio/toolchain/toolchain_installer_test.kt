package com.jmwl.gostudio.toolchain

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_log
import com.jmwl.gostudio.pluginruntime.toolchain_recipe
import com.jmwl.gostudio.toolchain.runtime.toolchain_runtime_paths
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class toolchain_installer_test {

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
        toolchain_installer.paths_provider = { paths_of() }
        toolchain_installer.plugin_dir_of = { null }
    }

    private fun paths_of() = toolchain_runtime_paths(
        gostudio_dir = gostudio_dir,
        home_dir = home_dir,
        rootfs_dir = rootfs_dir,
        proot_tmp_dir = proot_tmp_dir,
        external_storage_dir = null,
        native_library_dir = tmp.root
    )

    private fun log_of(lines: MutableList<String>): toolchain_log = object : toolchain_log {
        override fun log(line: String) {
            lines.add(line)
        }

        override fun progress(percent: Int) {}
    }

    private fun sha256_of_file(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(file.readBytes())
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun archive_def(id: String, requires: List<String>, asset: String, target: String, sha256: String): toolchain_def =
        toolchain_def(
            id = id,
            owner = "com.example.test",
            name = id,
            category = "development",
            description = "",
            version = "1.0",
            path = emptyList(),
            env = emptyMap(),
            requires = requires,
            detect = { null },
            install = null,
            uninstall = null,
            install_recipe = toolchain_recipe.archive(
                url = null,
                mirrors = emptyList(),
                asset = asset,
                sha256 = sha256,
                strip_components = 0,
                target = target
            ),
            uninstall_recipe = null
        )

    @Test
    fun `前置工具链互相依赖时安装失败并写循环依赖日志`() = runBlocking {
        val plugin_dir = tmp.newFolder("plugin")
        val asset_a = File(plugin_dir, "a.tar.gz").apply { writeText("aaa") }
        val asset_b = File(plugin_dir, "b.tar.gz").apply { writeText("bbb") }
        toolchain_installer.plugin_dir_of = { plugin_dir }
        val def_a = archive_def("a", requires = listOf("b"), asset = "a.tar.gz", target = "/opt/toolchain-a", sha256 = sha256_of_file(asset_a))
        val def_b = archive_def("b", requires = listOf("a"), asset = "b.tar.gz", target = "/opt/toolchain-b", sha256 = sha256_of_file(asset_b))
        toolchain_contributions.set_provider { listOf(def_a, def_b) }
        val log_lines = mutableListOf<String>()

        val ok = toolchain_installer.install(def_a, log_of(log_lines))

        assertThat(ok).isFalse()
        assertThat(log_lines.any { it.contains("循环依赖") }).isTrue()
        assertThat(log_lines.none { it.contains("执行出错") }).isTrue()
    }

    @Test
    fun `delete 卸载目标等于根目录时拒绝执行`() = runBlocking {
        val def = toolchain_def(
            id = "bad",
            owner = "com.example.test",
            name = "bad",
            category = "development",
            description = "",
            version = "1.0",
            path = emptyList(),
            env = emptyMap(),
            requires = emptyList(),
            detect = { null },
            install = null,
            uninstall = null,
            install_recipe = null,
            uninstall_recipe = toolchain_recipe.delete(target = "/home")
        )
        val log_lines = mutableListOf<String>()

        val ok = toolchain_installer.uninstall(def, log_of(log_lines))

        assertThat(ok).isFalse()
        assertThat(log_lines.joinToString("\n")).contains("不得等于或包含根目录")
    }

    @Test
    fun `delete 卸载删除目标目录`() = runBlocking {
        File(gostudio_dir, "tools/hello").mkdirs()
        File(gostudio_dir, "tools/hello/bin").mkdirs()
        File(gostudio_dir, "tools/hello/bin/hello").writeText("binary")
        val def = toolchain_def(
            id = "hello",
            owner = "com.example.test",
            name = "hello",
            category = "development",
            description = "",
            version = "1.0",
            path = emptyList(),
            env = emptyMap(),
            requires = emptyList(),
            detect = { null },
            install = null,
            uninstall = null,
            install_recipe = null,
            uninstall_recipe = toolchain_recipe.delete(target = "/home/gostudio/tools/hello")
        )
        val log_lines = mutableListOf<String>()

        val ok = toolchain_installer.uninstall(def, log_of(log_lines))

        assertThat(ok).isTrue()
        assertThat(File(gostudio_dir, "tools/hello").exists()).isFalse()
        assertThat(log_lines.joinToString("\n")).contains("已删除 /home/gostudio/tools/hello")
    }
}
