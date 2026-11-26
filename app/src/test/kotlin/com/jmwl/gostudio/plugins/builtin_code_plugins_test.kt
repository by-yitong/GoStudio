package com.jmwl.gostudio.plugins

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.plugins.host.builtin_code_plugins
import com.jmwl.gostudio.plugins.host.plugin_host
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 内置代码插件释放:首次释放、同版本跳过、升级覆盖(数据目录保留)、异常输入跳过。
 */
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
        reset_plugin_manager()
        plugin_host.reset()
    }

    @After
    fun tearDown() {
        plugin_host.reset()
        reset_plugin_manager()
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
        assertThat(plugin_manager.enabled_code_plugins().map { it.id }).containsExactly(builtin_id)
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
    fun `版本升高后覆盖安装且数据目录保留`() {
        release(builtin_id, "1.0.0")
        val data_file = File(File(data_dir, builtin_id), "storage.json")
        data_file.parentFile?.mkdirs()
        data_file.writeText("{}")

        release(builtin_id, "2.0.0")

        assertThat(plugin_manager.all().single().manifest.version).isEqualTo("2.0.0")
        assertThat(data_file.isFile).isTrue()
        assertThat(plugin_manager.all().single().enabled).isTrue()
    }

    @Test
    fun `用户手动停用后升级仍保证启用`() {
        release(builtin_id, "1.0.0")
        plugin_manager.set_enabled(builtin_id, false)
        assertThat(plugin_manager.all().single().enabled).isFalse()

        release(builtin_id, "2.0.0")

        assertThat(plugin_manager.all().single().enabled).isTrue()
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

    // ---------- 夹具与工具 ----------

    private fun release(id: String, version: String) {
        builtin_code_plugins.release_from(
            ContextWrapper(null),
            listOf(id to { ByteArrayInputStream(release_zip(id, version)) })
        )
    }

    private fun release_zip(id: String, version: String): ByteArray {
        val manifest = "{\"id\":\"$id\",\"name\":\"内置界面\",\"version\":\"$version\",\"category\":\"builtin\"," +
            "\"api\":${PluginApi.LEVEL},\"entry\":\"com.gostudio.builtin.ui.Plugin\"," +
            "\"commands\":[{\"id\":\"pack\",\"title\":\"打包\",\"icon\":\"Build\"}]}"
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("code.jar"))
            zip.write(code_jar_bytes())
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }

    private fun code_jar_bytes(): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("classes.dex"))
            zip.write(byteArrayOf(1, 2, 3, 4))
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }

    private fun reset_plugin_manager() {
        set_private_field("plugins_dir", plugins_dir)
        set_private_field("host_version_code", 999_999)
        set_private_field("disabled_ids", mutableSetOf<String>())
        set_private_field("enabled_ids", mutableSetOf<String>())
        set_private_field("plugins", emptyList<plugin_instance>())
        set_private_field("sources", HashMap<String, plugin_install_source>())
        set_private_field("broken_records", HashMap<String, plugin_broken_record>())
        plugin_manager.discover()
    }

    private fun set_private_field(name: String, value: Any?) {
        val field = plugin_manager::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.set(plugin_manager, value)
    }
}
