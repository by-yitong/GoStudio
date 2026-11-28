package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.zip.ZipFile
import org.junit.Test

class resource_table_test {

    private fun shell_apk(): File = File("plugin-assets/apkpack/shell-template.apk")

    private fun shell_arsc(): ByteArray =
        ZipFile(shell_apk()).use { zip ->
            zip.getInputStream(zip.getEntry("resources.arsc")).readBytes()
        }

    private fun shell_entries(): Set<String> =
        ZipFile(shell_apk()).use { zip ->
            zip.entries().asSequence().map { it.name }.toSet()
        }

    @Test
    fun `按资源表找到启动图标在各密度下的文件名`() {
        val arsc = shell_arsc()

        val launcher = resource_table.file_paths_of(arsc, "mipmap", "ic_launcher")

        assertThat(launcher).containsExactly("res/9w.png", "res/yn.png", "res/FS.png", "res/RJ.png", "res/o-.png")
        val round = resource_table.file_paths_of(arsc, "mipmap", "ic_launcher_round")
        assertThat(round).hasSize(5)
        assertThat(round).containsNoneIn(launcher)
        assertThat(shell_entries()).containsAtLeastElementsIn(resource_table.launcher_icon_paths(arsc))
    }

    @Test
    fun `启动图标集合不包含前景图`() {
        val foreground = resource_table.file_paths_of(shell_arsc(), "mipmap", "ic_launcher_foreground")

        assertThat(foreground).isNotEmpty()
        assertThat(resource_table.launcher_icon_paths(shell_arsc())).containsNoneIn(foreground)
    }

    @Test
    fun `资源表里没有的类型或键返回空集合`() {
        val arsc = shell_arsc()

        assertThat(resource_table.file_paths_of(arsc, "mipmap", "not_there")).isEmpty()
        assertThat(resource_table.file_paths_of(arsc, "nodpi", "ic_launcher")).isEmpty()
        assertThat(resource_table.file_paths_of(arsc, "drawable", "ic_launcher_background")).isNotEmpty()
    }

    @Test
    fun `残缺或不是资源表的字节返回空集合而不抛异常`() {
        val arsc = shell_arsc()
        val not_a_table = arsc.clone().also { it[0] = 0x7f; it[1] = 0x7f }

        assertThat(resource_table.file_paths_of(ByteArray(0), "mipmap", "ic_launcher")).isEmpty()
        assertThat(resource_table.file_paths_of("hello".toByteArray(), "mipmap", "ic_launcher")).isEmpty()
        assertThat(resource_table.file_paths_of(arsc.copyOf(2000), "mipmap", "ic_launcher")).isEmpty()
        assertThat(resource_table.file_paths_of(not_a_table, "mipmap", "ic_launcher")).isEmpty()
        assertThat(resource_table.launcher_icon_paths(ByteArray(16))).isEmpty()
    }

    @Test
    fun `APK 的启动图标条目按资源表取名`() {
        val arsc = shell_arsc()
        val expected = resource_table.file_paths_of(arsc, "mipmap", "ic_launcher") +
            resource_table.file_paths_of(arsc, "mipmap", "ic_launcher_round")

        assertThat(resource_table.launcher_icon_entries(shell_apk())).containsExactlyElementsIn(expected)
    }

    @Test
    fun `没有资源表的 APK 退回标准图标文件名`() {
        val legacy_apk = File.createTempFile("legacy-icon", ".apk", null).apply {
            deleteOnExit()
            java.util.zip.ZipOutputStream(outputStream().buffered()).use { zip ->
                listOf("res/mipmap-mdpi/ic_launcher.png", "res/mipmap-xhdpi/ic_launcher.png",
                    "res/mipmap-xhdpi/ic_launcher_round.png", "res/mipmap-xhdpi/other.png").forEach { name ->
                    zip.putNextEntry(java.util.zip.ZipEntry(name))
                    zip.write(byteArrayOf(1))
                    zip.closeEntry()
                }
            }
        }

        assertThat(resource_table.launcher_icon_entries(legacy_apk)).containsExactly(
            "res/mipmap-mdpi/ic_launcher.png",
            "res/mipmap-xhdpi/ic_launcher.png",
            "res/mipmap-xhdpi/ic_launcher_round.png"
        )
    }
}
