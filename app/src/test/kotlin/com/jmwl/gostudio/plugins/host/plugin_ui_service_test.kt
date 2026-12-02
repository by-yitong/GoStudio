package com.jmwl.gostudio.plugins.host

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.plugins.await_until
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_ui_service_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun service_with_files_dir(files_dir: File): plugin_ui_service {
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = files_dir
        }
        return plugin_ui_service("com.test.ui", context)
    }

    @Test
    fun `installApk 先把文件拷到 files update 再交给安装意图`() = runBlocking {
        val files_dir = tmp.newFolder("files")
        val service = service_with_files_dir(files_dir)
        val source_dir = tmp.newFolder("plugin-data")
        val source = File(File(File(source_dir, "cache"), "install"), "demo.apk")
        source.parentFile?.mkdirs()
        source.writeBytes(byteArrayOf(1, 2, 3, 4))
        var launched: File? = null
        service.can_request_installs = { true }
        service.launch_install = { staged -> launched = staged }

        val ok = service.installApk(source)

        assertThat(ok).isTrue()
        val staged = launched!!
        assertThat(staged.isFile).isTrue()
        assertThat(staged.parentFile).isEqualTo(File(files_dir, "update"))
        assertThat(staged.readBytes()).isEqualTo(byteArrayOf(1, 2, 3, 4))
    }

    @Test
    fun `installApk 无安装权限时不触发安装`() = runBlocking {
        val service = service_with_files_dir(tmp.newFolder("files"))
        service.notify = {}
        val source = tmp.newFile("demo.apk").apply { writeBytes(byteArrayOf(9)) }
        var launched = false
        service.can_request_installs = { false }
        service.launch_install = { launched = true }
        var opened_settings = false
        service.open_install_permission_settings = { opened_settings = true }

        val ok = service.installApk(source)

        assertThat(ok).isFalse()
        assertThat(launched).isFalse()
        assertThat(opened_settings).isTrue()
        next_resume_actions.fire()
    }

    @Test
    fun `installApk 无权限时记住暂存包，授权后回到前台自动调起安装`() = runBlocking {
        val files_dir = tmp.newFolder("files-resume")
        val service = service_with_files_dir(files_dir)
        val messages = mutableListOf<String>()
        service.notify = { messages += it }
        val source = tmp.newFile("demo.apk").apply { writeBytes(byteArrayOf(3, 3, 3)) }
        var granted = false
        var launched: File? = null
        service.can_request_installs = { granted }
        service.launch_install = { staged -> launched = staged }
        service.open_install_permission_settings = {}

        assertThat(service.installApk(source)).isFalse()
        assertThat(launched).isNull()

        granted = true
        next_resume_actions.fire()

        assertThat(messages).containsExactly("请先允许「安装未知应用」，返回后会自动继续安装", "正在安装…")
        assertThat(launched).isNotNull()
        assertThat(launched!!.readBytes()).isEqualTo(byteArrayOf(3, 3, 3))
    }

    @Test
    fun `installApk 回到前台仍未授权则丢弃暂存包，之后再授权也不会突然安装`() = runBlocking {
        val service = service_with_files_dir(tmp.newFolder("files-deny"))
        val messages = mutableListOf<String>()
        service.notify = { messages += it }
        val source = tmp.newFile("demo.apk").apply { writeBytes(byteArrayOf(4)) }
        var granted = false
        var launched = false
        service.can_request_installs = { granted }
        service.launch_install = { launched = true }
        service.open_install_permission_settings = {}

        assertThat(service.installApk(source)).isFalse()

        next_resume_actions.fire()
        granted = true
        next_resume_actions.fire()

        assertThat(messages).containsExactly("请先允许「安装未知应用」，返回后会自动继续安装", "还没有允许安装应用，可重新打包后再试")
        assertThat(launched).isFalse()
    }

    @Test
    fun `暂存包在回到前台前被清掉时只提示不调起安装`() = runBlocking {
        val files_dir = tmp.newFolder("files-missing-staged")
        val service = service_with_files_dir(files_dir)
        val messages = mutableListOf<String>()
        service.notify = { messages += it }
        val source = tmp.newFile("demo.apk").apply { writeBytes(byteArrayOf(5)) }
        var granted = false
        var launched = false
        service.can_request_installs = { granted }
        service.launch_install = { launched = true }
        service.open_install_permission_settings = {}

        service.installApk(source)
        File(files_dir, "update").deleteRecursively()
        granted = true
        next_resume_actions.fire()

        assertThat(launched).isFalse()
        assertThat(messages.last()).isEqualTo("安装包已不在，可重新打包后再试")
    }

    @Test
    fun `回到前台的待办按来源各留一份，同一来源后登记的覆盖先登记的，且只执行一次`() {
        var plugin_runs = 0
        var update_runs = 0
        next_resume_actions.run_on_next_resume("plugin-install:a") { plugin_runs += 1 }
        next_resume_actions.run_on_next_resume("app-update") { update_runs += 1 }
        next_resume_actions.run_on_next_resume("plugin-install:a") { plugin_runs += 10 }

        next_resume_actions.fire()
        next_resume_actions.fire()

        assertThat(plugin_runs).isEqualTo(10)
        assertThat(update_runs).isEqualTo(1)
    }

    @Test
    fun `installApk 源文件不存在时返回 false 且不触发安装`() = runBlocking {
        val service = service_with_files_dir(tmp.newFolder("files"))
        var launched = false
        service.can_request_installs = { true }
        service.launch_install = { launched = true }

        val ok = service.installApk(File(tmp.root, "missing.apk"))

        assertThat(ok).isFalse()
        assertThat(launched).isFalse()
    }

    @Test
    fun `share 同样先拷到 files update 再交给分享意图`() {
        val files_dir = tmp.newFolder("files")
        val service = service_with_files_dir(files_dir)
        val source = tmp.newFile("pack.apk").apply { writeBytes(byteArrayOf(7, 8)) }
        var shared: File? = null
        var shared_mime = ""
        service.launch_share = { staged, mime ->
            shared = staged
            shared_mime = mime
        }

        service.share(source, "application/vnd.android.package-archive")
        await_until { shared != null }

        val staged = shared!!
        assertThat(staged.parentFile).isEqualTo(File(files_dir, "update"))
        assertThat(staged.readBytes()).isEqualTo(byteArrayOf(7, 8))
        assertThat(shared_mime).isEqualTo("application/vnd.android.package-archive")
    }

    @Test
    fun `share 不再把同名旧暂存留在 update 目录`() {
        val files_dir = tmp.newFolder("files-share-clean")
        val service = service_with_files_dir(files_dir)
        val update_dir = File(files_dir, "update").apply { mkdirs() }
        File(update_dir, "com.test.ui__pack.apk").writeBytes(byteArrayOf(0))
        File(update_dir, "com.other__pack.apk").writeBytes(byteArrayOf(9))
        val source = tmp.newFile("pack.apk").apply { writeBytes(byteArrayOf(1, 2)) }
        var shared: File? = null
        service.launch_share = { staged, _ -> shared = staged }

        service.share(source, "application/vnd.android.package-archive")
        await_until { shared != null }

        assertThat(shared!!.readBytes()).isEqualTo(byteArrayOf(1, 2))
        assertThat(update_dir.listFiles()!!.map { it.name })
            .containsExactly("com.test.ui__pack.apk", "com.other__pack.apk")
    }

    @Test
    fun `installApk 源文件就在 update 目录时直接复用不拷贝`() = runBlocking {
        val files_dir = tmp.newFolder("files-same-path")
        val service = service_with_files_dir(files_dir)
        val update_dir = File(files_dir, "update").apply { mkdirs() }
        val source = File(update_dir, "com.test.ui__demo.apk").apply { writeBytes(byteArrayOf(5)) }
        assertThat(stage_file_for_plugin_share(source, update_dir, "com.test.ui")).isSameInstanceAs(source)
        var launched: File? = null
        service.can_request_installs = { true }
        service.launch_install = { staged -> launched = staged }

        assertThat(service.installApk(source)).isTrue()

        assertThat(launched).isEqualTo(source)
        assertThat(source.readBytes()).isEqualTo(byteArrayOf(5))
    }

    @Test
    fun `installApk 源文件不存在时先返回 false 不弹权限设置`() = runBlocking {
        val service = service_with_files_dir(tmp.newFolder("files-missing"))
        var opened_settings = false
        var launched = false
        service.can_request_installs = { false }
        service.open_install_permission_settings = { opened_settings = true }
        service.launch_install = { launched = true }

        assertThat(service.installApk(File(tmp.root, "missing.apk"))).isFalse()

        assertThat(opened_settings).isFalse()
        assertThat(launched).isFalse()
    }

    @Test
    fun `staging 覆盖同名旧文件`() {
        val update_dir = tmp.newFolder("files", "update")
        val old = File(update_dir, "com.test.ui__demo.apk")
        old.writeBytes(byteArrayOf(0))
        val source = tmp.newFile("demo.apk").apply { writeBytes(byteArrayOf(1, 1)) }

        val staged = stage_file_for_plugin_share(source, update_dir, "com.test.ui")

        assertThat(staged).isNotNull()
        assertThat(staged!!.readBytes()).isEqualTo(byteArrayOf(1, 1))
    }

    @Test
    fun `不要求区分时暂存名保持原样,要求时在扩展名前加一段标记`() {
        assertThat(staged_file_name("com.test.ui", "demo.apk")).isEqualTo("com.test.ui__demo.apk")
        assertThat(staged_file_name("com.test.ui", "demo.apk", "1a2b3c4d")).isEqualTo("com.test.ui__demo-1a2b3c4d.apk")
        assertThat(staged_file_name("com.test.ui", "demo", "1a2b3c4d")).isEqualTo("com.test.ui__demo-1a2b3c4d")
        assertThat(staged_file_name("com.test.ui", ".hidden", "9f")).isEqualTo("com.test.ui__.hidden-9f")
    }

    @Test
    fun `每次安装的暂存文件名都不一样,上一次的暂存包会被清掉`() {
        val update_dir = tmp.newFolder("files-tagged", "update")
        val first_dir = tmp.newFolder("pack-one")
        val second_dir = tmp.newFolder("pack-two")
        val first = File(first_dir, "demo.apk").apply { writeBytes(byteArrayOf(1)) }
        val second = File(second_dir, "demo.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val staged_first = stage_file_for_plugin_share(first, update_dir, "com.test.ui", tag_each_copy = true)!!
        val staged_second = stage_file_for_plugin_share(second, update_dir, "com.test.ui", tag_each_copy = true)!!

        assertThat(staged_first.name).isNotEqualTo(staged_second.name)
        assertThat(staged_second.readBytes()).isEqualTo(byteArrayOf(1, 2, 3))
        assertThat(update_dir.listFiles()!!.map { it.name }).containsExactly(staged_second.name)
        assertThat(staged_file_tag(File(first_dir, "demo.apk"))).isEqualTo(staged_file_tag(first))
        assertThat(staged_file_tag(second)).isNotEqualTo(staged_file_tag(first))
    }

    @Test
    fun `分享出去的文件名不带标记`() {
        val update_dir = tmp.newFolder("files-share", "update")
        val source = tmp.newFile("demo.apk").apply { writeBytes(byteArrayOf(1)) }

        assertThat(stage_file_for_plugin_share(source, update_dir, "com.test.ui")!!.name).isEqualTo("com.test.ui__demo.apk")
    }
}
