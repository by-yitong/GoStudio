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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object toolchain_installer {

    internal var paths_provider: () -> toolchain_runtime_paths = { toolchain_runtime_provider.paths() }
    internal var plugin_dir_of: (String) -> File? = { plugin_manager.dir_of(it) }

    private val install_mutex = Mutex()
    private val apk_package_name_pattern = Regex("^[A-Za-z0-9][A-Za-z0-9._+-]*$")

    suspend fun install(def: toolchain_def, log: toolchain_log, refresh_environment: Boolean = true): Boolean =
        install_mutex.withLock {
            val ok = guarded(log, def.id) { install_internal(def, log, mutableSetOf()) }
            if (refresh_environment) toolchain_environment.refresh()
            ok
        }

    suspend fun uninstall(def: toolchain_def, log: toolchain_log, refresh_environment: Boolean = true): Boolean =
        install_mutex.withLock {
            val uninstall = def.uninstall
            val uninstall_recipe = def.uninstall_recipe
            val ok = guarded(log, def.id) {
                when {
                    uninstall != null -> uninstall.invoke(log)
                    uninstall_recipe != null -> uninstall_by_recipe(uninstall_recipe, log)
                    else -> {
                        log.log("工具链 ${def.id} 未声明卸载方式")
                        false
                    }
                }
            }
            if (refresh_environment) toolchain_environment.refresh()
            ok
        }

    private suspend fun guarded(log: toolchain_log, id: String, step: suspend () -> Boolean): Boolean = try {
        step()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.log("工具链 $id 执行出错: ${e.message ?: e.javaClass.simpleName}")
        false
    }

    private suspend fun install_internal(
        def: toolchain_def,
        log: toolchain_log,
        visiting: MutableSet<String>
    ): Boolean {
        val key = toolchain_key(def)
        if (!visiting.add(key)) {
            log.log("工具链 ${def.id} 存在循环依赖")
            return false
        }
        try {
            val install = def.install
            val install_recipe = def.install_recipe
            return when {
                install != null -> install_with_requires(def, log, visiting) { install.invoke(log) }
                install_recipe is toolchain_recipe.apk ->
                    install_with_requires(def, log, visiting) { install_apk(install_recipe, log) }
                install_recipe is toolchain_recipe.script ->
                    install_with_requires(def, log, visiting) { install_script(install_recipe, log) }
                install_recipe != null -> install_by_recipe(def, install_recipe, log, visiting)
                else -> {
                    log.log("工具链 ${def.id} 未声明安装方式")
                    false
                }
            }
        } finally {
            visiting.remove(key)
        }
    }

    private suspend fun install_with_requires(
        def: toolchain_def,
        log: toolchain_log,
        visiting: MutableSet<String>,
        step: suspend () -> Boolean
    ): Boolean {
        if (!install_requires(def, log, visiting)) return false
        return step()
    }

    private suspend fun install_by_recipe(
        def: toolchain_def,
        recipe: toolchain_recipe,
        log: toolchain_log,
        visiting: MutableSet<String>
    ): Boolean = when (recipe) {
        is toolchain_recipe.archive -> install_archive(def, recipe, log, visiting)
        is toolchain_recipe.delete -> {
            log.log("工具链 ${def.id} 的 install 配方不能是 delete")
            false
        }
        else -> {
            log.log("工具链 ${def.id} 的 install 配方类型无法识别")
            false
        }
    }

    private suspend fun install_archive(
        def: toolchain_def,
        recipe: toolchain_recipe.archive,
        log: toolchain_log,
        visiting: MutableSet<String>
    ): Boolean {
        val expected_sha256 = recipe.sha256?.trim()?.lowercase(Locale.US)
        if (expected_sha256.isNullOrBlank()) {
            log.log("工具链 ${def.id} 的清单缺少 sha256,拒绝安装")
            return false
        }
        if (recipe.target.isBlank()) {
            log.log("工具链 ${def.id} 的清单缺少 target")
            return false
        }
        val target_dir = try {
            safe_target_dir(recipe.target)
        } catch (e: IOException) {
            log.log(e.message ?: "工具链目标路径非法: ${recipe.target}")
            return false
        }
        val source = obtain_archive(def, recipe, expected_sha256, log) ?: return false
        val digest = toolchain_archive_downloader.sha256_of(source.file)
        if (digest == null || !digest.equals(expected_sha256, ignoreCase = true)) {
            if (source.is_downloaded) source.file.delete()
            log.log("压缩包校验和不匹配,安装失败")
            return false
        }
        log.log("校验和通过")
        if (!install_requires(def, log, visiting)) return false
        log.log("开始解压到 ${recipe.target} ...")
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
            log.log("先安装前置工具链 $id ...")
            if (!install_internal(dep, log, visiting)) return false
        }
        return true
    }

    private suspend fun obtain_archive(
        def: toolchain_def,
        recipe: toolchain_recipe.archive,
        expected_sha256: String,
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
        if (target.isFile) {
            val cached_digest = toolchain_archive_downloader.sha256_of(target)
            if (cached_digest != null && cached_digest.equals(expected_sha256, ignoreCase = true)) {
                log.log("使用已缓存的压缩包")
                return archive_source(target, is_downloaded = false)
            }
            target.delete()
        }
        for ((index, url) in urls.withIndex()) {
            log.log("下载 ${def.name} (${index + 1}/${urls.size}): $url")
            val ok = toolchain_archive_downloader.download(
                url = url,
                target = target,
                on_progress = { downloaded, total ->
                    if (total > 0) log.progress((downloaded * 100 / total).toInt().coerceIn(0, 100))
                },
                on_error = { message -> log.log("下载出错: $message") }
            )
            if (ok) return archive_source(target, is_downloaded = true)
            log.log("下载失败")
            target.delete()
        }
        return null
    }

    private suspend fun install_apk(recipe: toolchain_recipe.apk, log: toolchain_log): Boolean {
        val packages = recipe.packages.filter { apk_package_name_pattern.matches(it) }.joinToString(" ")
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

    private suspend fun uninstall_by_recipe(recipe: toolchain_recipe, log: toolchain_log): Boolean = when (recipe) {
        is toolchain_recipe.delete -> uninstall_delete(recipe, log)
        is toolchain_recipe.apk -> {
            val packages = recipe.packages.filter { apk_package_name_pattern.matches(it) }.joinToString(" ")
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
        val dir = try {
            safe_target_dir(recipe.target)
        } catch (e: IOException) {
            log.log(e.message ?: "工具链目标路径非法: ${recipe.target}")
            return false
        }
        if (!dir.exists()) {
            log.log("${recipe.target} 不存在,视为已卸载")
            return true
        }
        if (!delete_without_following_symlinks(dir)) {
            log.log("删除 ${recipe.target} 失败")
            return false
        }
        log.log("已删除 ${recipe.target}")
        return true
    }

    private fun safe_target_dir(guest_path: String): File {
        val paths = paths_provider()
        return safe_host_dir_of(guest_path, paths.gostudio_dir, paths.home_dir, paths.rootfs_dir)
    }

    private fun archive_file_name(def: toolchain_def, url: String): String {
        val fallback = "${def.owner}-${def.id}.bin"
        val raw = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val name = raw.ifBlank { fallback }
        return name.filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }.ifBlank { fallback }
    }

    private data class archive_source(val file: File, val is_downloaded: Boolean)
}
