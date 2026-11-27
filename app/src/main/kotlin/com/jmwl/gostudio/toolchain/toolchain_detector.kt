package com.jmwl.gostudio.toolchain

import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_detect_recipe
import com.jmwl.gostudio.toolchain.runtime.guest_command_spec
import com.jmwl.gostudio.toolchain.runtime.guest_process_runner
import com.jmwl.gostudio.toolchain.runtime.proot_process_runner
import com.jmwl.gostudio.toolchain.runtime.toolchain_runtime_paths
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException

internal fun toolchain_key(def: toolchain_def): String = "${def.owner}/${def.id}"

internal fun normalize_guest_path(path: String): String {
    val trimmed = path.trim()
    val absolute = trimmed.startsWith("/")
    val stack = mutableListOf<String>()
    for (segment in trimmed.split('/')) {
        when (segment) {
            "", "." -> {}
            ".." -> if (stack.isNotEmpty() && stack.last() != "..") stack.removeAt(stack.lastIndex) else if (!absolute) stack.add("..")
            else -> stack.add(segment)
        }
    }
    val joined = stack.joinToString("/")
    return if (absolute) "/$joined" else joined
}

internal fun guest_path_to_host_path(
    guest_path: String,
    gostudio_root: File,
    home_root: File,
    rootfs_root: File
): File {
    val normalized = normalize_guest_path(guest_path)
    val gostudio_prefix = "/home/gostudio"
    val home_prefix = "/home"
    return when {
        normalized.isEmpty() -> rootfs_root
        normalized == gostudio_prefix -> gostudio_root
        normalized.startsWith("$gostudio_prefix/") -> File(gostudio_root, normalized.removePrefix(gostudio_prefix))
        normalized == home_prefix -> home_root
        normalized.startsWith("$home_prefix/") -> File(home_root, normalized.removePrefix(home_prefix))
        else -> File(rootfs_root, normalized.trimStart('/'))
    }
}

internal val protected_dirs_under_gostudio = listOf("projects", "plugins", "plugin-data", "alpine-rootfs")

internal fun safe_host_dir_of(
    guest_path: String,
    gostudio_root: File,
    home_root: File,
    rootfs_root: File
): File {
    val dir = guest_path_to_host_path(guest_path, gostudio_root, home_root, rootfs_root)
    val canonical = dir.canonicalFile
    val gostudio_canonical = gostudio_root.canonicalFile
    val roots = listOf(gostudio_canonical, home_root.canonicalFile, rootfs_root.canonicalFile)
    val protected_dir = protected_dirs_under_gostudio.firstOrNull { canonical == File(gostudio_canonical, it) }
    if (canonical.path == File.separator ||
        roots.any { it == canonical || it.path.startsWith(canonical.path + File.separator) } ||
        protected_dir != null
    ) {
        throw IOException(
            if (protected_dir != null) "工具链目标不得指向受保护的用户数据目录: $guest_path"
            else "工具链目标路径不得等于或包含根目录本身: $guest_path"
        )
    }
    return canonical
}

object toolchain_detector {

    internal var paths_provider: () -> toolchain_runtime_paths = { toolchain_runtime_provider.paths() }
    internal var guest_runner_provider: () -> guest_process_runner = { toolchain_runtime_provider.guest_runner() }
    internal var base_path_provider: () -> String = { toolchain_environment.snapshot().path }

    suspend fun installed_version(def: toolchain_def): String? = try {
        when (val recipe = def.detect_recipe) {
            is toolchain_detect_recipe.guest_file -> version_from_file(def, recipe.file)
            is toolchain_detect_recipe.guest_command -> version_from_command(recipe)
            null -> def.detect()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    internal fun detect_path_of(base_path: String): String =
        merge_path(toolchain_contributions.all().flatMap { it.path }, base_path)

    private fun version_from_file(def: toolchain_def, guest_file: String): String? {
        if (guest_file.isBlank()) return null
        val paths = paths_provider()
        val host_file = guest_path_to_host_path(guest_file, paths.gostudio_dir, paths.home_dir, paths.rootfs_dir)
        return if (host_file.exists()) def.version ?: "" else null
    }

    private suspend fun version_from_command(recipe: toolchain_detect_recipe.guest_command): String? {
        if (recipe.argv.isEmpty()) return null
        val command = recipe.argv.joinToString(" ") { proot_process_runner.shell_quote(it) }
        val result = guest_runner_provider().run(
            guest_command_spec(
                command = command,
                timeout_millis = detect_timeout_millis,
                env = mapOf("PATH" to detect_path_of(base_path_provider())),
            )
        )
        if (result.timed_out || result.exit_code != 0) return null
        val output = result.stdout + "\n" + result.stderr
        val match = runCatching { Regex(recipe.output_pattern).find(output) }.getOrNull() ?: return null
        val version = if (match.groupValues.size > 1) match.groupValues[1] else match.groupValues[0]
        return version.trim().takeIf { it.isNotEmpty() }
    }

    private const val detect_timeout_millis = 10_000L
}
