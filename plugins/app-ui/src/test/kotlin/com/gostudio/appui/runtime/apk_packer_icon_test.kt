package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.zip.ZipFile
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class apk_packer_icon_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val assets = File("plugin-assets")
    private fun custom_icon_bytes(): ByteArray = ByteArray(300) { index -> (index * 7 % 251).toByte() }

    private fun png_dimensions(bytes: ByteArray): Pair<Int, Int> {
        val width = ((bytes[16].toInt() and 0xFF) shl 24) or ((bytes[17].toInt() and 0xFF) shl 16) or
            ((bytes[18].toInt() and 0xFF) shl 8) or (bytes[19].toInt() and 0xFF)
        val height = ((bytes[20].toInt() and 0xFF) shl 24) or ((bytes[21].toInt() and 0xFF) shl 16) or
            ((bytes[22].toInt() and 0xFF) shl 8) or (bytes[23].toInt() and 0xFF)
        return width to height
    }

    private fun pack_with(icon: File?): File {
        val output = File(tmp.newFolder("out"), "demo.apk")
        val result = apk_packer.pack(
            work_dir = tmp.newFolder("work"),
            assets_dir = assets,
            layout_file = File(assets, "template/layout.xml"),
            binary_file = tmp.newFile("libgobin.so").apply { writeBytes(ByteArray(64) { 1 }) },
            output_apk = output,
            app_name = "我的应用",
            package_name = "com.gs.app12345",
            version_name = "1.0",
            version_code = 3,
            icon_file = icon
        )
        return result.getOrThrow()
    }

    private fun entry_bytes(apk: File, name: String): ByteArray =
        ZipFile(apk).use { zip -> zip.getInputStream(zip.getEntry(name)).readBytes() }

    @Test
    fun `自定义图标会替换掉壳里全部启动图标条目`() {
        val icon = tmp.newFile("icon.png").apply { writeBytes(custom_icon_bytes()) }

        val packed = pack_with(icon)

        val entries = ZipFile(packed).use { it.entries().asSequence().map { entry -> entry.name }.toSet() }
        val launcher_entries = resource_table.launcher_icon_entries(packed)
        assertThat(launcher_entries).hasSize(10)
        assertThat(entries).containsAtLeastElementsIn(launcher_entries)
        val expected = custom_icon_bytes()
        for (name in launcher_entries) {
            assertThat(entry_bytes(packed, name)).isEqualTo(expected)
        }
    }

    @Test
    fun `不传图标时启动图标保持壳里的原图`() {
        val packed = pack_with(icon = null)
        val shell_icon = entry_bytes(File(assets, "apkpack/shell-template.apk"), "res/9w.png")

        assertThat(entry_bytes(packed, "res/9w.png")).isEqualTo(shell_icon)
    }

    @Test
    fun `模板自带的默认图标就是壳里的安卓图标`() {
        val template_icon = File(assets, "template/icon.png").readBytes()
        val shell_icon = entry_bytes(File(assets, "apkpack/shell-template.apk"), "res/o-.png")

        assertThat(template_icon).isEqualTo(shell_icon)
        assertThat(png_dimensions(template_icon)).isEqualTo(192 to 192)
    }
}
