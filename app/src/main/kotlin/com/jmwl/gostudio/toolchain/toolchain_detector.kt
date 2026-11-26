package com.jmwl.gostudio.toolchain

import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_detect_recipe
import com.jmwl.gostudio.toolchain.runtime.guest_command_spec
import com.jmwl.gostudio.toolchain.runtime.toolchain_runtime_paths
import java.io.File

internal fun toolchain_key(def: toolchain_def): String = "${def.owner}/${def.id}"

internal fun guest_path_to_host_path(
    guest_path: String,
    gostudio_root: File,
    home_root: File,
    rootfs_root: File
): File {
    val normalized = guest_path.trim().trimEnd('/')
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

object toolchain_detector {

    internal var paths_provider: () -> toolchain_runtime_paths = { toolchain_runtime_provider.paths() }

    suspend fun installed_version(def: toolchain_def): String? = runCatching {
        when (val recipe = def.detect_recipe) {
            is toolchain_detect_recipe.guest_file -> version_from_file(def, recipe.file)
            is toolchain_detect_recipe.guest_command -> version_from_command(recipe)
            null -> def.detect()
        }
    }.getOrNull()

    private fun version_from_file(def: toolchain_def, guest_file: String): String? {
        if (guest_file.isBlank()) return null
        val paths = paths_provider()
        val host_file = guest_path_to_host_path(guest_file, paths.gostudio_dir, paths.home_dir, paths.rootfs_dir)
        return if (host_file.exists()) def.version else null
    }

    private suspend fun version_from_command(recipe: toolchain_detect_recipe.guest_command): String? {
        if (recipe.argv.isEmpty()) return null
        val command = recipe.argv.joinToString(" ") { shell_quote(it) }
        val result = toolchain_runtime_provider.guest_runner()
            .run(guest_command_spec(command = command, timeout_millis = detect_timeout_millis))
        if (result.timed_out || result.exit_code != 0) return null
        val output = result.stdout + "\n" + result.stderr
        val match = runCatching { Regex(recipe.output_pattern).find(output) }.getOrNull() ?: return null
        val version = if (match.groupValues.size > 1) match.groupValues[1] else match.groupValues[0]
        return version.trim().takeIf { it.isNotEmpty() }
    }

    private fun shell_quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private const val detect_timeout_millis = 10_000L
}
