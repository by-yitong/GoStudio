package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginruntime.configuration_def
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_settings_service_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val defs = listOf(
        configuration_def("p", "autoFormat", "自动格式化", "", "boolean", true, emptyList(), "plugin"),
        configuration_def("p", "appName", "应用名", "", "string", "demo", emptyList(), "plugin"),
        configuration_def("p", "retries", "重试次数", "", "number", 3, emptyList(), "plugin"),
        configuration_def("p", "ratio", "比例", "", "number", 0.5, emptyList(), "plugin"),
        configuration_def("p", "runCommand", "运行命令", "", "string", "go run .", emptyList(), "project")
    )

    private fun service(): plugin_settings_service = plugin_settings_service.of_plugin("p", tmp.root) { defs }

    private fun settings_file(): File = File(tmp.root, "settings.json")

    private fun project(): ProjectHandle = ProjectHandle(tmp.newFolder("proj"), "proj", null)

    private fun project_settings_file(project: ProjectHandle): File =
        File(File(File(project.root, ".gostudio"), "plugins"), "p/settings.json")

    @Test
    fun `未设置时返回清单默认值`() {
        val service = service()
        assertThat(service.get("autoFormat")).isEqualTo(true)
        assertThat(service.get("appName")).isEqualTo("demo")
        assertThat(service.get("retries")).isEqualTo(3L)
        assertThat(service.get("ratio")).isEqualTo(0.5)
    }

    @Test
    fun `设值后立即生效并持久化`() {
        val service = service()
        service.set("autoFormat", false)
        service.set("appName", "我的应用")
        assertThat(service.get("autoFormat")).isEqualTo(false)
        assertThat(service.get("appName")).isEqualTo("我的应用")
        val reloaded = plugin_settings_service.of_plugin("p", tmp.root) { defs }
        assertThat(reloaded.get("autoFormat")).isEqualTo(false)
        assertThat(reloaded.get("appName")).isEqualTo("我的应用")
    }

    @Test
    fun `数字设置写读往返保持整数而不是 3 点 0`() {
        val service = service()
        service.set("retries", 3)
        val read_back = service.get("retries")
        assertThat(read_back).isInstanceOf(Long::class.java)
        assertThat(read_back).isEqualTo(3L)
        service.set("ratio", 0.5)
        assertThat(service.get("ratio")).isEqualTo(0.5)
        val reloaded = plugin_settings_service.of_plugin("p", tmp.root) { defs }
        assertThat(reloaded.get("retries")).isEqualTo(3L)
    }

    @Test
    fun `设为 null 时恢复默认值`() {
        val service = service()
        service.set("appName", "改过的")
        service.set("appName", null)
        assertThat(service.get("appName")).isEqualTo("demo")
    }

    @Test
    fun `清单里没有的键抛异常`() {
        val service = service()
        assertThrows(IllegalArgumentException::class.java) { service.get("nope") }
        assertThrows(IllegalArgumentException::class.java) { service.set("nope", 1) }
        assertThrows(IllegalArgumentException::class.java) { service.changes("nope") }
    }

    @Test
    fun `项目级设置不经 forProject 读写时抛异常`() {
        val service = service()
        assertThrows(IllegalStateException::class.java) { service.get("runCommand") }
        assertThrows(IllegalStateException::class.java) { service.set("runCommand", "go build") }
    }

    @Test
    fun `forProject 读写项目目录下的 settings json`() {
        val service = service()
        val project = project()
        val scoped = service.forProject(project)
        assertThat(scoped.get("runCommand")).isEqualTo("go run .")
        scoped.set("runCommand", "go build ./...")
        assertThat(scoped.get("runCommand")).isEqualTo("go build ./...")
        assertThat(project_settings_file(project).readText()).contains("go build")
        val reloaded = service()
        assertThat(reloaded.forProject(project).get("runCommand")).isEqualTo("go build ./...")
    }

    @Test
    fun `forProject 视图读写插件级键时回落到插件级文件`() {
        val service = service()
        val project = project()
        val scoped = service.forProject(project)
        scoped.set("appName", "回落名")
        assertThat(scoped.get("appName")).isEqualTo("回落名")
        assertThat(settings_file().readText()).contains("回落名")
        assertThat(project_settings_file(project).exists()).isFalse()
        assertThat(scoped.get("runCommand")).isEqualTo("go run .")
    }

    @Test
    fun `forProject 不支持再嵌套`() {
        val project = project()
        val scoped = service().forProject(project)
        assertThrows(IllegalStateException::class.java) { scoped.forProject(project) }
    }

    @Test
    fun `set 后 changes 发射归一化后的值`() = runBlocking<Unit> {
        val service = service()
        val received = mutableListOf<Any?>()
        val collector = launch {
            service.changes("retries").take(1).collect { received.add(it) }
        }
        delay(200)
        service.set("retries", 3)
        collector.join()
        assertThat(received).containsExactly(3L)
    }

    @Test
    fun `设置文件损坏时写入被拒绝且文件保持原样`() {
        val broken = "{ 破损"
        settings_file().writeText(broken)
        val service = service()
        assertThrows(IllegalStateException::class.java) { service.set("appName", "x") }
        assertThat(settings_file().readText()).isEqualTo(broken)
        assertThat(service.get("appName")).isEqualTo("demo")
    }

    @Test
    fun `写入失败时内存值回滚且抛异常`() {
        val service = service()
        assertThat(service.get("appName")).isEqualTo("demo")
        settings_file().mkdirs()

        assertThrows(IllegalStateException::class.java) { service.set("appName", "写不进去") }

        assertThat(service.get("appName")).isEqualTo("demo")
    }

    @Test
    fun `写入失败时旧值回滚成原来的值`() {
        settings_file().writeText("""{"appName":"旧值"}""")
        val service = service()
        assertThat(service.get("appName")).isEqualTo("旧值")
        settings_file().delete()
        settings_file().mkdirs()

        assertThrows(IllegalStateException::class.java) { service.set("appName", "新值") }

        assertThat(service.get("appName")).isEqualTo("旧值")
    }

    @Test
    fun `插件卸载后忘记共享实例，重装读回默认值`() {
        val first = service()
        first.set("appName", "卸载前的值")
        assertThat(service()).isSameInstanceAs(first)

        settings_file().delete()
        plugin_settings_service.forget_plugin("p")

        val reinstalled = service()
        assertThat(reinstalled).isNotSameInstanceAs(first)
        assertThat(reinstalled.get("appName")).isEqualTo("demo")
    }

    @Test
    fun `忘记共享实例只影响对应插件`() {
        val mine = service()
        val other = plugin_settings_service.of_plugin("other", tmp.root) { defs }
        mine.set("appName", "我的值")
        other.set("appName", "别人的值")

        plugin_settings_service.forget_plugin("p")

        assertThat(service()).isNotSameInstanceAs(mine)
        assertThat(plugin_settings_service.of_plugin("other", tmp.root) { defs }).isSameInstanceAs(other)
        assertThat(other.get("appName")).isEqualTo("别人的值")
    }

    @Test
    fun `同插件同目录拿到共享实例且写入内存立即可见`() {
        val first = service()
        val second = service()
        assertThat(second).isSameInstanceAs(first)
        second.set("appName", "共享值")
        assertThat(first.get("appName")).isEqualTo("共享值")
    }

    @Test
    fun `宿主界面与插件用同一实例时 changes 互通`() = runBlocking<Unit> {
        val host_view = plugin_settings_service.of_plugin("p", tmp.root) { defs }
        val plugin_view = plugin_settings_service.of_plugin("p", tmp.root) { defs }
        assertThat(plugin_view).isSameInstanceAs(host_view)
        val received = mutableListOf<Any?>()
        val collector = launch {
            host_view.changes("retries").take(1).collect { received.add(it) }
        }
        delay(200)
        plugin_view.set("retries", 5)
        collector.join()
        assertThat(received).containsExactly(5L)
    }
}
