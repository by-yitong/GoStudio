package com.jmwl.gostudio.plugins.host

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.plugins.await_until
import com.jmwl.gostudio.plugins.dex_jar_bytes
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.plugins.reset_plugin_manager
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_command_launcher_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var plugins_dir: File
    private val fixture_id = "com.gostudio.test.launcher"

    @Before
    fun setUp() {
        plugins_dir = tmp.newFolder("plugins")
        reset_plugin_manager(plugins_dir)
        plugin_host.reset()
        editor_task_store.stop_timeout_millis = 10_000
        editor_task_store.stop_launcher = editor_task_store.default_stop_launcher
        editor_task_store.clear()
        plugin_host.code_loader_factory = { host_test_code_loader() }
        plugin_host.install_runtime(plugins_dir, tmp.newFolder("data"), tmp.newFolder("cache"), ContextWrapper(null))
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
    fun `插件命令有实现时派发且处理函数收到参数`() {
        install_fixture()
        plugin_manager.set_enabled(fixture_id, true)
        await_until { plugin_host.runtime.registry.commands.value.map { it.key } == listOf("$fixture_id/hello") }
        runBlocking {
            assertThat(
                plugin_host.runtime.invoke(fixture_id, "hello", CommandArgs(null, null, emptyMap())).isSuccess
            ).isTrue()
        }
        var received: CommandArgs? = null
        plugin_host.register_command_impl(fixture_id, "hello") { args -> received = args }

        val ok = runBlocking {
            plugin_command_launcher.launch(
                fixture_id,
                "hello",
                project = null,
                file = "main.go",
                params = mapOf("k" to "v")
            )
        }

        assertThat(ok).isTrue()
        assertThat(received).isNotNull()
        assertThat(received?.file).isEqualTo("main.go")
        assertThat(received?.params).containsExactly("k", "v")
    }

    @Test
    fun `命令没有登记时返回 false`() {
        install_fixture()
        plugin_manager.set_enabled(fixture_id, true)
        await_until { plugin_host.runtime.registry.commands.value.isNotEmpty() }

        val ok = runBlocking { plugin_command_launcher.launch(fixture_id, "ghost", null) }

        assertThat(ok).isFalse()
    }

    @Test
    fun `插件未启用时返回 false`() {
        install_fixture()

        val ok = runBlocking { plugin_command_launcher.launch(fixture_id, "hello", null) }

        assertThat(ok).isFalse()
        assertThat(plugin_host.runtime.registry.commands.value).isEmpty()
    }

    @Test
    fun `内置命令转发到宿主派发器并携带参数`() {
        plugin_host.runtime.registry.add_builtin(builtin_owner) {
            command("launcher.ping", "Ping", "Build") { }
        }
        var captured_key: String? = null
        var captured_args: CommandArgs? = null
        editor_action_dispatcher.attach { key, args ->
            captured_key = key
            captured_args = args
        }
        try {
            val ok = runBlocking {
                plugin_command_launcher.launch(
                    builtin_owner,
                    "launcher.ping",
                    project = null,
                    file = "a.go",
                    params = mapOf("x" to "1")
                )
            }

            assertThat(ok).isTrue()
            assertThat(captured_key).isEqualTo("builtin/launcher.ping")
            assertThat(captured_args?.file).isEqualTo("a.go")
            assertThat(captured_args?.params).containsExactly("x", "1")
        } finally {
            editor_action_dispatcher.detach()
        }
    }

    private fun install_fixture() {
        val dir = File(plugins_dir, fixture_id)
        dir.mkdirs()
        File(dir, "manifest.json").writeText(
            "{\"id\":\"$fixture_id\",\"name\":\"测试插件\",\"version\":\"1.0.0\",\"api\":${PluginApi.LEVEL}," +
                "\"entry\":\"$host_test_entry_class\"," +
                "\"commands\":[{\"id\":\"hello\",\"title\":\"问好\",\"icon\":\"Build\"}]}"
        )
        File(dir, "code.jar").writeBytes(dex_jar_bytes())
        plugin_manager.discover()
    }
}
