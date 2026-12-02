package com.gostudio.appui

import com.gostudio.appui.designer.designer_build_state
import com.gostudio.appui.designer.designer_input
import com.gostudio.appui.designer.designer_result
import com.gostudio.appui.runtime.apk_packer
import com.gostudio.appui.runtime.so_build_support
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.ProcessHandle
import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.TaskSpec
import com.jmwl.gostudio.pluginapi.TaskHandle
import com.jmwl.gostudio.pluginapi.Ui
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val SETTING_PACK_AUTO_INSTALL = "packAutoInstall"
internal const val PACK_TASK_TITLE = "打包 APK"

internal val build_log_env_keys = listOf("GOOS", "GOARCH", "GOARM", "CGO_ENABLED", "CC")

internal fun build_env_summary(env: Map<String, String>): String =
    build_log_env_keys.mapNotNull { key -> env[key]?.let { "$key=$it" } }.joinToString(" ")

internal fun go_stderr_is_error(line: String): Boolean {
    val lowered = line.trimStart().lowercase()
    val progress = lowered.startsWith("go: downloading ") || lowered.startsWith("go: finding ") ||
        lowered.startsWith("go: extracting ") || lowered.startsWith("go: noted ") || lowered.startsWith("go: found ")
    val notice = lowered.startsWith("go: warning") || lowered.startsWith("warning") || lowered.startsWith("note:")
    return !progress && !notice
}

internal fun elapsed_text(nanos: Long): String {
    val millis = nanos / 1_000_000
    return when {
        millis < 1000 -> "$millis 毫秒"
        millis < 60_000 -> String.format(Locale.ROOT, "%.1f 秒", millis / 1000.0)
        else -> "${millis / 60_000} 分 ${(millis % 60_000) / 1000} 秒"
    }
}

internal class app_ui_commands(private val services: PluginContext) {

    private val busy = AtomicBoolean(false)

    private fun project_of(args: CommandArgs): ProjectHandle? {
        val project = args.project ?: services.workspace.currentProject
        if (project == null) services.ui.toast("没有打开的项目")
        return project
    }

    suspend fun upgrade_sdk(project: ProjectHandle) = withContext(Dispatchers.IO) {
        sdk_upgrade.upgrade_if_needed(project.root, File(services.plugin.assetsDir, "template/gostudio"))
    }

    suspend fun run(args: CommandArgs) {
        val project = project_of(args) ?: return
        if (!enter_busy()) return
        try {
            upgrade_sdk(project)
            val settings = read_app_project_settings(services.workspace, project)
            val bin_dir = File(project.root, "bin").apply { mkdirs() }
            val output = File(bin_dir, HOST_BINARY_NAME).absolutePath
            val ok = run_build_task(
                title = "运行 ${project.name}",
                project = project,
                command = go_build_command(settings) + " -o " + shell_quote(output) + " " + shell_quote(settings.run_entry),
                working_dir = project.root.absolutePath,
                env = mapOf("GOOS" to settings.goos, "GOARCH" to settings.goarch)
            )
            if (ok) {
                services.ui.openScreen("runtime", input = project.root.absolutePath)
            } else {
                services.ui.toast("构建失败")
            }
        } finally {
            busy.set(false)
        }
    }

    suspend fun run_from_designer(project: ProjectHandle, state: designer_build_state) {
        if (!enter_busy()) {
            services.ui.toast("任务正在运行中")
            return
        }
        val process_ref = AtomicReference<ProcessHandle?>(null)
        try {
            upgrade_sdk(project)
            val settings = read_app_project_settings(services.workspace, project)
            val bin_dir = File(project.root, "bin").apply { mkdirs() }
            val output = File(bin_dir, HOST_BINARY_NAME).absolutePath
            withContext(Dispatchers.Main) {
                state.reset()
                state.running = true
                state.append("正在构建…")
            }
            val ok = try {
                coroutineScope {
                    val handle = services.processes.start(
                        ProcessSpec(
                            command = go_build_command(settings) + " -o " + shell_quote(output) + " " + shell_quote(settings.run_entry),
                            workingDir = project.root.absolutePath,
                            env = mapOf("GOOS" to settings.goos, "GOARCH" to settings.goarch)
                        )
                    )
                    process_ref.set(handle)
                    val stdout_job = launch { for (line in handle.stdout) withContext(Dispatchers.Main) { state.append(line) } }
                    val stderr_job = launch { for (line in handle.stderr) withContext(Dispatchers.Main) { state.append(line) } }
                    val code = handle.awaitExit()
                    stdout_job.join()
                    stderr_job.join()
                    code == 0
                }
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    process_ref.get()?.stop()
                    withContext(Dispatchers.Main) {
                        state.append("构建已停止")
                        state.finish(true)
                    }
                }
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    state.append("错误: ${e.message}")
                    state.finish(false)
                }
                false
            }
            withContext(Dispatchers.Main) { state.finish(ok) }
            if (ok) services.ui.openScreen("runtime", input = project.root.absolutePath)
        } finally {
            busy.set(false)
        }
    }

    suspend fun build(args: CommandArgs) {
        val project = project_of(args) ?: return
        if (!enter_busy()) return
        try {
            upgrade_sdk(project)
            val settings = read_app_project_settings(services.workspace, project)
            val bin_dir = File(project.root, "bin").apply { mkdirs() }
            val output = File(bin_dir, HOST_BINARY_NAME).absolutePath
            val ok = run_build_task(
                title = "构建 ${project.name}",
                project = project,
                command = go_build_command(settings) + " -o " + shell_quote(output) + " " + shell_quote(settings.run_entry),
                working_dir = project.root.absolutePath,
                env = mapOf("GOOS" to settings.goos, "GOARCH" to settings.goarch)
            )
            services.ui.toast(if (ok) "构建完成" else "构建失败")
        } finally {
            busy.set(false)
        }
    }

    suspend fun pack(args: CommandArgs) {
        val project = project_of(args) ?: return
        if (!enter_busy()) return
        try {
            if (!File(project.root, "layout.xml").isFile) {
                services.ui.toast("不是 App 界面项目（缺少 layout.xml）")
                return
            }
            upgrade_sdk(project)
            val settings = read_app_project_settings(services.workspace, project)

            if (!services.toolchains.ensureInstalled(so_build_support.SYSROOT_TOOLCHAIN_ID)) {
                services.ui.toast("NDK sysroot 安装失败,打包终止")
                return
            }
            if (!services.toolchains.ensureInstalled(so_build_support.ZIG_TOOLCHAIN_ID)) {
                services.ui.toast("zig 安装失败,打包终止")
                return
            }
            val zig_cache = File(services.plugin.dataDir, so_build_support.ZIG_CACHE_HOST_DIR_NAME)
            runCatching { zig_cache.mkdirs() }
            val zig_cache_guest = services.processes.guestPath(zig_cache.absolutePath)
                ?: "/home/gostudio/plugin-data/${services.plugin.id}/.cache/zig"

            val bin_dir = File(project.root, "bin").apply { mkdirs() }
            val binary = File(bin_dir, so_build_support.SO_OUTPUT_NAME)
            val so_command = go_build_command(
                settings.copy(build_tags = so_build_support.append_build_tag(settings.build_tags, "so"))
            ) + " -buildmode=c-shared -o " + shell_quote(binary.absolutePath) + " " + shell_quote(settings.run_entry)
            val build_env = mapOf("GOOS" to "android", "GOARCH" to "arm64") + so_build_support.cgo_build_environment(
                sysroot_guest_dir = so_build_support.SYSROOT_GUEST_DIR,
                zig_cache_guest_dir = zig_cache_guest
            )

            val effective_package = effective_package_name(settings.package_name, project.name)
            val output_apk = File(bin_dir, project.name + ".apk")
            val app_name = settings.app_name.ifBlank { project.name }
            val signer = pack_signer_of(args.params)
            var packed_file: File? = null
            var pack_error: String? = null
            val ok = run_task(PACK_TASK_TITLE, project) { task, process_ref ->
                if (!run_compile(task, process_ref, so_command, project.root.absolutePath, build_env)) {
                    false
                } else {
                    val version = settings.version_name.ifBlank { "1.0" }
                    task.log("组装 APK: $app_name,包名 $effective_package,版本 $version (${settings.version_code})")
                    if (signer != null) task.log("签名: 使用项目里配置的签名文件")
                    val packed = withContext(Dispatchers.IO) {
                        apk_packer.pack(
                            work_dir = File(services.plugin.dataDir, "cache/apkpack"),
                            assets_dir = services.plugin.assetsDir,
                            layout_file = File(project.root, "layout.xml"),
                            binary_file = binary,
                            output_apk = output_apk,
                            app_name = app_name,
                            package_name = effective_package,
                            version_name = settings.version_name,
                            version_code = settings.version_code,
                            icon_file = File(project.root, settings.icon_path).takeIf { it.isFile },
                            image_dir = File(project.root, "images"),
                            float_dir = File(project.root, "floats"),
                            audio_dir = File(project.root, "audio"),
                            signer = signer,
                            permissions = manifest_permissions_of(services.workspace.config(project))
                        )
                    }
                    packed.fold(
                        onSuccess = { file ->
                            packed_file = file
                            task.log("打包完成: ${file.name} (${size_mb(file)}MB)")
                            true
                        },
                        onFailure = { e ->
                            pack_error = e.message.orEmpty()
                            task.error("打包失败: $pack_error")
                            false
                        }
                    )
                }
            }
            if (!ok) {
                val reason = pack_error
                if (reason == null) {
                    services.ui.toast("构建失败,打包终止")
                } else {
                    services.output.channel("pack").error("打包失败: $reason")
                    services.ui.toast(if (reason.startsWith("签名")) "打包失败: $reason" else "打包失败")
                }
                return
            }
            val file = packed_file ?: return
            services.ui.toast("打包完成: ${file.name} (${size_mb(file)}MB)")
            if (services.settings.get(SETTING_PACK_AUTO_INSTALL) == true) {
                install_apk(file)
            } else {
                when (services.ui.choose(
                    "打包完成",
                    listOf(
                        Ui.Choice("install", "安装"),
                        Ui.Choice("export", "导出到下载"),
                        Ui.Choice("share", "分享")
                    )
                )?.id) {
                    "install" -> install_apk(file)
                    "export" -> export_apk(file, project.name, settings.version_name)
                    "share" -> share_apk(file)
                }
            }
        } finally {
            busy.set(false)
        }
    }

    suspend fun design(args: CommandArgs) {
        val project = project_of(args) ?: return
        val layout = args.file?.takeIf { it.endsWith(".xml") }
            ?: File(project.root, "layout.xml").absolutePath
        val result = services.ui.openScreen("designer", input = designer_input(layout)) as? designer_result
            ?: return
        val event_type = result.event_type ?: return
        val component_id = result.component_id ?: return
        val template = component_event_templates(component_id, result.component_tag.orEmpty())
            .firstOrNull { it.id == event_type }
        if (template == null) {
            services.ui.toast("该组件暂不支持此事件")
            return
        }
        val settings = read_app_project_settings(services.workspace, project)
        val inserted = withContext(Dispatchers.IO) {
            val entry = entry_file_of(project.root, settings)
            if (!entry.isFile) return@withContext null
            val text = entry.readText()
            if (find_component_event_line(text, component_id, event_type) != null) {
                null
            } else {
                val insertion = insert_event_snippet(text, template.code)
                entry.writeText(insertion.content)
                entry.absolutePath
            }
        }
        val entry_path = inserted ?: entry_file_of(project.root, settings).absolutePath
        val symbol = if (inserted != null) {
            event_handler_name(component_id, event_type)
        } else {
            component_id
        }
        services.ui.openFile(entry_path, symbol = symbol)
        services.ui.toast(if (inserted != null) "已生成并跳转事件" else "已跳转事件")
    }

    suspend fun generate_bindings(args: CommandArgs) {
        val project = project_of(args) ?: return
        val xml_path = args.file?.takeIf { it.endsWith(".xml") } ?: run {
            services.ui.toast("请先打开要生成控件声明的 xml 布局")
            return
        }
        withContext(Dispatchers.IO) {
            val xml_file = File(xml_path)
            val generation = generate_widget_bindings(xml_file.readText(), xml_file.name)
                .getOrElse { e ->
                    services.ui.toast("生成失败：${e.message.orEmpty()}")
                    return@withContext
                }
            val ui_file = File(project.root, generation.source.file_name)
            ui_file.writeText(generation.content)

            val settings = read_app_project_settings(services.workspace, project)
            val entry = entry_file_of(project.root, settings)
            var bind_status = bind_call_status.ANCHOR_MISSING
            if (entry.isFile) {
                val insertion = insert_bind_call(entry.readText(), generation.source.bind_func)
                if (insertion.status == bind_call_status.INSERTED) {
                    entry.writeText(insertion.content)
                }
                bind_status = insertion.status
            }
            val message = buildString {
                append("已生成 ${ui_file.name}（${generation.bindings.size} 个控件）")
                when (bind_status) {
                    bind_call_status.INSERTED -> append("，已插入 ${generation.source.bind_func}(app)")
                    bind_call_status.ALREADY_PRESENT -> {}
                    bind_call_status.ANCHOR_MISSING -> append("；请手动调用 ${generation.source.bind_func}(app)")
                }
            }
            services.ui.toast(message)
        }
    }

    private suspend fun run_task(
        title: String,
        project: ProjectHandle,
        block: suspend (task: TaskHandle, process_ref: AtomicReference<ProcessHandle?>) -> Boolean
    ): Boolean {
        val process_ref = AtomicReference<ProcessHandle?>(null)
        val task = services.tasks.start(TaskSpec(title, project, stop = { process_ref.get()?.stop() }))
        task.log(title)
        val ok = try {
            block(task, process_ref)
        } catch (e: CancellationException) {
            process_ref.get()?.stop()
            throw e
        } catch (e: Exception) {
            task.error("错误: ${e.message}")
            false
        }
        task.finish(ok)
        return ok
    }

    private suspend fun run_build_task(
        title: String,
        project: ProjectHandle,
        command: String,
        working_dir: String,
        env: Map<String, String>
    ): Boolean = run_task(title, project) { task, process_ref ->
        run_compile(task, process_ref, command, working_dir, env)
    }

    private suspend fun run_compile(
        task: TaskHandle,
        process_ref: AtomicReference<ProcessHandle?>,
        command: String,
        working_dir: String,
        env: Map<String, String>
    ): Boolean {
        build_env_summary(env).takeIf { it.isNotEmpty() }?.let { task.log(it) }
        task.log("$ " + command.replace("$working_dir/", ""))
        val started = System.nanoTime()
        val handle = services.processes.start(
            ProcessSpec(command = command, workingDir = working_dir, env = env)
        )
        process_ref.set(handle)
        return coroutineScope {
            val stdout_job = launch { for (line in handle.stdout) task.log(line) }
            val stderr_job = launch { for (line in handle.stderr) if (go_stderr_is_error(line)) task.error(line) else task.log(line) }
            val code = handle.awaitExit()
            stdout_job.join()
            stderr_job.join()
            val elapsed = elapsed_text(System.nanoTime() - started)
            if (code == 0) {
                task.log("编译完成,用时 $elapsed")
            } else {
                task.error("编译失败(退出码 $code),用时 $elapsed")
            }
            code == 0
        }
    }

    private suspend fun install_apk(apk_file: File) {
        val install_copy = withContext(Dispatchers.IO) {
            val dir = File(services.plugin.dataDir, "cache/install").apply { mkdirs() }
            val target = File(dir, apk_file.name)
            apk_file.copyTo(target, overwrite = true)
            target
        }
        if (services.ui.installApk(install_copy)) {
            services.ui.toast("正在安装…")
        }
    }

    private suspend fun export_apk(apk_file: File, project_name: String, version_name: String) {
        val display_version = version_name.trim().ifBlank { "1.0" }.removePrefix("v")
        val export_copy = withContext(Dispatchers.IO) {
            val dir = File(services.plugin.dataDir, "cache/export").apply { mkdirs() }
            val target = File(dir, "$project_name-v$display_version.apk")
            apk_file.copyTo(target, overwrite = true)
            target
        }
        if (services.ui.saveToDownloads(export_copy)) {
            services.ui.toast("已导出 ${export_copy.name}")
        } else {
            services.ui.toast("导出失败,APK 在 bin/${apk_file.name}")
        }
    }

    private suspend fun share_apk(apk_file: File) {
        val share_copy = withContext(Dispatchers.IO) {
            val dir = File(services.plugin.dataDir, "cache/export").apply { mkdirs() }
            val target = File(dir, apk_file.name)
            apk_file.copyTo(target, overwrite = true)
            target
        }
        services.ui.share(share_copy, "application/vnd.android.package-archive")
    }

    private fun enter_busy(): Boolean {
        if (busy.compareAndSet(false, true)) return true
        services.ui.toast("任务正在运行中")
        return false
    }

    private fun size_mb(file: File): String = "%.1f".format(file.length() / 1024.0 / 1024.0)
}
