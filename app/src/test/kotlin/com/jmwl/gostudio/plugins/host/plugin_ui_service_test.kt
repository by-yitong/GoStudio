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
}
