package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class project_template_images_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `缩放后短边等于目标尺寸且保持宽高比`() {
        assertThat(scaled_size(4000, 3000, 192)).isEqualTo(256 to 192)
        assertThat(scaled_size(3000, 4000, 192)).isEqualTo(192 to 256)
        assertThat(scaled_size(100, 100, 192)).isEqualTo(192 to 192)
    }

    @Test
    fun `缩放的取整不会把短边压到目标尺寸以下`() {
        val (width, height) = scaled_size(999, 1000, 192)

        assertThat(minOf(width, height)).isAtLeast(192)
    }

    @Test
    fun `尺寸未知时按正方形目标尺寸处理`() {
        assertThat(scaled_size(0, 10, 192)).isEqualTo(192 to 192)
        assertThat(scaled_size(-1, -1, 192)).isEqualTo(192 to 192)
    }

    @Test
    fun `居中裁出正方形`() {
        assertThat(square_crop_bounds(256, 192)).asList().containsExactly(32, 0, 192, 192).inOrder()
        assertThat(square_crop_bounds(192, 256)).asList().containsExactly(0, 32, 192, 192).inOrder()
        assertThat(square_crop_bounds(192, 192)).asList().containsExactly(0, 0, 192, 192).inOrder()
        assertThat(square_crop_bounds(100, 50)).asList().containsExactly(25, 0, 50, 50).inOrder()
    }

    @Test
    fun `降采样倍数取不超过短边的最大 2 的幂`() {
        assertThat(sample_size_for(4000, 192)).isEqualTo(16)
        assertThat(sample_size_for(4000, 256)).isEqualTo(8)
        assertThat(sample_size_for(300, 192)).isEqualTo(1)
        assertThat(sample_size_for(384, 192)).isEqualTo(2)
        assertThat(sample_size_for(383, 192)).isEqualTo(1)
    }

    @Test
    fun `EXIF 方向换算成需要旋转的角度`() {
        assertThat(exif_rotation_degrees(orientation_normal)).isEqualTo(0)
        assertThat(exif_rotation_degrees(3)).isEqualTo(180)
        assertThat(exif_rotation_degrees(6)).isEqualTo(90)
        assertThat(exif_rotation_degrees(8)).isEqualTo(270)
        assertThat(exif_rotation_degrees(0)).isEqualTo(0)
        assertThat(exif_rotation_degrees(99)).isEqualTo(0)
    }

    @Test
    fun `从 JPEG 的 EXIF 段读出方向，大小端都认`() {
        assertThat(jpeg_exif_orientation(jpeg_with_exif(little_endian = true, orientation = 6))).isEqualTo(6)
        assertThat(jpeg_exif_orientation(jpeg_with_exif(little_endian = false, orientation = 8))).isEqualTo(8)
        assertThat(jpeg_exif_orientation(jpeg_with_exif(little_endian = true, orientation = 3))).isEqualTo(3)
        assertThat(jpeg_exif_orientation(jpeg_with_exif(little_endian = true, orientation = 0))).isEqualTo(orientation_normal)
    }

    @Test
    fun `没有 EXIF 或数据残缺时方向按正常处理`() {
        assertThat(jpeg_exif_orientation(ByteArray(0))).isEqualTo(orientation_normal)
        assertThat(jpeg_exif_orientation("not a jpeg at all".toByteArray())).isEqualTo(orientation_normal)
        assertThat(jpeg_exif_orientation(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10))).isEqualTo(orientation_normal)
        val full = jpeg_with_exif(little_endian = true, orientation = 6)
        assertThat(jpeg_exif_orientation(full.copyOf(20))).isEqualTo(orientation_normal)
        assertThat(jpeg_exif_orientation(full.copyOf(36))).isEqualTo(orientation_normal)
    }

    private fun jpeg_with_exif(little_endian: Boolean, orientation: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xFF); out.write(0xD8)
        out.write(0xFF); out.write(0xE0); out.write(0x00); out.write(0x02)
        out.write(0xFF); out.write(0xE1)
        val tiff = ByteArrayOutputStream()
        tiff.write(if (little_endian) 'I'.code else 'M'.code)
        tiff.write(if (little_endian) 'I'.code else 'M'.code)
        write_u16(tiff, little_endian, 0x2A)
        write_u32(tiff, little_endian, 8)
        write_u16(tiff, little_endian, 1)
        write_u16(tiff, little_endian, 0x0112)
        write_u16(tiff, little_endian, 3)
        write_u32(tiff, little_endian, 1)
        write_u16(tiff, little_endian, orientation)
        write_u16(tiff, little_endian, 0)
        val exif = ByteArray(6)
        "Exif".toByteArray(Charsets.US_ASCII).copyInto(exif)
        val payload = exif + tiff.toByteArray()
        write_u16(out, little_endian = false, payload.size + 2)
        out.write(payload)
        out.write(0xFF); out.write(0xDA); out.write(0x00); out.write(0x08)
        out.write(ByteArray(4))
        return out.toByteArray()
    }

    private fun write_u16(out: ByteArrayOutputStream, little_endian: Boolean, value: Int) {
        if (little_endian) {
            out.write(value and 0xFF); out.write((value shr 8) and 0xFF)
        } else {
            out.write((value shr 8) and 0xFF); out.write(value and 0xFF)
        }
    }

    private fun write_u32(out: ByteArrayOutputStream, little_endian: Boolean, value: Int) {
        val order = if (little_endian) intArrayOf(0, 8, 16, 24) else intArrayOf(24, 16, 8, 0)
        for (shift in order) out.write((value shr shift) and 0xFF)
    }

    @Test
    fun `图片目标路径只允许落在项目目录里`() {
        val root = tmp.newFolder("我的应用")

        assertThat(project_manager.image_target_within(root, "icon.png")).isEqualTo(File(root, "icon.png"))
        assertThat(project_manager.image_target_within(root, "images/icon.png")).isEqualTo(File(root, "images/icon.png"))
        assertThat(project_manager.image_target_within(root, "../icon.png")).isNull()
        assertThat(project_manager.image_target_within(root, "images/../../icon.png")).isNull()
        assertThat(project_manager.image_target_within(root, "")).isNull()
        assertThat(project_manager.image_target_within(root, null)).isNull()
        assertThat(project_manager.image_target_within(root, "a/../../b.png")).isNull()
    }
}
