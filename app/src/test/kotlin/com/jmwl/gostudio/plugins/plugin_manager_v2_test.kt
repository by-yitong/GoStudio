package com.jmwl.gostudio.plugins

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.pluginapi.TaskSpec
import com.jmwl.gostudio.pluginruntime.plugin_status
import com.jmwl.gostudio.plugins.host.editor_task_store
import com.jmwl.gostudio.plugins.host.host_test_code_loader
import com.jmwl.gostudio.plugins.host.host_test_entry_class
import com.jmwl.gostudio.plugins.host.plugin_host
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 插件管理器 v2:安装期校验、来源与出错记录(state.json)、
 * 启用/停用/卸载与运行时的联动、工具链 id 去重。
 */
class plugin_manager_v2_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var plugins_dir: File
    private lateinit var data_dir: File

    @Before
    fun setUp() {
        plugins_dir = tmp.newFolder("plugins")
        data_dir = tmp.newFolder("data")
        reset_plugin_manager()
        plugin_host.reset()
        plugin_host.code_loader_factory = { host_test_code_loader() }
        plugin_host.install_runtime(plugins_dir, data_dir, tmp.newFolder("cache"), ContextWrapper(null))
    }

    @After
    fun tearDown() {
        plugin_host.reset()
        editor_task_store.stop_timeout_millis = 10_000
        editor_task_store.stop_launcher = editor_task_store.default_stop_launcher
        reset_plugin_manager()
    }

    // ---------- 安装期校验 ----------

    @Test
    fun `install_reject_reasons 合法代码插件返回空`() {
        val dir = staged_plugin(fixture_manifest(menu_command = "hello"), with_code_jar = true)
        val reasons = plugin_manager.install_reject_reasons(File(dir, "manifest.json").readText(), dir)
        assertThat(reasons).isEmpty()
    }

    @Test
    fun `install_reject_reasons 缺少 code_jar 返回一条原因`() {
        val dir = staged_plugin(fixture_manifest(), with_code_jar = false)
        val reasons = plugin_manager.install_reject_reasons(File(dir, "manifest.json").readText(), dir)
        assertThat(reasons).hasSize(1)
        assertThat(reasons.single()).contains("code.jar")
    }

    @Test
    fun `install_reject_reasons api 过高返回一条原因`() {
        val dir = staged_plugin(fixture_manifest(api = PluginApi.LEVEL + 1), with_code_jar = true)
        val reasons = plugin_manager.install_reject_reasons(File(dir, "manifest.json").readText(), dir)
        assertThat(reasons).hasSize(1)
        assertThat(reasons.single()).contains("接口等级")
    }

    @Test
    fun `install_reject_reasons 引用不存在的命令返回一条原因`() {
        val dir = staged_plugin(fixture_manifest(menu_command = "ghost"), with_code_jar = true)
        val reasons = plugin_manager.install_reject_reasons(File(dir, "manifest.json").readText(), dir)
        assertThat(reasons).hasSize(1)
        assertThat(reasons.single()).contains("ghost")
    }

    @Test
    fun `install_reject_reasons 老数据包清单返回空`() {
        val dir = staged_plugin(
            """{"id": "com.example.data", "name": "数据包", "version": "1.0.0", "category": "builtin"}""",
            with_code_jar = false
        )
        val reasons = plugin_manager.install_reject_reasons(File(dir, "manifest.json").readText(), dir)
        assertThat(reasons).isEmpty()
    }

    @Test
    fun `install 安装代码插件并记录来源与默认停用`() {
        val result = plugin_manager.install(ContextWrapper(null), ByteArrayInputStream(plugin_zip(fixture_manifest())))

        assertThat(result.isSuccess).isTrue()
        val installed = plugin_manager.all().single()
        assertThat(installed.id).isEqualTo(fixture_id)
        assertThat(installed.enabled).isFalse()
        assertThat(plugin_manager.source_of(fixture_id)).isEqualTo(plugin_install_source.LOCAL)
        assertThat(plugin_manager.enabled_code_plugins()).isEmpty()
    }

    @Test
    fun `install 拒绝缺少 code_jar 的代码插件且不落盘`() {
        val zip = plugin_zip(fixture_manifest(), with_code_jar = false)

        val result = plugin_manager.install(ContextWrapper(null), ByteArrayInputStream(zip))

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message).contains("code.jar")
        assertThat(plugin_manager.all()).isEmpty()
    }

    // ---------- 来源与出错记录 ----------

    @Test
    fun `record_broken 后能读回 clear_broken 清除并落盘`() {
        install_fixture_plugin()
        plugin_manager.discover()

        plugin_manager.record_broken(fixture_id, "onLoad 炸了")
        val record = plugin_manager.broken_of(fixture_id)
        assertThat(record).isNotNull()
        assertThat(record!!.reason).isEqualTo("onLoad 炸了")
        assertThat(record.version).isEqualTo("1.0.0")
        assertThat(record.at).isGreaterThan(0)

        reload_state()
        assertThat(plugin_manager.broken_of(fixture_id)!!.reason).isEqualTo("onLoad 炸了")

        plugin_manager.clear_broken(fixture_id)
        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
        reload_state()
        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
    }

    @Test
    fun `state_json 损坏时按空处理`() {
        install_fixture_plugin()
        plugin_manager.discover()
        plugin_manager.set_source(fixture_id, plugin_install_source.MARKET)
        plugin_manager.record_broken(fixture_id, "x")
        File(plugins_dir, "state.json").writeText("{ 这不是 JSON")

        reload_state()

        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
        assertThat(plugin_manager.source_of(fixture_id)).isEqualTo(plugin_install_source.LOCAL)
    }

    @Test
    fun `source_of 没有记录时按内置分类兜底`() {
        install_fixture_plugin(category = "builtin")
        plugin_manager.discover()

        assertThat(plugin_manager.source_of(fixture_id)).isEqualTo(plugin_install_source.BUILTIN)
    }

    // ---------- 启用 / 停用 / 卸载与运行时联动 ----------

    @Test
    fun `启用后运行时登记贡献并可激活、停用后贡献立即消失且卸载异步完成`() {
        install_fixture_plugin()
        plugin_manager.discover()

        assertThat(plugin_manager.set_enabled(fixture_id, true)).isTrue()
        assertThat(plugin_host.runtime.registry.commands.value.map { it.key })
            .containsExactly("$fixture_id/hello")
        assertThat(plugin_host.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
        assertThat(plugin_manager.enabled_code_plugins().map { it.id }).containsExactly(fixture_id)

        runBlocking {
            val result = plugin_host.runtime.invoke(fixture_id, "hello", CommandArgs(null, null, emptyMap()))
            assertThat(result.isSuccess).isTrue()
        }
        assertThat(plugin_host.runtime.is_loaded(fixture_id)).isTrue()

        assertThat(plugin_manager.set_enabled(fixture_id, false)).isTrue()
        assertThat(plugin_host.runtime.registry.commands.value).isEmpty()
        await_until { plugin_host.runtime.states.value.isEmpty() }
        assertThat(plugin_host.runtime.is_loaded(fixture_id)).isFalse()
        assertThat(plugin_manager.enabled_code_plugins()).isEmpty()
    }

    @Test
    fun `停用插件的收尾会停止它的后台任务`() {
        install_fixture_plugin()
        plugin_manager.discover()
        plugin_manager.set_enabled(fixture_id, true)
        editor_task_store.stop_timeout_millis = 2_000
        var handle: com.jmwl.gostudio.plugins.host.plugin_task_handle? = null
        runBlocking {
            handle = editor_task_store.register(
                TaskSpec(title = "构建", project = null, stop = { handle?.finish(true) }),
                fixture_id,
                "测试插件"
            )
        }

        plugin_manager.set_enabled(fixture_id, false)

        await_until { editor_task_store.active.value.isEmpty() }
        assertThat(handle!!.completion.isCompleted).isTrue()
    }

    @Test
    fun `卸载删除安装目录与数据目录并清除出错记录`() {
        val dir = install_fixture_plugin()
        plugin_manager.discover()
        plugin_manager.set_enabled(fixture_id, true)
        val data_file = File(File(data_dir, fixture_id), "keep.txt")
        data_file.parentFile?.mkdirs()
        data_file.writeText("data")
        plugin_manager.record_broken(fixture_id, "x")

        assertThat(plugin_manager.uninstall(fixture_id)).isTrue()

        assertThat(dir.exists()).isFalse()
        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
        await_until { !data_file.exists() }
        await_until { plugin_host.runtime.states.value.isEmpty() }
        assertThat(plugin_manager.all()).isEmpty()
    }

    @Test
    fun `有出错记录的插件重新启用时清除记录`() {
        install_fixture_plugin()
        plugin_manager.discover()
        plugin_manager.record_broken(fixture_id, "x")

        assertThat(plugin_manager.set_enabled(fixture_id, true)).isTrue()

        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
        assertThat(plugin_host.runtime.registry.commands.value).isNotEmpty()
    }

    @Test
    fun `接口等级过高的插件运行时标记不兼容且开关不可用`() {
        install_fixture_plugin(api = PluginApi.LEVEL + 5)
        plugin_manager.discover()

        assertThat(plugin_manager.set_enabled(fixture_id, true)).isTrue()
        await_until { plugin_host.status_of(fixture_id) == plugin_status.INCOMPATIBLE }

        assertThat(plugin_manager.set_enabled(fixture_id, true)).isFalse()
    }

    @Test
    fun `enabled_code_plugins 只包含启用且兼容的代码插件`() {
        install_fixture_plugin()
        val data_plugin = File(plugins_dir, "com.example.data")
        data_plugin.mkdirs()
        File(data_plugin, "manifest.json").writeText(
            """{"id": "com.example.data", "name": "数据包", "version": "1.0.0"}"""
        )
        plugin_manager.discover()
        assertThat(plugin_manager.enabled_code_plugins()).isEmpty()

        plugin_manager.set_enabled(fixture_id, true)
        plugin_manager.set_enabled("com.example.data", true)

        val sources = plugin_manager.enabled_code_plugins()
        assertThat(sources.map { it.id }).containsExactly(fixture_id)
        assertThat(sources.single().version).isEqualTo("1.0.0")
        assertThat(sources.single().manifest).contains("entry")
    }

    // ---------- 工具链 id 去重 ----------

    @Test
    fun `toolchain_defs 按 id 去重且以先登记的为准`() {
        val registry = plugin_host.runtime.registry
        registry.add_builtin("builtin") {
            toolchain("node", "Node.js", "development", "内置声明", "22", detect = { null })
        }
        registry.add_builtin("com.other.plugin") {
            toolchain("node", "Node.js", "development", "别人的声明", "20", detect = { null })
            toolchain("zig", "Zig", "development", "新工具链", "1", detect = { null })
        }

        val defs = plugin_host.toolchain_defs()

        assertThat(defs.map { it.id }).containsExactly("node", "zig").inOrder()
        assertThat(defs.first { it.id == "node" }.owner).isEqualTo("builtin")
        assertThat(defs.first { it.id == "node" }.description).isEqualTo("内置声明")
    }

    // ---------- 夹具与工具 ----------

    private val fixture_id = "com.gostudio.test.fixture"

    private fun fixture_manifest(
        version: String = "1.0.0",
        api: Int = PluginApi.LEVEL,
        category: String = "",
        menu_command: String? = null
    ): String {
        val category_part = if (category.isEmpty()) "" else ",\"category\":\"$category\""
        val menu_part = menu_command?.let {
            ",\"menus\":[{\"location\":\"editor.more\",\"command\":\"$it\"}]"
        }.orEmpty()
        return "{\"id\":\"$fixture_id\",\"name\":\"测试插件\",\"version\":\"$version\",\"api\":$api" +
            "$category_part,\"entry\":\"$host_test_entry_class\"," +
            "\"commands\":[{\"id\":\"hello\",\"title\":\"问好\",\"icon\":\"Build\"}]$menu_part}"
    }

    private fun install_fixture_plugin(
        version: String = "1.0.0",
        api: Int = PluginApi.LEVEL,
        category: String = ""
    ): File {
        val dir = File(plugins_dir, fixture_id)
        dir.mkdirs()
        File(dir, "manifest.json").writeText(fixture_manifest(version = version, api = api, category = category))
        File(dir, "code.jar").writeBytes(dex_jar_bytes())
        return dir
    }

    private fun staged_plugin(manifest_json: String, with_code_jar: Boolean): File {
        val dir = tmp.newFolder("staged")
        File(dir, "manifest.json").writeText(manifest_json)
        if (with_code_jar) File(dir, "code.jar").writeBytes(dex_jar_bytes())
        return dir
    }

    private fun plugin_zip(manifest_json: String, with_code_jar: Boolean = true): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest_json.toByteArray())
            zip.closeEntry()
            if (with_code_jar) {
                zip.putNextEntry(ZipEntry("code.jar"))
                zip.write(dex_jar_bytes())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun dex_jar_bytes(): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("classes.dex"))
            zip.write(byteArrayOf(1, 2, 3, 4))
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }

    private fun reload_state() {
        val method = plugin_manager::class.java.getDeclaredMethod("load_state")
        method.isAccessible = true
        method.invoke(plugin_manager)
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

    private fun await_until(timeout_millis: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeout_millis
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("等待插件状态超时")
            Thread.sleep(10)
        }
    }
}
