package com.jmwl.gostudio.lsp

import java.io.File

object guest_paths {

    private val stdlib_roots = listOf("/usr/lib/go/src/", "/usr/local/go/src/")
    private val module_cache_root = "/home/go/pkg/mod/"

    fun host_file(guest_path: String, files_dir: File): File? {
        val path = guest_path.removePrefix("file://")
        if (!path.startsWith("/")) return null
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.any { it == ".." }) return null
        val relative = when (parts.firstOrNull()) {
            "home" -> "home/" + parts.drop(1).joinToString("/")
            else -> "home/gostudio/alpine-rootfs/" + parts.joinToString("/")
        }.trimEnd('/')
        return File(files_dir.absoluteFile, relative).takeIf { it.exists() }
    }

    fun guest_path(host_file: File, files_dir: File): String? {
        val root = files_dir.absoluteFile
        val file = host_file.absoluteFile
        if (!file.path.startsWith(root.path + File.separator)) return null
        val parts = file.path.removePrefix(root.path + File.separator).split(File.separatorChar).filter { it.isNotEmpty() }
        return when {
            parts.take(3) == listOf("home", "gostudio", "alpine-rootfs") -> "/" + parts.drop(3).joinToString("/")
            parts.take(3) == listOf("home", "go", "pkg") -> "/" + parts.joinToString("/")
            else -> null
        }
    }

    fun describe(guest_path: String): String {
        val stdlib_root = stdlib_roots.firstOrNull { guest_path.startsWith(it) }
        if (stdlib_root != null) return "标准库 " + guest_path.removePrefix(stdlib_root)
        if (!guest_path.startsWith(module_cache_root)) return guest_path
        val segments = guest_path.removePrefix(module_cache_root).split('/').toMutableList()
        val version_index = segments.indexOfFirst { it.contains('@') }
        if (version_index >= 0) {
            segments[version_index] = segments[version_index].replace('@', ' ')
        }
        return "依赖 " + segments.joinToString("/")
    }
}
