package com.jmwl.gostudio.toolchain

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.Locale
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.tukaani.xz.XZInputStream

object toolchain_archive_extractor {

    fun extract(archive: File, target_dir: File, strip_components: Int) {
        val parent = target_dir.parentFile ?: throw IOException("目标目录缺少父目录: $target_dir")
        val staging_dir = File(parent, "${target_dir.name}.staging-${System.nanoTime()}")
        val backup_dir = File(parent, "${target_dir.name}.old-${System.nanoTime()}")
        var backup_moved_aside = false
        try {
            parent.mkdirs()
            delete_without_following_symlinks(staging_dir)
            delete_without_following_symlinks(backup_dir)
            if (!staging_dir.mkdirs()) throw IOException("无法创建解压临时目录: $staging_dir")
            extract_into(archive, staging_dir, strip_components)
            if (target_dir.exists()) {
                if (!target_dir.renameTo(backup_dir)) {
                    throw IOException("无法备份已存在的目标目录: $target_dir")
                }
                backup_moved_aside = true
            }
            if (!staging_dir.renameTo(target_dir)) {
                throw IOException("无法把解压结果移动到目标目录: $target_dir")
            }
            backup_moved_aside = false
            delete_without_following_symlinks(backup_dir)
        } catch (e: Exception) {
            if (backup_moved_aside && !target_dir.exists()) {
                backup_dir.renameTo(target_dir)
            }
            delete_without_following_symlinks(staging_dir)
            throw e
        }
    }

    private fun extract_into(archive: File, staging_dir: File, strip_components: Int) {
        val name = archive.name.lowercase(Locale.US)
        when {
            name.endsWith(".zip") -> extract_zip(archive, staging_dir, strip_components)
            name.endsWith(".tar.gz") || name.endsWith(".tgz") ||
                name.endsWith(".tar.xz") || name.endsWith(".txz") ||
                name.endsWith(".tar") -> extract_tar(archive, staging_dir, strip_components)
            else -> throw IOException("不支持的压缩包格式: ${archive.name}")
        }
    }

    private fun extract_tar(archive: File, staging_dir: File, strip_components: Int) {
        open_tar_stream(archive).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                val relative = strip_entry_path(entry.name, strip_components) ?: continue
                val target = safe_entry_file(staging_dir, relative)
                when {
                    entry.isDirectory -> target.mkdirs()
                    entry.isSymbolicLink -> create_symlink(staging_dir, target, entry.linkName)
                    entry.isLink -> write_hard_link(staging_dir, target, entry.linkName, strip_components, input, entry)
                    else -> write_entry_file(input, target, entry.mode, entry.name)
                }
            }
        }
    }

    private fun extract_zip(archive: File, staging_dir: File, strip_components: Int) {
        ZipFile.builder().setFile(archive).get().use { zip ->
            val entries = zip.entries
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val relative = strip_entry_path(entry.name, strip_components) ?: continue
                val target = safe_entry_file(staging_dir, relative)
                if (entry.isDirectory) {
                    target.mkdirs()
                    continue
                }
                if (entry.isUnixSymlink) {
                    val link_name = zip.getInputStream(entry).use { input -> input.readBytes().toString(Charsets.UTF_8) }
                    create_symlink(staging_dir, target, link_name)
                    continue
                }
                zip.getInputStream(entry).use { input ->
                    write_entry_file(input, target, entry.unixMode, entry.name)
                }
            }
        }
    }

    private fun write_entry_file(input: InputStream, target: File, mode: Int, entry_name: String) {
        target.parentFile?.mkdirs()
        target.outputStream().buffered().use { output -> input.copyTo(output) }
        val effective = effective_unix_mode(mode, entry_name)
        target.setReadable(effective and 0b100_000_000 != 0, false)
        target.setWritable(effective and 0b010_000_000 != 0, true)
        target.setExecutable(effective and 0b001_000_000 != 0, false)
    }

    private fun open_tar_stream(archive: File): TarArchiveInputStream {
        val raw = archive.inputStream().buffered()
        val name = archive.name.lowercase(Locale.US)
        val decompressed: InputStream = when {
            name.endsWith(".tar.xz") || name.endsWith(".txz") -> XZInputStream(raw)
            name.endsWith(".tar.gz") || name.endsWith(".tgz") -> GZIPInputStream(raw)
            else -> raw
        }
        return TarArchiveInputStream(decompressed)
    }

    private fun strip_entry_path(name: String, strip_components: Int): String? {
        val segments = name.replace('\\', '/')
            .split('/')
            .filter { it.isNotEmpty() && it != "." }
        val stripped = segments.drop(strip_components.coerceAtLeast(0))
        if (stripped.isEmpty()) return null
        if (stripped.any { it == ".." }) throw IOException("压缩包条目路径非法: $name")
        return stripped.joinToString("/")
    }

    private fun safe_entry_file(root: File, relative: String): File {
        val target = File(root, relative)
        val canonical_root = root.canonicalFile
        val canonical = target.canonicalFile
        if (canonical != canonical_root && !canonical.path.startsWith(canonical_root.path + File.separator)) {
            throw IOException("压缩包条目逃逸目标目录: $relative")
        }
        return target
    }

    private fun write_hard_link(
        root: File,
        target: File,
        link_name: String,
        strip_components: Int,
        input: InputStream,
        entry: org.apache.commons.compress.archivers.tar.TarArchiveEntry
    ) {
        val relative = strip_entry_path(link_name, strip_components)
        val linked = relative?.let { safe_entry_file(root, it) }
        if (linked != null && linked.isFile) {
            target.parentFile?.mkdirs()
            val created = runCatching { Files.createLink(target.toPath(), linked.toPath()) }.isSuccess
            if (created) return
            linked.copyTo(target, overwrite = true)
            return
        }
        write_entry_file(input, target, entry.mode, entry.name)
    }

    private fun create_symlink(root: File, target: File, link_name: String) {
        if (link_name.isBlank()) throw IOException("压缩包软链条目缺少链接目标")
        target.parentFile?.mkdirs()
        val link_target = if (File(link_name).isAbsolute) {
            val inside = File(root, link_name.trimStart('/'))
            if (inside.exists()) {
                (target.parentFile ?: root).toPath().relativize(inside.toPath()).toFile()
            } else {
                File(link_name)
            }
        } else {
            File(link_name)
        }
        try {
            Files.createSymbolicLink(target.toPath(), link_target.toPath())
        } catch (e: IOException) {
            throw IOException("创建软链接失败: $link_name -> $link_target", e)
        }
    }
}

internal fun effective_unix_mode(mode: Int, entry_name: String): Int {
    if (mode != 0) return mode
    val name = entry_name.substringAfterLast('/').substringAfterLast('\\')
    val directory = entry_name.substringBeforeLast('/').substringBeforeLast('\\')
    val executable_by_directory = directory == "bin" || directory == "sbin" ||
        directory.endsWith("/bin") || directory.endsWith("/sbin")
    return if (!name.contains('.') || name.endsWith(".sh") || executable_by_directory) {
        0b111_101_101
    } else {
        0b100_100_100
    }
}

internal fun delete_without_following_symlinks(file: File): Boolean {
    if (Files.isSymbolicLink(file.toPath())) {
        return runCatching { Files.delete(file.toPath()) }.isSuccess
    }
    if (file.isDirectory) {
        file.listFiles()?.forEach { if (!delete_without_following_symlinks(it)) return false }
    }
    return runCatching { Files.deleteIfExists(file.toPath()) }.getOrDefault(false)
}
