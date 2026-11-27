package com.jmwl.gostudio.plugins

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.pluginruntime.plugin_status
import com.jmwl.gostudio.plugins.host.builtin_code_plugins
import com.jmwl.gostudio.plugins.host.plugin_host
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class builtin_code_plugins_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val builtin_id = "com.gostudio.builtin.ui"
    private lateinit var plugins_dir: File
    private lateinit var data_dir: File

    @Before
    fun setUp() {
        plugins_dir = tmp.newFolder("plugins")
        data_dir = tmp.newFolder("data")
        reset_plugin_manager(plugins_dir)
        plugin_host.reset()
        builtin_code_plugins.staging_dir = tmp.newFolder("staging")
    }

    @After
    fun tearDown() {
        builtin_code_plugins.staging_dir = null
        plugin_host.reset()
        reset_plugin_manager(plugins_dir)
    }

    @Test
    fun `首次释放后目录存在且启用且来源为内置`() {
        release(builtin_id, "1.0.0")

        val dir = File(plugins_dir, builtin_id)
        assertThat(dir.isDirectory).isTrue()
        assertThat(File(dir, "manifest.json").isFile).isTrue()
        assertThat(File(dir, "code.jar").isFile).isTrue()
        val installed = plugin_manager.all().single()
        assertThat(installed.id).isEqualTo(builtin_id)
        assertThat(installed.enabled).isTrue()
        assertThat(installed.manifest.version).isEqualTo("1.0.0")
        assertThat(plugin_manager.source_of(builtin_id)).isEqualTo(plugin_install_source.BUILTIN)
        assertThat(plugin_manager.released_record_of(builtin_id))
            .isEqualTo(record_of(builtin_id, "1.0.0", 999_999))
        assertThat(plugin_manager.enabled_code_plugins().map { it.id }).containsExactly(builtin_id)
    }

    @Test
    fun `带 zip 后缀的资产文件名能正常释放`() {
        builtin_code_plugins.release_from(
            ContextWrapper(null),
            listOf("$builtin_id.zip" to { ByteArrayInputStream(release_zip(builtin_id, "1.0.0")) })
        )

        val installed = plugin_manager.all().single()
        assertThat(installed.id).isEqualTo(builtin_id)
        assertThat(installed.enabled).isTrue()
        assertThat(installed.manifest.version).isEqualTo("1.0.0")
        assertThat(plugin_manager.released_record_of(builtin_id))
            .isEqualTo(record_of(builtin_id, "1.0.0", 999_999))
    }

    @Test
    fun `init 收尾块在注入的执行器线程上执行`() {
        val dispatcher = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "release-test") }
            .asCoroutineDispatcher()
        val thread_name = java.util.concurrent.atomic.AtomicReference<String?>(null)
        try {
            plugin_host.release_dispatcher = dispatcher
            plugin_host.init_tail_probe = { thread_name.set(Thread.currentThread().name) }
            plugin_host.install_runtime(plugins_dir, data_dir, tmp.newFolder("cache"), ContextWrapper(null))

            await_until { thread_name.get()?.startsWith("release-test") == true }
        } finally {
            dispatcher.close()
        }
        assertThat(thread_name.get()).isNotEqualTo(Thread.currentThread().name)
    }

    @Test
    fun `装好运行时后释放 等异步任务结束状态为 READY 且贡献在`() {
        plugin_host.install_runtime(plugins_dir, data_dir, tmp.newFolder("cache"), ContextWrapper(null))
        release(builtin_id, "1.0.0")

        runBlocking { plugin_host.join_teardowns() }

        await_until { plugin_host.runtime.registry.commands.value.map { it.key } == listOf("$builtin_id/pack") }
        await_until { plugin_host.status_of(builtin_id) == plugin_status.READY }
        assertThat(plugin_host.runtime.registry.commands.value.map { it.key })
            .containsExactly("$builtin_id/pack")
        assertThat(plugin_manager.all().single().enabled).isTrue()
    }

    @Test
    fun `同版本不重复释放`() {
        release(builtin_id, "1.0.0")
        val dir = File(plugins_dir, builtin_id)
        val sentinel = File(dir, "sentinel.txt")
        sentinel.writeText("keep")

        release(builtin_id, "1.0.0")

        assertThat(sentinel.isFile).isTrue()
        assertThat(plugin_manager.all().single().manifest.version).isEqualTo("1.0.0")
    }

    @Test
    fun `同版本同摘要同宿主版本启动时不再重复安装`() {
        release(builtin_id, "1.0.0")
        val sentinel = File(File(plugins_dir, builtin_id), "sentinel.txt")
        sentinel.writeText("keep")
        val generation_before = plugin_manager.generation
        var opens = 0

        builtin_code_plugins.release_from(
            ContextWrapper(null),
            listOf(builtin_id to { opens += 1; ByteArrayInputStream(release_zip(builtin_id, "1.0.0")) })
        )

        assertThat(opens).isEqualTo(1)
        assertThat(sentinel.isFile).isTrue()
        assertThat(plugin_manager.all().single().manifest.version).isEqualTo("1.0.0")
        assertThat(plugin_manager.generation).isEqualTo(generation_before)
    }

    @Test
    fun `版本升高后覆盖安装且数据目录保留`() {
        release(builtin_id, "1.0.0")
        val data_file = File(File(data_dir, builtin_id), "storage.json")
        data_file.parentFile?.mkdirs()
        data_file.writeText("{}")
        set_plugin_manager_field("host_version_code", 1_000_000)

        release(builtin_id, "2.0.0")

        assertThat(plugin_manager.all().single().manifest.version).isEqualTo("2.0.0")
        assertThat(data_file.isFile).isTrue()
        assertThat(plugin_manager.all().single().enabled).isTrue()
        assertThat(plugin_manager.released_record_of(builtin_id))
            .isEqualTo(record_of(builtin_id, "2.0.0", 1_000_000))
    }

    @Test
    fun `内置版本低于已安装版本时不覆盖`() {
        release(builtin_id, "2.0.0")
        val sentinel = File(File(plugins_dir, builtin_id), "sentinel.txt")
        sentinel.writeText("keep")
        val record_before = plugin_manager.released_record_of(builtin_id)

        release(builtin_id, "1.0.0")

        assertThat(plugin_manager.all().single().manifest.version).isEqualTo("2.0.0")
        assertThat(sentinel.isFile).isTrue()
        assertThat(plugin_manager.released_record_of(builtin_id)).isEqualTo(record_before)
    }

    @Test
    fun `版本不变但 zip 内容变了时重新释放`() {
        release(builtin_id, "1.0.0")
        val sentinel = File(File(plugins_dir, builtin_id), "sentinel.txt")
        sentinel.writeText("keep")

        val changed = release_zip(builtin_id, "1.0.0", code_bytes = listOf(9, 9, 9))
        builtin_code_plugins.release_from(
            ContextWrapper(null),
            listOf(builtin_id to { ByteArrayInputStream(changed) })
        )

        assertThat(sentinel.isFile).isFalse()
        assertThat(plugin_manager.all().single().manifest.version).isEqualTo("1.0.0")
        assertThat(plugin_manager.released_record_of(builtin_id)?.digest)
            .isEqualTo(builtin_code_plugins.zip_digest(changed))
    }

    @Test
    fun `zip 损坏时跳过且不安装`() {
        builtin_code_plugins.release_from(
            ContextWrapper(null),
            listOf(builtin_id to { ByteArrayInputStream("这不是一个 zip".toByteArray()) })
        )
        assertThat(plugin_manager.all()).isEmpty()
        assertThat(plugin_manager.released_record_of(builtin_id)).isNull()
    }

    @Test
    fun `用户手动停用后升级保持停用`() {
        release(builtin_id, "1.0.0")
        plugin_manager.set_enabled(builtin_id, false)
        assertThat(plugin_manager.all().single().enabled).isFalse()
        set_plugin_manager_field("host_version_code", 1_000_000)

        release(builtin_id, "2.0.0")

        assertThat(plugin_manager.all().single().manifest.version).isEqualTo("2.0.0")
        assertThat(plugin_manager.all().single().enabled).isFalse()
        assertThat(plugin_manager.released_record_of(builtin_id))
            .isEqualTo(record_of(builtin_id, "2.0.0", 1_000_000))
    }

    @Test
    fun `zip 摘要变化触发的重装也保持停用`() {
        release(builtin_id, "1.0.0")
        plugin_manager.set_enabled(builtin_id, false)

        val changed = release_zip(builtin_id, "1.0.0", code_bytes = listOf(7, 7, 7))
        builtin_code_plugins.release_from(
            ContextWrapper(null),
            listOf(builtin_id to { ByteArrayInputStream(changed) })
        )

        assertThat(plugin_manager.all().single().enabled).isFalse()
        assertThat(plugin_manager.released_record_of(builtin_id)?.digest)
            .isEqualTo(builtin_code_plugins.zip_digest(changed))
    }

    @Test
    fun `停用后重新启用仍然可用`() {
        release(builtin_id, "1.0.0")
        plugin_manager.set_enabled(builtin_id, false)
        assertThat(plugin_manager.all().single().enabled).isFalse()

        plugin_manager.set_enabled(builtin_id, true)

        assertThat(plugin_manager.all().single().enabled).isTrue()
        assertThat(plugin_manager.source_of(builtin_id)).isEqualTo(plugin_install_source.BUILTIN)
    }

    @Test
    fun `assets 目录不存在时安全空转`() {
        builtin_code_plugins.release(ContextWrapper(null))
        assertThat(plugin_manager.all()).isEmpty()
    }

    @Test
    fun `文件名与 manifest id 不一致时跳过`() {
        builtin_code_plugins.release_from(
            ContextWrapper(null),
            listOf(builtin_id to { ByteArrayInputStream(release_zip("com.other.id", "1.0.0")) })
        )
        assertThat(plugin_manager.all()).isEmpty()
    }

    @Test
    fun `版本比较按点分数字逐段比较`() {
        assertThat(builtin_code_plugins.compare_versions("1.0.0", "1.0.0")).isEqualTo(0)
        assertThat(builtin_code_plugins.compare_versions("2.0.0", "1.9.9")).isGreaterThan(0)
        assertThat(builtin_code_plugins.compare_versions("1.0.10", "1.0.9")).isGreaterThan(0)
        assertThat(builtin_code_plugins.compare_versions("1.0", "1.0.0")).isEqualTo(0)
        assertThat(builtin_code_plugins.compare_versions("1.0.a", "1.0.2")).isGreaterThan(0)
    }

    private fun release(id: String, version: String) {
        builtin_code_plugins.release_from(
            ContextWrapper(null),
            listOf(id to { ByteArrayInputStream(release_zip(id, version)) })
        )
    }

    private fun record_of(id: String, version: String, host_version: Int): plugin_released_record =
        plugin_released_record(version, host_version, builtin_code_plugins.zip_digest(release_zip(id, version)))

    private fun release_zip(id: String, version: String, code_bytes: List<Byte> = listOf(1, 2, 3, 4)): ByteArray {
        val manifest = "{\"id\":\"$id\",\"name\":\"内置界面\",\"version\":\"$version\",\"category\":\"builtin\"," +
            "\"api\":${PluginApi.LEVEL},\"entry\":\"com.gostudio.builtin.ui.Plugin\"," +
            "\"commands\":[{\"id\":\"pack\",\"title\":\"打包\",\"icon\":\"Build\"}]}"
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json").apply { time = 0 })
            zip.write(manifest.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("code.jar").apply { time = 0 })
            zip.write(dex_jar_bytes(code_bytes))
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }
}
