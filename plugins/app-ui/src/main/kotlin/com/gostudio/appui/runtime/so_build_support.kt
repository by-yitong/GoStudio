package com.gostudio.appui.runtime

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.GZIPInputStream

object so_build_support {

    const val SYSROOT_GUEST_DIR = "/home/gostudio/.ndk-sysroot"

    const val ZIG_CACHE_HOST_DIR_NAME = ".cache/zig"

    const val ZIG_TOOLCHAIN_ID = "zig"

    const val SYSROOT_TOOLCHAIN_ID = "ndk-sysroot"

    const val SO_OUTPUT_NAME = "libgobin.so"

    fun sysroot_is_ready(dir: File): Boolean =
        File(dir, ".extracted-ok").isFile && File(dir, "usr/include").isDirectory

    fun decompress_if_gzip(input: InputStream): InputStream {
        val pushback = PushbackInputStream(input, 2)
        val head = ByteArray(2)
        var n = 0
        while (n < 2) {
            val read = pushback.read(head, n, 2 - n)
            if (read < 0) break
            n += read
        }
        pushback.unread(head, 0, n)
        return if (n == 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()) {
            GZIPInputStream(pushback)
        } else {
            pushback
        }
    }

    fun extract_sysroot_tarball(tar_input: InputStream, target_dir: File) {
        val canonical_root = target_dir.canonicalFile
        TarArchiveInputStream(tar_input).use { tar ->
            while (true) {
                val entry: TarArchiveEntry = tar.nextEntry ?: break
                if (!is_safe_tar_entry(entry.name)) {
                    error("sysroot 包内路径不安全，拒绝解压: ${entry.name}")
                }
                val out = File(canonical_root, entry.name.replace('\\', '/'))
                if (!out.canonicalFile.path.startsWith(canonical_root.path + File.separator)) {
                    error("sysroot 包内路径越界，拒绝解压: ${entry.name}")
                }
                when {
                    entry.isDirectory -> out.mkdirs()
                    entry.isSymbolicLink || entry.isLink ->
                        error("sysroot 包内含链接条目，拒绝解压: ${entry.name}")
                    else -> {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { file -> tar.copyTo(file) }
                    }
                }
            }
        }
    }

    fun is_safe_tar_entry(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.startsWith("/") || name.startsWith("\\")) return false
        if (Regex("^[A-Za-z]:").containsMatchIn(name)) return false
        return name.replace('\\', '/').split('/').none { it == ".." }
    }

    fun cgo_build_environment(
        sysroot_guest_dir: String,
        zig_cache_guest_dir: String
    ): Map<String, String> {
        val lib_dir = "$sysroot_guest_dir/usr/lib/aarch64-linux-android"
        return linkedMapOf(
            "CGO_ENABLED" to "1",
            "CC" to "zig cc -target aarch64-linux-android -fno-sanitize=undefined",
            "CGO_CFLAGS" to (
                "-isystem $sysroot_guest_dir/usr/include" +
                    " -isystem $sysroot_guest_dir/usr/include/aarch64-linux-android"
                ),
            "CGO_LDFLAGS" to (
                "-nostdlib -L$lib_dir" +
                    " $lib_dir/libc.so $lib_dir/libdl.so $lib_dir/libm.so $lib_dir/liblog.so"
                ),
            "ZIG_GLOBAL_CACHE_DIR" to zig_cache_guest_dir
        )
    }

    fun append_build_tag(existing: String, tag: String): String {
        val tags = existing.split(',', ' ', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (tag !in tags) tags.add(tag)
        return tags.joinToString(",")
    }
}
