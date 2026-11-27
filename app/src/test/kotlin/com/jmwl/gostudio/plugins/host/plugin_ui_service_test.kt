package com.jmwl.gostudio.plugins.host

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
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

        val staged = shared!!
        assertThat(staged.parentFile).isEqualTo(File(files_dir, "update"))
        assertThat(staged.readBytes()).isEqualTo(byteArrayOf(7, 8))
        assertThat(shared_mime).isEqualTo("application/vnd.android.package-archive")
    }

    @Test
    fun `staging 覆盖同名旧文件`() {
        val update_dir = tmp.newFolder("files", "update")
        val old = File(update_dir, "demo.apk")
        old.writeBytes(byteArrayOf(0))
        val source = tmp.newFile("demo.apk").apply { writeBytes(byteArrayOf(1, 1)) }

        val staged = stage_file_for_plugin_share(source, update_dir)

        assertThat(staged).isNotNull()
        assertThat(staged!!.readBytes()).isEqualTo(byteArrayOf(1, 1))
    }
}
