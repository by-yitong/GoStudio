package com.jmwl.gostudio.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * so 打包支撑纯函数回归：
 * - tar 条目路径安全校验（zip-slip 防护）与真实 sysroot 资产解压；
 * - sysroot 完成标记判定（半成品目录不算就绪）；
 * - cgo 交叉编译环境变量配方锁定（zig cc、-nostdlib、禁止 -l 与 crt*.o）；
 * - -tags 合并（用户 tags 与 so 标签合为单个参数）。
 */
class so_build_support_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `safe tar entries accept normal relative paths`() {
        assertThat(so_build_support.is_safe_tar_entry("usr/include/stdio.h")).isTrue()
        assertThat(so_build_support.is_safe_tar_entry("usr/lib/aarch64-linux-android/libc.so")).isTrue()
    }

    @Test
    fun `unsafe tar entries are rejected`() {
        // 绝对路径 / 盘符 / .. 段 / 空名，任一出现都不得解压
        assertThat(so_build_support.is_safe_tar_entry("/etc/passwd")).isFalse()
        assertThat(so_build_support.is_safe_tar_entry("\\etc\\passwd")).isFalse()
        assertThat(so_build_support.is_safe_tar_entry("C:\\windows\\evil")).isFalse()
        assertThat(so_build_support.is_safe_tar_entry("../evil")).isFalse()
        assertThat(so_build_support.is_safe_tar_entry("usr/include/../../evil")).isFalse()
        assertThat(so_build_support.is_safe_tar_entry("")).isFalse()
        assertThat(so_build_support.is_safe_tar_entry("   ")).isFalse()
    }

    @Test
    fun `sysroot needs marker file and usr include directory`() {
        val empty_dir = tmp.newFolder("empty")
        assertThat(so_build_support.sysroot_is_ready(empty_dir)).isFalse()

        // 半成品：解压出了目录结构但没写完成标记
        val partial = tmp.newFolder("partial")
        File(partial, "usr/include").mkdirs()
        assertThat(so_build_support.sysroot_is_ready(partial)).isFalse()

        // 只有标记没有内容同样不算（标记被删/目录被清的场景）
        val marker_only = tmp.newFolder("marker-only")
        File(marker_only, ".extracted-ok").writeText("ok")
        assertThat(so_build_support.sysroot_is_ready(marker_only)).isFalse()

        val ready = tmp.newFolder("ready")
        File(ready, "usr/include").mkdirs()
        File(ready, ".extracted-ok").writeText("ok")
        assertThat(so_build_support.sysroot_is_ready(ready)).isTrue()
    }

    @Test
    fun `real sysroot asset extracts with expected layout`() {
        // 与线上资产同源：包内前缀 usr/，含 NDK 头文件与 4 个 stub .so
        val asset = File("src/main/assets/apkpack/ndk-sysroot.tar.gz")
        org.junit.Assume.assumeTrue(asset.isFile)

        val target = tmp.newFolder("sysroot")
        asset.inputStream().use { input ->
            so_build_support.extract_sysroot_tarball(GZIPInputStream(input), target)
        }

        assertThat(File(target, "usr/include").isDirectory).isTrue()
        val lib_dir = File(target, "usr/lib/aarch64-linux-android")
        for (lib in listOf("libc.so", "libdl.so", "libm.so", "liblog.so")) {
            assertThat(File(lib_dir, lib).isFile).isTrue()
        }
    }

    @Test
    fun `plain tar asset extracts too (aapt2 gunzips gz assets)`() {
        // AAPT2 会把 .gz 结尾的 assets 自动解压成裸 tar，APK 内资产是未压缩形态；
        // 嗅探 + 裸 tar 路径必须同样能解
        val asset = File("src/main/assets/apkpack/ndk-sysroot.tar.gz")
        org.junit.Assume.assumeTrue(asset.isFile)

        val target = tmp.newFolder("sysroot-plain")
        asset.inputStream().use { input ->
            so_build_support.extract_sysroot_tarball(
                so_build_support.decompress_if_gzip(input), target
            )
        }
        assertThat(File(target, "usr/include").isDirectory).isTrue()
        assertThat(File(target, "usr/lib/aarch64-linux-android/libc.so").isFile).isTrue()
    }

    @Test
    fun `gzip sniffer detects gzip and passes plain streams through`() {
        val gz = gzip(minimal_tar("usr/a.txt", "hi"))
        assertThat(
            so_build_support.decompress_if_gzip(ByteArrayInputStream(gz)) is GZIPInputStream
        ).isTrue()

        val plain = minimal_tar("usr/a.txt", "hi")
        val sniffed = so_build_support.decompress_if_gzip(ByteArrayInputStream(plain))
        assertThat(sniffed.read()).isEqualTo(plain[0].toInt() and 0xff)

        // 空/单字节流不炸
        so_build_support.decompress_if_gzip(ByteArrayInputStream(ByteArray(0))).close()
        so_build_support.decompress_if_gzip(ByteArrayInputStream(byteArrayOf(0x1f))).close()
    }

    @Test
    fun `tarball entry escaping target directory is rejected`() {
        val evil = gzip(minimal_tar("../evil.txt", "boom"))
        val target = tmp.newFolder("victim")
        val thrown = try {
            so_build_support.extract_sysroot_tarball(GZIPInputStream(ByteArrayInputStream(evil)), target)
            null
        } catch (e: IllegalStateException) {
            e
        }
        assertThat(thrown).isNotNull()
        // 目标目录外不能出现任何文件
        assertThat(File(target.parentFile, "evil.txt").exists()).isFalse()
    }

    @Test
    fun `cgo environment locks in the zig cross compile recipe`() {
        val env = so_build_support.cgo_build_environment(
            sysroot_guest_dir = "/home/gostudio/.ndk-sysroot",
            zig_cache_guest_dir = "/home/gostudio/.cache/zig"
        )

        assertThat(env["CGO_ENABLED"]).isEqualTo("1")
        assertThat(env["CC"]).isEqualTo("zig cc -target aarch64-linux-android -fno-sanitize=undefined")
        assertThat(env["ZIG_GLOBAL_CACHE_DIR"]).isEqualTo("/home/gostudio/.cache/zig")

        val cflags = env["CGO_CFLAGS"]!!
        assertThat(cflags).contains("-isystem /home/gostudio/.ndk-sysroot/usr/include")
        assertThat(cflags).contains("-isystem /home/gostudio/.ndk-sysroot/usr/include/aarch64-linux-android")

        // 配方红线：-lc/-llog 会让 zig 试图自供 libc 而报错；crt*.o 会因 go 重复传
        // CGO_LDFLAGS 导致 duplicate symbol。均不得出现在链接参数里
        val ldflags = env["CGO_LDFLAGS"]!!
        assertThat(ldflags).startsWith("-nostdlib")
        assertThat(Regex("\\s-l[a-zA-Z]").containsMatchIn(ldflags)).isFalse()
        assertThat(ldflags).doesNotContain("crtbegin_so")
        assertThat(ldflags).doesNotContain("crtend_so")
        val lib_dir = "/home/gostudio/.ndk-sysroot/usr/lib/aarch64-linux-android"
        for (lib in listOf("libc.so", "libdl.so", "libm.so", "liblog.so")) {
            assertThat(ldflags).contains("$lib_dir/$lib")
        }
        assertThat(ldflags).contains("-L$lib_dir")
    }

    @Test
    fun `build tags merge with so tag into single argument`() {
        assertThat(so_build_support.append_build_tag("", "so")).isEqualTo("so")
        assertThat(so_build_support.append_build_tag("foo", "so")).isEqualTo("foo,so")
        assertThat(so_build_support.append_build_tag("foo,so", "so")).isEqualTo("foo,so")
        assertThat(so_build_support.append_build_tag("foo bar", "so")).isEqualTo("foo,bar,so")
        assertThat(so_build_support.append_build_tag("foo,,bar", "so")).isEqualTo("foo,bar,so")
    }

    /** 手工构造单文件 ustar（不用 TarArchiveOutputStream：它运行期依赖 commons-codec，单测 classpath 没有）。 */
    private fun minimal_tar(name: String, content: String): ByteArray {
        val data = content.toByteArray()
        val header = ByteArray(512)
        name.toByteArray().copyInto(header, 0)
        "0000644\u0000".toByteArray().copyInto(header, 100)
        "0000000\u0000".toByteArray().copyInto(header, 108)
        "0000000\u0000".toByteArray().copyInto(header, 116)
        String.format("%011o\u0000", data.size).toByteArray().copyInto(header, 124)
        "00000000000\u0000".toByteArray().copyInto(header, 136)
        java.util.Arrays.fill(header, 148, 156, ' '.code.toByte()) // checksum 计算前置空格
        header[156] = '0'.code.toByte()                            // typeflag: 普通文件
        "ustar\u0000".toByteArray().copyInto(header, 257)
        "00".toByteArray().copyInto(header, 263)
        val checksum = header.sumOf { it.toUByte().toInt() }
        String.format("%06o\u0000 ", checksum).toByteArray().copyInto(header, 148)

        val padded_data = data + ByteArray((512 - data.size % 512) % 512)
        return header + padded_data + ByteArray(1024) // 末尾两块全零 = 结束
    }

    private fun gzip(raw: ByteArray): ByteArray {
        val buffer = ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(buffer).use { it.write(raw) }
        return buffer.toByteArray()
    }
}
