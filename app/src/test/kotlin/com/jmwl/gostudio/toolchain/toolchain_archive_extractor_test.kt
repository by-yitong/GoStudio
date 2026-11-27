package com.jmwl.gostudio.toolchain

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class toolchain_archive_extractor_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val mode_exec = 0b111_101_101
    private val mode_plain = 0b100_100_100

    private data class entry_spec(val name: String, val mode: Int, val content: String?)

    private val unix_symlink_flag = 0xA000

    private fun write_tar_gz_with_duplicate_symlinks(file: File): File {
        TarArchiveOutputStream(GZIPOutputStream(FileOutputStream(file))).use { tar ->
            repeat(2) {
                val entry = TarArchiveEntry("top/link", TarArchiveEntry.LF_SYMLINK)
                entry.linkName = "elsewhere"
                tar.putArchiveEntry(entry)
                tar.closeArchiveEntry()
            }
            tar.finish()
        }
        return file
    }

    private fun write_tar_gz(file: File, entries: List<entry_spec>): File {
        TarArchiveOutputStream(GZIPOutputStream(FileOutputStream(file))).use { tar ->
            for (entry in entries) {
                val archive_entry = TarArchiveEntry(entry.name)
                if (entry.content == null) {
                    tar.putArchiveEntry(archive_entry)
                    tar.closeArchiveEntry()
                } else {
                    archive_entry.mode = entry.mode
                    archive_entry.size = entry.content.toByteArray().size.toLong()
                    tar.putArchiveEntry(archive_entry)
                    tar.write(entry.content.toByteArray())
                    tar.closeArchiveEntry()
                }
            }
            tar.finish()
        }
        return file
    }

    private fun write_zip(file: File, entries: List<entry_spec>): File {
        ZipArchiveOutputStream(file).use { zip ->
            for (entry in entries) {
                val archive_entry = ZipArchiveEntry(entry.name)
                if (entry.content == null) {
                    zip.putArchiveEntry(archive_entry)
                    zip.closeArchiveEntry()
                } else {
                    archive_entry.unixMode = entry.mode
                    archive_entry.setSize(entry.content.toByteArray().size.toLong())
                    zip.putArchiveEntry(archive_entry)
                    zip.write(entry.content.toByteArray())
                    zip.closeArchiveEntry()
                }
            }
            zip.finish()
        }
        return file
    }

    private fun new_target(name: String = "toolchain"): File {
        val parent = tmp.newFolder("$name-parent")
        return File(parent, name)
    }

    @Test
    fun `tar gz 正确解出并保留可执行位`() {
        val archive = write_tar_gz(
            tmp.root.resolve("sample.tar.gz"),
            listOf(
                entry_spec("top/bin/run.sh", mode_exec, "#!/bin/sh\necho ok\n"),
                entry_spec("top/lib/", mode_plain, null),
                entry_spec("top/lib/a.txt", mode_plain, "hello")
            )
        )
        val target = new_target()

        toolchain_archive_extractor.extract(archive, target, strip_components = 1)

        val script = File(target, "bin/run.sh")
        assertThat(script.isFile).isTrue()
        assertThat(script.readText()).isEqualTo("#!/bin/sh\necho ok\n")
        assertThat(script.canExecute()).isTrue()
        assertThat(File(target, "lib/a.txt").readText()).isEqualTo("hello")
        assertThat(File(target, "top").exists()).isFalse()
        assertThat(target.parentFile!!.list()!!.toList()).containsExactly("toolchain")
    }

    @Test
    fun `zip 正确解出并保留可执行位`() {
        val archive = write_zip(
            tmp.root.resolve("sample.zip"),
            listOf(
                entry_spec("top/bin/run.sh", mode_exec, "#!/bin/sh\necho ok\n"),
                entry_spec("top/bin/", mode_plain, null),
                entry_spec("top/readme.txt", mode_plain, "readme")
            )
        )
        val target = new_target()

        toolchain_archive_extractor.extract(archive, target, strip_components = 1)

        val script = File(target, "bin/run.sh")
        assertThat(script.isFile).isTrue()
        assertThat(script.readText()).isEqualTo("#!/bin/sh\necho ok\n")
        assertThat(script.canExecute()).isTrue()
        assertThat(File(target, "readme.txt").readText()).isEqualTo("readme")
        assertThat(script.canExecute() && !File(target, "readme.txt").canExecute()).isTrue()
    }

    @Test
    fun `去掉指定的目录层数量正确`() {
        val archive = write_tar_gz(
            tmp.root.resolve("deep.tar.gz"),
            listOf(
                entry_spec("a/b/c/tool", mode_exec, "tool")
            )
        )
        val target = new_target("deep")

        toolchain_archive_extractor.extract(archive, target, strip_components = 2)

        assertThat(File(target, "c/tool").readText()).isEqualTo("tool")

        val target2 = new_target("deep2")
        toolchain_archive_extractor.extract(archive, target2, strip_components = 0)
        assertThat(File(target2, "a/b/c/tool").readText()).isEqualTo("tool")
    }

    @Test
    fun `目标目录已存在时旧内容被整体替换`() {
        val archive = write_tar_gz(
            tmp.root.resolve("over.tar.gz"),
            listOf(entry_spec("top/old.txt", mode_plain, "new"))
        )
        val target = new_target("overwrite")
        target.mkdirs()
        File(target, "stale.txt").writeText("old")

        toolchain_archive_extractor.extract(archive, target, strip_components = 1)

        assertThat(File(target, "old.txt").readText()).isEqualTo("new")
        assertThat(File(target, "stale.txt").exists()).isFalse()
        assertThat(target.parentFile!!.list()!!.filter { it != target.name }).isEmpty()
    }

    @Test
    fun `tar 条目路径含点点时抛异常且目标目录不被破坏`() {
        val archive = write_tar_gz(
            tmp.root.resolve("evil.tar.gz"),
            listOf(
                entry_spec("top/ok.txt", mode_plain, "ok"),
                entry_spec("top/../../../evil.txt", mode_plain, "evil")
            )
        )
        val target = new_target("guard")
        target.mkdirs()
        File(target, "keep.txt").writeText("keep")

        assertThrows(IOException::class.java) {
            toolchain_archive_extractor.extract(archive, target, strip_components = 1)
        }

        assertThat(target.list()!!.toList()).containsExactly("keep.txt")
        assertThat(File(target.parentFile, "evil.txt").exists()).isFalse()
        assertThat(File(target.parentFile!!.parentFile, "evil.txt").exists()).isFalse()
        assertThat(target.parentFile!!.list()!!.filter { it != target.name }).isEmpty()
    }

    @Test
    fun `zip 条目路径含点点时抛异常且目标目录不被破坏`() {
        val archive = write_zip(
            tmp.root.resolve("evil.zip"),
            listOf(entry_spec("../evil.txt", mode_plain, "evil"))
        )
        val target = new_target("guard2")
        target.mkdirs()
        File(target, "keep.txt").writeText("keep")

        assertThrows(IOException::class.java) {
            toolchain_archive_extractor.extract(archive, target, strip_components = 0)
        }

        assertThat(target.list()!!.toList()).containsExactly("keep.txt")
        assertThat(File(target.parentFile, "evil.txt").exists()).isFalse()
    }

    @Test
    fun `tgz 后缀与未压缩 tar 同样支持`() {
        val tgz = write_tar_gz(
            tmp.root.resolve("plain.tgz"),
            listOf(entry_spec("top/x.txt", mode_plain, "x"))
        )
        val target = new_target("tgz")
        toolchain_archive_extractor.extract(tgz, target, strip_components = 1)
        assertThat(File(target, "x.txt").readText()).isEqualTo("x")
    }

    @Test
    fun `zip 条目没有 unix mode 时按文件名回落权限`() {
        val archive = tmp.root.resolve("nomode.zip")
        ZipArchiveOutputStream(archive).use { zip ->
            for (name in listOf("bin/node", "bin/run.sh", "bin/python3.12", "README.txt")) {
                val entry = ZipArchiveEntry(name)
                entry.setSize(1)
                zip.putArchiveEntry(entry)
                zip.write("x".toByteArray())
                zip.closeArchiveEntry()
            }
            zip.putArchiveEntry(ZipArchiveEntry("bin/"))
            zip.closeArchiveEntry()
            zip.finish()
        }
        val target = new_target("nomode")

        toolchain_archive_extractor.extract(archive, target, strip_components = 0)

        assertThat(File(target, "bin/node").canRead()).isTrue()
        assertThat(File(target, "bin/node").canExecute()).isTrue()
        assertThat(File(target, "bin/run.sh").canRead()).isTrue()
        assertThat(File(target, "bin/run.sh").canExecute()).isTrue()
        assertThat(File(target, "bin/python3.12").canRead()).isTrue()
        assertThat(File(target, "bin/python3.12").canExecute()).isTrue()
        assertThat(File(target, "README.txt").canRead()).isTrue()
        assertThat(File(target, "README.txt").canExecute()).isFalse()
    }

    @Test
    fun `mode 回落只作用于缺失权限的条目`() {
        assertThat(effective_unix_mode(0, "bin/node")).isEqualTo(mode_exec)
        assertThat(effective_unix_mode(0, "bin/run.sh")).isEqualTo(mode_exec)
        assertThat(effective_unix_mode(0, "README.txt")).isEqualTo(mode_plain)
        assertThat(effective_unix_mode(mode_plain, "bin/node")).isEqualTo(mode_plain)
    }

    @Test
    fun `mode 回落对 bin 与 sbin 目录下的带点条目默认可执行`() {
        assertThat(effective_unix_mode(0, "tool/bin/python3.12")).isEqualTo(mode_exec)
        assertThat(effective_unix_mode(0, "bin/python3.12")).isEqualTo(mode_exec)
        assertThat(effective_unix_mode(0, "sbin/daemon")).isEqualTo(mode_exec)
        assertThat(effective_unix_mode(0, "tool/sbin/x-loader")).isEqualTo(mode_exec)
        assertThat(effective_unix_mode(0, "lib/libfoo.so.1")).isEqualTo(mode_plain)
        assertThat(effective_unix_mode(0, "bin/docs/readme.txt")).isEqualTo(mode_plain)
    }

    @Test
    fun `zip 软链条目按软链解出而不是普通文件`() {
        val archive = tmp.root.resolve("links.zip")
        ZipArchiveOutputStream(archive).use { zip ->
            val real = ZipArchiveEntry("top/bin/node").apply {
                unixMode = mode_exec
                setSize(2)
            }
            zip.putArchiveEntry(real)
            zip.write("go".toByteArray())
            zip.closeArchiveEntry()
            val link = ZipArchiveEntry("top/bin/nodejs").apply {
                unixMode = unix_symlink_flag or mode_exec
                setSize("node".length.toLong())
            }
            zip.putArchiveEntry(link)
            zip.write("node".toByteArray())
            zip.closeArchiveEntry()
            zip.finish()
        }
        val target = new_target("ziplink")

        toolchain_archive_extractor.extract(archive, target, strip_components = 1)

        val link = File(target, "bin/nodejs")
        assertThat(java.nio.file.Files.isSymbolicLink(link.toPath())).isTrue()
        assertThat(java.nio.file.Files.readSymbolicLink(link.toPath()).toString()).isEqualTo("node")
        assertThat(File(target, "bin/node").isFile).isTrue()
        assertThat(File(target, "bin/nodejs").readText()).isEqualTo("go")
    }

    @Test
    fun `软链创建失败时整次解压失败且目标目录不受影响`() {
        val archive = write_tar_gz_with_duplicate_symlinks(tmp.root.resolve("dup-link.tar.gz"))
        val target = new_target("dup-link")
        target.mkdirs()
        File(target, "keep.txt").writeText("keep")

        assertThrows(IOException::class.java) {
            toolchain_archive_extractor.extract(archive, target, strip_components = 1)
        }

        assertThat(target.list()!!.toList()).containsExactly("keep.txt")
        assertThat(target.parentFile!!.list()!!.filter { it != target.name }).isEmpty()
    }

    @Test
    fun `软链条目先于目录条目出现时自动建父目录`() {
        val archive = tmp.root.resolve("link-first.tar.gz")
        TarArchiveOutputStream(GZIPOutputStream(FileOutputStream(archive))).use { tar ->
            val link = TarArchiveEntry("top/bin/nodejs", TarArchiveEntry.LF_SYMLINK)
            link.linkName = "node"
            tar.putArchiveEntry(link)
            tar.closeArchiveEntry()
            val real = TarArchiveEntry("top/bin/node")
            real.mode = mode_exec
            val bytes = "go".toByteArray()
            real.size = bytes.size.toLong()
            tar.putArchiveEntry(real)
            tar.write(bytes)
            tar.closeArchiveEntry()
            tar.finish()
        }
        val target = new_target("link-first")

        toolchain_archive_extractor.extract(archive, target, strip_components = 1)

        val link = File(target, "bin/nodejs")
        assertThat(java.nio.file.Files.isSymbolicLink(link.toPath())).isTrue()
        assertThat(java.nio.file.Files.readSymbolicLink(link.toPath()).toString()).isEqualTo("node")
        assertThat(File(target, "bin/node").readText()).isEqualTo("go")
    }

    @Test
    fun `未压缩的 tar 文件也能解出`() {
        val archive = tmp.root.resolve("plain.tar")
        TarArchiveOutputStream(FileOutputStream(archive)).use { tar ->
            val entry = TarArchiveEntry("top/x.txt")
            entry.mode = mode_plain
            val bytes = "x".toByteArray()
            entry.size = bytes.size.toLong()
            tar.putArchiveEntry(entry)
            tar.write(bytes)
            tar.closeArchiveEntry()
            tar.finish()
        }
        val target = new_target("plain-tar")

        toolchain_archive_extractor.extract(archive, target, strip_components = 1)

        assertThat(File(target, "x.txt").readText()).isEqualTo("x")
    }

    @Test
    fun `tar 硬链接条目复制出与目标相同的内容`() {
        val archive = tmp.root.resolve("hardlink.tar.gz")
        TarArchiveOutputStream(GZIPOutputStream(FileOutputStream(archive))).use { tar ->
            val real = TarArchiveEntry("top/bin/node")
            real.mode = mode_exec
            val bytes = "go".toByteArray()
            real.size = bytes.size.toLong()
            tar.putArchiveEntry(real)
            tar.write(bytes)
            tar.closeArchiveEntry()
            val link = TarArchiveEntry("top/bin/nodejs", TarArchiveEntry.LF_LINK)
            link.linkName = "top/bin/node"
            link.size = 0
            tar.putArchiveEntry(link)
            tar.closeArchiveEntry()
            tar.finish()
        }
        val target = new_target("hardlink")

        toolchain_archive_extractor.extract(archive, target, strip_components = 1)

        assertThat(File(target, "bin/node").readText()).isEqualTo("go")
        assertThat(File(target, "bin/nodejs").isFile).isTrue()
        assertThat(File(target, "bin/nodejs").readText()).isEqualTo("go")
    }

    @Test
    fun `删除目录时不跟随目录软链`() {
        val outside = tmp.newFolder("outside")
        val victim = File(outside, "precious.txt").apply { writeText("keep") }
        val dir = tmp.newFolder("todelete")
        File(dir, "plain.txt").writeText("x")
        java.nio.file.Files.createSymbolicLink(File(dir, "link").toPath(), outside.toPath())

        val ok = delete_without_following_symlinks(dir)

        assertThat(ok).isTrue()
        assertThat(dir.exists()).isFalse()
        assertThat(victim.exists()).isTrue()
        assertThat(victim.readText()).isEqualTo("keep")
    }

    @Test
    fun `不支持的压缩包格式抛异常`() {
        val archive = tmp.root.resolve("mystery.rar").apply { writeText("not an archive") }
        val target = new_target("rar")
        assertThrows(IOException::class.java) {
            toolchain_archive_extractor.extract(archive, target, strip_components = 0)
        }
        assertThat(target.exists()).isFalse()
    }
}
