package com.jmwl.gostudio.toolchain

import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.pluginruntime.toolchain_log
import com.jmwl.gostudio.pluginruntime.toolchain_recipe
import com.jmwl.gostudio.toolchain.runtime.toolchain_runtime_paths
import com.jmwl.gostudio.plugins.plugin_manager
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException

object toolchain_installer {

    internal var paths_provider: () -> toolchain_runtime_paths = { toolchain_runtime_provider.paths() }
    internal var plugin_dir_of: (String) -> File? = { plugin_manager.dir_of(it) }

    suspend fun install(def: toolchain_def, log: toolchain_log): Boolean {
        val install = def.install
        val install_recipe = def.install_recipe
        val ok = guarded(log, def.id) {
            when {
                install != null -> install.invoke(log)
                install_recipe != null -> install_recipe(def, install_recipe, log, mutableSetOf(toolchain_key(def)))
                else -> {
                    log.log("工具链 ${def.id} 未声明安装方式")
                    false
                }
            }
        }
        toolchain_environment.refresh()
        return ok
    }

    suspend fun uninstall(def: toolchain_def, log: toolchain_log): Boolean {
        val uninstall = def.uninstall
        val uninstall_recipe = def.uninstall_recipe
        val ok = guarded(log, def.id) {
            when {
                uninstall != null -> uninstall.invoke(log)
                uninstall_recipe != null -> uninstall_recipe(uninstall_recipe, log)
                else -> {
                    log.log("工具链 ${def.id} 未声明卸载方式")
                    false
                }
            }
        }
        toolchain_environment.refresh()
        return ok
    }

    private suspend fun guarded(log: toolchain_log, id: String, step: suspend () -> Boolean): Boolean = try {
        step()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.log("工具链 $id 执行出错: ${e.message ?: e.javaClass.simpleName}")
        false
    }

    private suspend fun install_recipe(
        def: toolchain_def,
        recipe: toolchain_recipe,
        log: toolchain_log,
        visiting: MutableSet<String>
    ): Boolean = when (recipe) {
        is toolchain_recipe.archive -> install_archive(def, recipe, log, visiting)
        is toolchain_recipe.apk -> install_apk(recipe, log)
        is toolchain_recipe.script -> install_script(recipe, log)
        is toolchain_recipe.delete -> {
            log.log("工具链 ${def.id} 的 install 配方不能是 delete")
            false
        }
    }

    private suspend fun install_archive(
        def: toolchain_def,
        recipe: toolchain_recipe.archive,
        log: toolchain_log,
        visiting: MutableSet<String>
    ): Boolean {
        if (!install_requires(def, log, visiting)) return false
        val expected_sha256 = recipe.sha256?.trim()?.lowercase(Locale.US)
        if (expected_sha256.isNullOrBlank()) {
            log.log("工具链 ${def.id} 的清单缺少 sha256,拒绝安装")
            return false
        }
        if (recipe.target.isBlank()) {
            log.log("工具链 ${def.id} 的清单缺少 target")
            return false
        }
        val source = obtain_archive(def, recipe, log) ?: return false
        val digest = toolchain_archive_downloader.sha256_of(source.file)
        if (digest == null || !digest.equals(expected_sha256, ignoreCase = true)) {
            if (source.is_downloaded) source.file.delete()
            log.log("压缩包校验和不匹配,安装失败")
            return false
        }
        log.log("校验和通过,开始解压到 ${recipe.target} ...")
        val target_dir = host_file_of(recipe.target)
        try {
            toolchain_archive_extractor.extract(source.file, target_dir, recipe.strip_components)
        } catch (e: IOException) {
            log.log("解压失败: ${e.message}")
            return false
        }
        log.progress(100)
        log.log("工具链 ${def.name} 安装完成")
        return true
    }

    private suspend fun install_requires(
        def: toolchain_def,
        log: toolchain_log,
        visiting: MutableSet<String>
    ): Boolean {
        for (id in def.requires) {
            val dep = toolchain_contributions.all().firstOrNull { it.id == id }
            if (dep == null) {
                log.log("缺少前置工具链: $id")
                return false
            }
            if (toolchain_detector.installed_version(dep) != null) continue
            if (!visiting.add(toolchain_key(dep))) {
                log.log("前置工具链存在循环依赖: $id")
                return false
            }
            log.log("先安装前置工具链 $id ...")
            if (!install(dep, log)) return false
        }
        return true
    }

    private suspend fun obtain_archive(
        def: toolchain_def,
        recipe: toolchain_recipe.archive,
        log: toolchain_log
    ): archive_source? {
        recipe.asset?.takeIf { it.isNotBlank() }?.let { asset ->
            val dir = plugin_dir_of(def.owner)
            if (dir == null) {
                log.log("找不到插件目录: ${def.owner}")
                return null
            }
            val file = File(dir, asset)
            val canonical_dir = dir.canonicalFile
            if (!file.canonicalFile.path.startsWith(canonical_dir.path + File.separator)) {
                log.log("插件自带文件路径非法: $asset")
                return null
            }
            if (!file.isFile) {
                log.log("插件自带文件不存在: $asset")
                return null
            }
            log.log("使用插件自带文件: $asset")
            return archive_source(file, is_downloaded = false)
        }

        val urls = listOfNotNull(recipe.url?.takeIf { it.isNotBlank() }) +
            recipe.mirrors.filter { it.isNotBlank() }
        if (urls.isEmpty()) {
            log.log("工具链 ${def.id} 未配置下载地址")
            return null
        }
        val cache_dir = File(paths_provider().gostudio_dir, "cache/toolchain").apply { mkdirs() }
        val target = File(cache_dir, archive_file_name(def, urls.first()))
        for ((index, url) in urls.withIndex()) {
            log.log("下载 ${def.name} (${index + 1}/${urls.size}): $url")
            val ok = toolchain_archive_downloader.download(url, target) { downloaded, total ->
                if (total > 0) log.progress((downloaded * 100 / total).toInt().coerceIn(0, 100))
            }
            if (ok) return archive_source(target, is_downloaded = true)
            log.log("下载失败")
            target.delete()
        }
        return null
    }

    private suspend fun install_apk(recipe: toolchain_recipe.apk, log: toolchain_log): Boolean {
        val packages = recipe.packages.joinToString(" ")
        if (packages.isBlank()) {
            log.log("apk 配方没有包名")
            return false
        }
        log.log("测速选择 apk 镜像源...")
        configure_best_apk_mirror { log.log(it) }
        log.progress(20)
        log.log("安装 $packages ...")
        return proot_manager.execute_command_with_environment(
            command = "apk update && apk add $packages",
            working_dir = "/root",
            on_log = { log.log(it) }
        )
    }

    private suspend fun install_script(recipe: toolchain_recipe.script, log: toolchain_log): Boolean {
        log.log("执行安装脚本...")
        return proot_manager.execute_command_with_environment(
            command = recipe.command,
            working_dir = "/home",
            extra_environment = toolchain_environment.snapshot().env,
            on_log = { log.log(it) }
        )
    }

    private suspend fun uninstall_recipe(recipe: toolchain_recipe, log: toolchain_log): Boolean = when (recipe) {
        is toolchain_recipe.delete -> uninstall_delete(recipe, log)
        is toolchain_recipe.apk -> {
            val packages = recipe.packages.joinToString(" ")
            if (packages.isBlank()) {
                log.log("apk 配方没有包名")
                false
            } else {
                log.log("卸载 $packages ...")
                proot_manager.execute_command_with_environment(
                    command = "apk del $packages",
                    working_dir = "/root",
                    on_log = { log.log(it) }
                )
            }
        }
        is toolchain_recipe.script -> {
            log.log("执行卸载脚本...")
            proot_manager.execute_command_with_environment(
                command = recipe.command,
                working_dir = "/home",
                extra_environment = toolchain_environment.snapshot().env,
                on_log = { log.log(it) }
            )
        }
        is toolchain_recipe.archive -> {
            log.log("archive 配方不支持卸载")
            false
        }
    }

    private fun uninstall_delete(recipe: toolchain_recipe.delete, log: toolchain_log): Boolean {
        if (recipe.target.isBlank()) {
            log.log("delete 配方缺少 target")
            return false
        }
        val dir = host_file_of(recipe.target)
        if (!dir.exists()) {
            log.log("${recipe.target} 不存在,视为已卸载")
            return true
        }
        if (!dir.deleteRecursively()) {
            log.log("删除 ${recipe.target} 失败")
            return false
        }
        log.log("已删除 ${recipe.target}")
        return true
    }

    private fun host_file_of(guest_path: String): File {
        val paths = paths_provider()
        return guest_path_to_host_path(guest_path, paths.gostudio_dir, paths.home_dir, paths.rootfs_dir)
    }

    private fun archive_file_name(def: toolchain_def, url: String): String {
        val fallback = "${def.owner}-${def.id}.bin"
        val raw = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val name = raw.ifBlank { fallback }
        return name.filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }.ifBlank { fallback }
    }

    private data class archive_source(val file: File, val is_downloaded: Boolean)
}
