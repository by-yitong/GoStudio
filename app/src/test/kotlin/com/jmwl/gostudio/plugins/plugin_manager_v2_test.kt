package com.jmwl.gostudio.plugins

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.pluginruntime.plugin_status
import com.jmwl.gostudio.plugins.host.editor_task_store
import com.jmwl.gostudio.plugins.host.host_test_code_loader
import com.jmwl.gostudio.plugins.host.host_test_entry_class
import com.jmwl.gostudio.plugins.host.plugin_host
import com.jmwl.gostudio.plugins.host.run_menu_command
import com.jmwl.gostudio.plugins.host.editor_action_dispatcher
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_manager_v2_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var plugins_dir: File
    private lateinit var data_dir: File

    @Before
    fun setUp() {
        plugins_dir = tmp.newFolder("plugins")
        data_dir = tmp.newFolder("data")
        reset_plugin_manager(plugins_dir)
        plugin_host.reset()
        editor_task_store.stop_timeout_millis = 10_000
        editor_task_store.stop_launcher = editor_task_store.default_stop_launcher
        editor_task_store.clear()
        plugin_host.code_loader_factory = { host_test_code_loader() }
        plugin_host.install_runtime(plugins_dir, data_dir, tmp.newFolder("cache"), ContextWrapper(null))
    }

    @After
    fun tearDown() {
        plugin_host.reset()
        editor_task_store.stop_timeout_millis = 10_000
        editor_task_store.stop_launcher = editor_task_store.default_stop_launcher
        editor_task_store.clear()
        reset_plugin_manager(plugins_dir)
    }

    @Test
    fun `install_reject_reasons 合法代码插件返回空`() {
        val dir = staged_plugin(fixture_manifest(menu_command = "hello"))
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
        val dir = staged_plugin(fixture_manifest(api = PluginApi.LEVEL + 1))
        val reasons = plugin_manager.install_reject_reasons(File(dir, "manifest.json").readText(), dir)
        assertThat(reasons).hasSize(1)
        assertThat(reasons.single()).contains("接口等级")
    }

    @Test
    fun `install_reject_reasons 引用不存在的命令返回一条原因`() {
        val dir = staged_plugin(fixture_manifest(menu_command = "ghost"))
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
    fun `install_reject_reasons 对宽松解析通过但严格解析失败的代码插件报清单原因`() {
        val dir = staged_plugin(
            """{"id": "$fixture_id", "name": "测试插件", "version": "1.0.0", "api": ${PluginApi.LEVEL},""" +
                """"entry": "$host_test_entry_class", "min_app_version": "104"}"""
        )
        val reasons = plugin_manager.install_reject_reasons(File(dir, "manifest.json").readText(), dir)
        assertThat(reasons).hasSize(1)
        assertThat(reasons.single()).contains("清单解析失败")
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
    fun `install 市场来源自动启用并持久化来源`() {
        val zip = plugin_zip(fixture_manifest())

        val result = plugin_manager.install(
            ContextWrapper(null),
            ByteArrayInputStream(zip),
            plugin_install_source.MARKET
        )

        assertThat(result.isSuccess).isTrue()
        assertThat(plugin_manager.all().single().enabled).isTrue()
        assertThat(plugin_manager.source_of(fixture_id)).isEqualTo(plugin_install_source.MARKET)
        reload_plugin_manager_state()
        assertThat(plugin_manager.source_of(fixture_id)).isEqualTo(plugin_install_source.MARKET)
        await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }
        assertThat(plugin_host.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
    }

    @Test
    fun `install 拒绝缺少 code_jar 的代码插件且不落盘`() {
        val zip = plugin_zip(fixture_manifest(), with_code_jar = false)

        val result = plugin_manager.install(ContextWrapper(null), ByteArrayInputStream(zip))

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message).contains("code.jar")
        assertThat(plugin_manager.all()).isEmpty()
    }

    @Test
    fun `install_from_directory 安装代码插件并校验拒绝缺 code_jar 的目录`() {
        val good = tmp.newFolder("good")
        File(good, "manifest.json").writeText(fixture_manifest())
        File(good, "code.jar").writeBytes(dex_jar_bytes())

        val ok = plugin_manager.install_from_directory(good)
        assertThat(ok.isSuccess).isTrue()
        assertThat(plugin_manager.all().single().id).isEqualTo(fixture_id)

        val bad = tmp.newFolder("bad")
        File(bad, "manifest.json").writeText(fixture_manifest())
        val rejected = plugin_manager.install_from_directory(bad)
        assertThat(rejected.isFailure).isTrue()
        assertThat(rejected.exceptionOrNull()!!.message).contains("code.jar")
    }

    @Test
    fun `老数据包清单含严格解析不接受的值仍能安装`() {
        val manifest = """{"id": "com.example.data", "name": "数据包", "version": "1.0.0", """ +
            """"min_app_version": "104", "category": "builtin"}"""
        val result = plugin_manager.install(ContextWrapper(null), ByteArrayInputStream(plugin_zip(manifest, with_code_jar = false)))

        assertThat(result.isSuccess).isTrue()
        val installed = plugin_manager.all().single()
        assertThat(installed.id).isEqualTo("com.example.data")
        assertThat(installed.compatible).isTrue()
        assertThat(installed.is_code).isFalse()
    }

    @Test
    fun `record_broken 后能读回 clear_broken 清除并落盘`() {
        install_plugin()
        plugin_manager.discover()

        plugin_manager.record_broken(fixture_id, "onLoad 炸了")
        val record = plugin_manager.broken_of(fixture_id)
        assertThat(record).isNotNull()
        assertThat(record!!.reason).isEqualTo("onLoad 炸了")
        assertThat(record.version).isEqualTo("1.0.0")
        assertThat(record.at).isGreaterThan(0)

        reload_plugin_manager_state()
        assertThat(plugin_manager.broken_of(fixture_id)!!.reason).isEqualTo("onLoad 炸了")

        plugin_manager.clear_broken(fixture_id)
        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
        reload_plugin_manager_state()
        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
    }

    @Test
    fun `state_json 损坏时按空处理`() {
        install_plugin()
        plugin_manager.discover()
        plugin_manager.set_source(fixture_id, plugin_install_source.MARKET)
        plugin_manager.record_broken(fixture_id, "x")
        File(plugins_dir, "state.json").writeText("{ 这不是 JSON")

        reload_plugin_manager_state()

        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
        assertThat(plugin_manager.source_of(fixture_id)).isEqualTo(plugin_install_source.LOCAL)
    }

    @Test
    fun `非内置来源即使清单写了 builtin 分类也按普通插件处理`() {
        install_plugin(category = "builtin")
        plugin_manager.discover()

        assertThat(plugin_manager.source_of(fixture_id)).isEqualTo(plugin_install_source.LOCAL)
        assertThat(plugin_manager.all().single().enabled).isFalse()
        assertThat(plugin_manager.skill_dirs()).isEmpty()
    }

    @Test
    fun `内置标记目录默认启用且可被用户停用`() {
        install_plugin()
        File(File(plugins_dir, fixture_id), ".builtin").writeText("1.0.0")
        plugin_manager.discover()
        assertThat(plugin_manager.all().single().enabled).isTrue()

        assertThat(plugin_manager.set_enabled(fixture_id, false)).isTrue()
        assertThat(plugin_manager.all().single().enabled).isFalse()
    }

    @Test
    fun `staging 残留目录在 init 后被清理`() {
        val leftover = File(plugins_dir, ".staging-123")
        leftover.mkdirs()
        File(leftover, "manifest.json").writeText("{}")
        val method = plugin_manager::class.java.getDeclaredMethod("cleanup_staging_dirs")
        method.isAccessible = true
        method.invoke(plugin_manager)
        assertThat(leftover.exists()).isFalse()
    }

    @Test
    fun `升级中断留下的 bak-upgrading 目录在 init 时恢复成插件目录`() {
        val root = tmp.newFolder("init-restore")
        val dir = File(root, "home/gostudio/plugins")
        dir.mkdirs()
        val backup = File(dir, "$fixture_id.bak-upgrading")
        backup.mkdirs()
        File(backup, "manifest.json").writeText(fixture_manifest())
        File(backup, "code.jar").writeBytes(dex_jar_bytes())
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = root
        }

        plugin_manager.init(context)

        assertThat(backup.exists()).isFalse()
        assertThat(File(dir, fixture_id).isDirectory).isTrue()
        assertThat(plugin_manager.all().map { it.id }).contains(fixture_id)
    }

    @Test
    fun `正式目录与 bak-upgrading 同时存在时 init 删除残留备份`() {
        val root = tmp.newFolder("init-drop-backup")
        val dir = File(root, "home/gostudio/plugins")
        dir.mkdirs()
        val installed = File(dir, fixture_id)
        installed.mkdirs()
        File(installed, "manifest.json").writeText(fixture_manifest(version = "2.0.0"))
        val backup = File(dir, "$fixture_id.bak-upgrading")
        backup.mkdirs()
        File(backup, "manifest.json").writeText(fixture_manifest(version = "1.0.0"))
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = root
        }

        plugin_manager.init(context)

        assertThat(backup.exists()).isFalse()
        assertThat(plugin_manager.all().single().manifest.version).isEqualTo("2.0.0")
    }

    @Test
    fun `安装代码插件后 code jar 为只读`() {
        val result = plugin_manager.install(ContextWrapper(null), ByteArrayInputStream(plugin_zip(fixture_manifest())))
        assertThat(result.isSuccess).isTrue()
        val code_jar = File(File(plugins_dir, fixture_id), "code.jar")
        assertThat(code_jar.isFile).isTrue()
        assertThat(code_jar.canWrite()).isFalse()
    }

    @Test
    fun `市场更新已停用的插件保持停用`() {
        plugin_manager.install(ContextWrapper(null), ByteArrayInputStream(plugin_zip(fixture_manifest(version = "1.0.0"))), plugin_install_source.MARKET)
        plugin_manager.set_enabled(fixture_id, false)

        val result = plugin_manager.install(
            ContextWrapper(null),
            ByteArrayInputStream(plugin_zip(fixture_manifest(version = "1.0.1"))),
            plugin_install_source.MARKET
        )

        assertThat(result.isSuccess).isTrue()
        assertThat(plugin_manager.all().single().manifest.version).isEqualTo("1.0.1")
        assertThat(plugin_manager.all().single().enabled).isFalse()
    }

    @Test
    fun `市场更新已启用的插件保持启用`() {
        plugin_manager.install(ContextWrapper(null), ByteArrayInputStream(plugin_zip(fixture_manifest(version = "1.0.0"))), plugin_install_source.MARKET)
        assertThat(plugin_manager.all().single().enabled).isTrue()

        plugin_manager.install(
            ContextWrapper(null),
            ByteArrayInputStream(plugin_zip(fixture_manifest(version = "1.0.1"))),
            plugin_install_source.MARKET
        )

        assertThat(plugin_manager.all().single().enabled).isTrue()
    }

    @Test
    fun `卸载清除 state_json 里的来源与出错记录`() {
        install_plugin()
        plugin_manager.discover()
        plugin_manager.set_source(fixture_id, plugin_install_source.MARKET)
        plugin_manager.record_broken(fixture_id, "x")

        assertThat(plugin_manager.uninstall(fixture_id)).isTrue()
        reload_plugin_manager_state()

        assertThat(plugin_manager.source_of(fixture_id)).isEqualTo(plugin_install_source.LOCAL)
        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
    }

    @Test
    fun `启用后运行时登记贡献并可激活、停用后贡献立即消失且收尾完成后状态消失`() {
        install_plugin()
        plugin_manager.discover()

        assertThat(plugin_manager.set_enabled(fixture_id, true)).isTrue()
        await_until { plugin_host.runtime.registry.commands.value.map { it.key } == listOf("$fixture_id/hello") }
        await_until { plugin_host.runtime.states.value.single().status == plugin_status.READY }
        assertThat(plugin_manager.enabled_code_plugins().map { it.id }).containsExactly(fixture_id)

        runBlocking {
            val result = plugin_host.runtime.invoke(fixture_id, "hello", CommandArgs(null, null, emptyMap()))
            assertThat(result.isSuccess).isTrue()
        }
        assertThat(plugin_host.runtime.is_loaded(fixture_id)).isTrue()
        await_until { editor_task_store.active.value.map { it.plugin_id } == listOf(fixture_id) }

        assertThat(plugin_manager.set_enabled(fixture_id, false)).isTrue()
        assertThat(plugin_host.runtime.registry.commands.value).isEmpty()
        await_until { plugin_host.runtime.states.value.isEmpty() }
        await_until { editor_task_store.active.value.isEmpty() }
        assertThat(plugin_host.runtime.is_loaded(fixture_id)).isFalse()
        assertThat(plugin_manager.enabled_code_plugins()).isEmpty()
    }

    @Test
    fun `停用插件的收尾会停止它经插件作用域登记的后台任务`() {
        install_plugin()
        plugin_manager.discover()
        plugin_manager.set_enabled(fixture_id, true)
        await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }
        runBlocking {
            assertThat(plugin_host.runtime.invoke(fixture_id, "hello", CommandArgs(null, null, emptyMap())).isSuccess)
                .isTrue()
        }
        await_until { editor_task_store.active.value.map { it.plugin_id } == listOf(fixture_id) }

        plugin_manager.set_enabled(fixture_id, false)

        await_until { editor_task_store.active.value.isEmpty() }
        await_until { plugin_host.runtime.states.value.isEmpty() }
    }

    @Test
    fun `工具页与设置页命令不触发执行前保存`() = runBlocking {
        install_plugin()
        plugin_manager.discover()
        var saved = false
        editor_action_dispatcher.attach_save_open_files { saved = true; true }
        try {
            plugin_manager.set_enabled(fixture_id, true)
            await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }

            run_menu_command(
                com.jmwl.gostudio.pluginruntime.command_def(fixture_id, "hello", "命令", "Notes"),
                CommandArgs(null, null, emptyMap()),
                save_open_files = false
            )

            assertThat(saved).isFalse()
        } finally {
            editor_action_dispatcher.attach_save_open_files { true }
            plugin_manager.set_enabled(fixture_id, false)
        }
    }

    @Test
    fun `停用插件的顺序是先停任务回调再卸载`() = runBlocking {
        install_plugin()
        plugin_manager.discover()
        plugin_manager.set_enabled(fixture_id, true)
        await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }
        assertThat(plugin_host.runtime.invoke(fixture_id, "hello", CommandArgs(null, null, emptyMap())).isSuccess)
            .isTrue()
        await_until { editor_task_store.active.value.map { it.plugin_id } == listOf(fixture_id) }
        com.jmwl.gostudio.plugins.host.fixtures.host_test_events.lifecycle.clear()

        plugin_manager.set_enabled(fixture_id, false)

        await_until { plugin_host.runtime.states.value.isEmpty() }
        await_until { editor_task_store.active.value.isEmpty() }
        assertThat(
            com.jmwl.gostudio.plugins.host.fixtures.host_test_events.lifecycle
        ).containsExactly("task_stop", "unload").inOrder()
    }

    @Test
    fun `卸载删除安装目录与数据目录并清除出错记录`() {
        val dir = install_plugin()
        plugin_manager.discover()
        plugin_manager.set_enabled(fixture_id, true)
        await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }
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
    fun `卸载后重装同 id 插件的设置读回默认值而不是卸载前的旧值`() {
        install_plugin()
        plugin_manager.discover()
        val configs = listOf(
            com.jmwl.gostudio.pluginruntime.configuration_def(
                fixture_id, "label", "标签", "", "string", "默认", emptyList(), "plugin"
            )
        )
        val data_dir_of_plugin = File(data_dir, fixture_id)
        val settings_file = File(data_dir_of_plugin, "settings.json")
        val before = com.jmwl.gostudio.plugins.host.plugin_settings_service
            .of_plugin(fixture_id, data_dir_of_plugin) { configs }
        before.set("label", "卸载前的旧值")
        assertThat(before.get("label")).isEqualTo("卸载前的旧值")
        assertThat(settings_file.isFile).isTrue()

        assertThat(plugin_manager.uninstall(fixture_id)).isTrue()
        await_until { !settings_file.exists() }

        install_plugin()
        plugin_manager.discover()
        val reinstalled = com.jmwl.gostudio.plugins.host.plugin_settings_service
            .of_plugin(fixture_id, data_dir_of_plugin) { configs }
        assertThat(reinstalled).isNotSameInstanceAs(before)
        assertThat(reinstalled.get("label")).isEqualTo("默认")
    }

    @Test
    fun `有出错记录的插件重新启用时清除记录`() {
        install_plugin()
        plugin_manager.discover()
        plugin_manager.record_broken(fixture_id, "x")

        assertThat(plugin_manager.set_enabled(fixture_id, true)).isTrue()

        assertThat(plugin_manager.broken_of(fixture_id)).isNull()
        await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }
    }

    @Test
    fun `接口等级过高的插件运行时标记不兼容且开关不可用`() {
        install_plugin(api = PluginApi.LEVEL + 5)
        plugin_manager.discover()

        assertThat(plugin_manager.set_enabled(fixture_id, true)).isTrue()
        await_until { plugin_host.status_of(fixture_id) == plugin_status.INCOMPATIBLE }

        assertThat(plugin_manager.set_enabled(fixture_id, true)).isFalse()
    }

    @Test
    fun `enabled_code_plugins 只包含启用且兼容的代码插件`() {
        install_plugin()
        install_plugin("com.gostudio.test.old", min_app_version = 9_999_999)
        val data_plugin = File(plugins_dir, "com.example.data")
        data_plugin.mkdirs()
        File(data_plugin, "manifest.json").writeText(
            """{"id": "com.example.data", "name": "数据包", "version": "1.0.0"}"""
        )
        plugin_manager.discover()
        assertThat(plugin_manager.enabled_code_plugins()).isEmpty()

        plugin_manager.set_enabled(fixture_id, true)
        plugin_manager.set_enabled("com.gostudio.test.old", true)
        plugin_manager.set_enabled("com.example.data", true)

        val sources = plugin_manager.enabled_code_plugins()
        assertThat(sources.map { it.id }).containsExactly(fixture_id)
        assertThat(sources.single().version).isEqualTo("1.0.0")
        assertThat(sources.single().manifest).contains("entry")
    }

    @Test
    fun `停用后立刻重新启用等收尾结束仍是就绪且贡献在`() {
        install_plugin()
        plugin_manager.discover()
        plugin_manager.set_enabled(fixture_id, true)
        await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }

        plugin_manager.set_enabled(fixture_id, false)
        plugin_manager.set_enabled(fixture_id, true)
        runBlocking { plugin_host.join_teardowns() }

        await_until { plugin_host.runtime.registry.commands.value.map { it.key } == listOf("$fixture_id/hello") }
        await_until { plugin_host.runtime.states.value.single().status == plugin_status.READY }
        assertThat(plugin_manager.all().single().enabled).isTrue()
    }

    @Test
    fun `同版本重新导入只换 code_jar 后插件就绪贡献在且执行新代码`() {
        val dir = install_plugin(with_tools = true)
        plugin_manager.discover()
        plugin_manager.set_enabled(fixture_id, true)
        await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }

        val first = runBlocking {
            plugin_host.runtime.invoke_tool(fixture_id, "echo", "", emptyMap())
        }
        assertThat(first.getOrNull()).isEqualTo("1,2,3,4")

        File(dir, "code.jar").writeBytes(dex_jar_bytes(listOf(9, 8)))
        runBlocking { plugin_host.reload(fixture_id) }

        await_until { plugin_host.runtime.registry.commands.value.map { it.key } == listOf("$fixture_id/hello") }
        await_until { plugin_host.runtime.states.value.single().status == plugin_status.READY }
        assertThat(plugin_host.runtime.registry.commands.value.map { it.key }).containsExactly("$fixture_id/hello")
        val second = runBlocking {
            plugin_host.runtime.invoke_tool(fixture_id, "echo", "", emptyMap())
        }
        assertThat(second.getOrNull()).isEqualTo("9,8")
    }

    @Test
    fun `reload_all 后所有已启用插件仍是就绪且贡献在`() {
        install_plugin()
        install_plugin("com.gostudio.test.second")
        plugin_manager.discover()
        plugin_manager.set_enabled(fixture_id, true)
        plugin_manager.set_enabled("com.gostudio.test.second", true)
        await_until {
            plugin_host.runtime.registry.commands.value.map { it.owner }.toSet() ==
                setOf(fixture_id, "com.gostudio.test.second")
        }

        runBlocking { plugin_host.reload_all() }

        await_until {
            plugin_host.runtime.registry.commands.value.map { it.owner }.toSet() ==
                setOf(fixture_id, "com.gostudio.test.second")
        }
        await_until {
            plugin_host.runtime.states.value.map { it.status }.all { it == plugin_status.READY } &&
                plugin_host.runtime.states.value.size == 2
        }
        assertThat(plugin_host.runtime.registry.commands.value.map { it.owner }.toSet())
            .isEqualTo(setOf(fixture_id, "com.gostudio.test.second"))
    }

    @Test
    fun `reload 会停掉旧实例经插件作用域登记的任务`() {
        install_plugin()
        plugin_manager.discover()
        plugin_manager.set_enabled(fixture_id, true)
        await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }
        runBlocking {
            assertThat(plugin_host.runtime.invoke(fixture_id, "hello", CommandArgs(null, null, emptyMap())).isSuccess)
                .isTrue()
        }
        await_until { editor_task_store.active.value.map { it.plugin_id } == listOf(fixture_id) }

        runBlocking { plugin_host.reload(fixture_id) }

        await_until { editor_task_store.active.value.isEmpty() }
        await_until { plugin_host.runtime.registry.commands.value.map { it.key } == listOf("$fixture_id/hello") }
        await_until { plugin_host.runtime.states.value.single().status == plugin_status.READY }
        assertThat(plugin_host.runtime.registry.commands.value).isNotEmpty()
    }

    @Test
    fun `并发从不同线程开关插件两边状态都正确落盘`() {
        install_plugin()
        install_plugin("com.gostudio.test.other")
        plugin_manager.discover()

        val first = Thread { plugin_manager.set_enabled(fixture_id, false) }
        val second = Thread { plugin_manager.set_enabled("com.gostudio.test.other", true) }
        first.start()
        second.start()
        first.join()
        second.join()

        val flags = plugin_manager.all().associate { it.id to it.enabled }
        assertThat(flags[fixture_id]).isFalse()
        assertThat(flags["com.gostudio.test.other"]).isTrue()
        val (enabled, disabled) = parse_enabled_state(File(plugins_dir, "enabled.json").readText())
        assertThat(enabled).containsExactly("com.gostudio.test.other")
        assertThat(disabled).containsExactly(fixture_id)
    }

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

        assertThat(defs.map { it.id }).containsAtLeast("node", "zig")
        assertThat(defs.count { it.id == "node" }).isEqualTo(1)
        assertThat(defs.first { it.id == "node" }.owner).isEqualTo("builtin")
        assertThat(defs.first { it.id == "node" }.description).isEqualTo("内置声明")
    }

    private val fixture_id = "com.gostudio.test.fixture"

    private fun fixture_manifest(
        id: String = fixture_id,
        version: String = "1.0.0",
        api: Int = PluginApi.LEVEL,
        category: String = "",
        min_app_version: Int = 0,
        menu_command: String? = null,
        with_tools: Boolean = false
    ): String {
        val category_part = if (category.isEmpty()) "" else ",\"category\":\"$category\""
        val menu_part = menu_command?.let {
            ",\"menus\":[{\"location\":\"editor.more\",\"command\":\"$it\"}]"
        }.orEmpty()
        val tools_part = if (with_tools) {
            ",\"tools\":[{\"id\":\"echo\",\"name\":\"回声\",\"icon\":\"Notes\",\"description\":\"原样\"}]"
        } else {
            ""
        }
        return "{\"id\":\"$id\",\"name\":\"测试插件-$id\",\"version\":\"$version\",\"api\":$api," +
            "\"min_app_version\":$min_app_version" +
            "$category_part,\"entry\":\"$host_test_entry_class\"," +
            "\"commands\":[{\"id\":\"hello\",\"title\":\"问好\",\"icon\":\"Build\"}]$tools_part$menu_part}"
    }

    private fun install_plugin(
        id: String = fixture_id,
        version: String = "1.0.0",
        api: Int = PluginApi.LEVEL,
        category: String = "",
        min_app_version: Int = 0,
        with_tools: Boolean = false
    ): File {
        val dir = File(plugins_dir, id)
        dir.mkdirs()
        File(dir, "manifest.json").writeText(
            fixture_manifest(
                id = id,
                version = version,
                api = api,
                category = category,
                min_app_version = min_app_version,
                with_tools = with_tools
            )
        )
        File(dir, "code.jar").writeBytes(dex_jar_bytes())
        return dir
    }

    private fun staged_plugin(manifest_json: String, with_code_jar: Boolean = true): File {
        val dir = tmp.newFolder("staged")
        File(dir, "manifest.json").writeText(manifest_json)
        if (with_code_jar) File(dir, "code.jar").writeBytes(dex_jar_bytes())
        return dir
    }
}
