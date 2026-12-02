package com.jmwl.gostudio.plugins.host

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.pluginapi.FloatingHandle
import com.jmwl.gostudio.pluginapi.Ui
import com.jmwl.gostudio.runtime.build_exporter
import com.jmwl.gostudio.ui.toast.app_toast
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun staged_file_name(plugin_id: String, file_name: String, tag: String = ""): String {
    if (tag.isEmpty()) return "${plugin_id}__$file_name"
    val dot = file_name.lastIndexOf('.')
    val stem = if (dot > 0) file_name.substring(0, dot) else file_name
    val extension = if (dot > 0) file_name.substring(dot) else ""
    return "${plugin_id}__${stem}-$tag$extension"
}

internal fun staged_file_tag(file: File): String =
    Integer.toHexString((file.name + ":" + file.length() + ":" + file.lastModified()).hashCode())

internal fun clear_staged_files_of(plugin_id: String, update_dir: File): Int {
    val prefix = staged_file_name(plugin_id, "")
    val stale = update_dir.listFiles()?.filter { it.isFile && it.name.startsWith(prefix) }.orEmpty()
    var removed = 0
    for (file in stale) {
        if (file.delete()) removed += 1
    }
    return removed
}

internal fun stage_file_for_plugin_share(
    file: File,
    update_dir: File,
    plugin_id: String,
    tag_each_copy: Boolean = false
): File? {
    if (!file.isFile) return null
    return runCatching {
        update_dir.mkdirs()
        if (file.canonicalFile.parentFile == update_dir.canonicalFile) return@runCatching file
        val target = File(update_dir, staged_file_name(plugin_id, file.name, if (tag_each_copy) staged_file_tag(file) else ""))
        clear_staged_files_of(plugin_id, update_dir)
        file.copyTo(target, overwrite = true)
        target
    }.getOrNull()
}

class plugin_ui_service(
    private val plugin_id: String,
    private val context: Context
) : Ui {

    internal var update_dir_of: () -> File = { File(context.filesDir, "update") }
    internal var can_request_installs: () -> Boolean = { runCatching {
        context.packageManager.canRequestPackageInstalls()
    }.getOrDefault(false) }
    internal var launch_install: (File) -> Unit = { staged ->
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.file_provider", staged)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                setDataAndType(uri, "application/vnd.android.package-archive")
            }
        )
    }
    internal var open_install_permission_settings: () -> Unit = {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    internal var launch_share: (File, String) -> Unit = { staged, mime ->
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.file_provider", staged)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
    internal var notify: (String) -> Unit = { toast(it) }

    override fun icon(name: String) = host_icon_registry.icon(name)

    override fun toast(message: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val activity = foreground_activity_tracker.current_activity()
            if (activity != null) {
                app_toast.show(activity, message)
            } else {
                logger_manager.i("plugin/$plugin_id", "toast(无前台界面): $message")
            }
        }
    }

    override suspend fun confirm(
        title: String,
        message: String,
        confirmText: String,
        cancelText: String?
    ): Boolean {
        val activity = foreground_activity_tracker.current_activity() ?: return false
        return plugin_dialog_overlay.confirm(activity, title, message, confirmText, cancelText)
    }

    override suspend fun prompt(title: String, message: String, initial: String): String? {
        val activity = foreground_activity_tracker.current_activity() ?: return null
        return plugin_dialog_overlay.prompt(activity, title, message, initial)
    }

    override suspend fun choose(title: String, options: List<Ui.Choice>): Ui.Choice? {
        val activity = foreground_activity_tracker.current_activity() ?: return null
        return plugin_dialog_overlay.choose(activity, title, options)
    }

    override suspend fun <T> withProgress(title: String, block: suspend (Ui.Progress) -> T): T {
        return plugin_dialog_overlay.with_progress(
            foreground_activity_tracker.current_activity(),
            title,
            block
        )
    }

    override suspend fun openSheet(viewId: String, title: String?, input: Any?): Any? {
        val navigator = navigator_of("openSheet", viewId) ?: return null
        return navigator.open_sheet(plugin_id, viewId, title, input)
    }

    override suspend fun openPage(viewId: String, input: Any?): Any? {
        val navigator = navigator_of("openPage", viewId) ?: return null
        return navigator.open_page(plugin_id, viewId, input)
    }

    override suspend fun openScreen(viewId: String, input: Any?): Any? {
        val navigator = navigator_of("openScreen", viewId) ?: return null
        return navigator.open_screen(plugin_id, viewId, input)
    }

    override suspend fun openSide(viewId: String, input: Any?): Any? {
        val navigator = navigator_of("openSide", viewId) ?: return null
        return navigator.open_side(plugin_id, viewId, input)
    }

    override suspend fun openWeb(url: String, title: String?) {
        val navigator = navigator_of("openWeb", url) ?: return
        navigator.open_web(url, title)
    }

    override fun openFile(file: String, symbol: String?) {
        val navigator = plugin_ui_navigator_holder.navigator
        if (navigator == null) {
            logger_manager.i("plugin/$plugin_id", "openFile($file) 被忽略:导航器未接线")
            return
        }
        navigator.open_file(file, symbol)
    }

    override suspend fun importProject(dir: String): Boolean {
        val navigator = navigator_of("importProject", dir) ?: return false
        return navigator.import_project(dir)
    }

    override fun showFloating(viewId: String, input: Any?): FloatingHandle {
        val navigator = plugin_ui_navigator_holder.navigator
        if (navigator == null) {
            logger_manager.i("plugin/$plugin_id", "showFloating($viewId) 返回已关闭句柄:导航器未接线")
            return closed_floating_handle
        }
        return navigator.show_floating(plugin_id, viewId, input)
    }

    override fun saveToDownloads(file: File): Boolean {
        return build_exporter.export_to_downloads(context, file, file.name, "plugins").isSuccess
    }

    override suspend fun installApk(file: File): Boolean {
        if (!file.isFile) return false
        val staged = withContext(Dispatchers.IO) { stage_file_for_plugin_share(file, update_dir_of(), plugin_id, tag_each_copy = true) }
            ?: return false
        if (!can_request_installs()) {
            next_resume_actions.run_on_next_resume("plugin-install:$plugin_id") { resume_install(staged) }
            open_install_permission_settings()
            notify("请先允许「安装未知应用」，返回后会自动继续安装")
            return false
        }
        return launch_install_safely(staged)
    }

    /** 用户授权回到前台后的续装:权限还没给、暂存包已不在或调起失败时各自提示一句,调起成功提示「正在安装」。 */
    private fun resume_install(staged: File) {
        when {
            !can_request_installs() -> notify("还没有允许安装应用，可重新打包后再试")
            !staged.isFile -> notify("安装包已不在，可重新打包后再试")
            launch_install_safely(staged) -> notify("正在安装…")
            else -> notify("调起安装失败，可重新打包后再试")
        }
    }

    /** 调起系统安装,任何异常都吞掉并按失败处理。 */
    private fun launch_install_safely(staged: File): Boolean =
        runCatching { launch_install(staged) }.isSuccess

    override fun share(file: File, mimeType: String) {
        plugin_host.scope.launch {
            val staged = withContext(Dispatchers.IO) { stage_file_for_plugin_share(file, update_dir_of(), plugin_id) }
                ?: return@launch
            runCatching { launch_share(staged, mimeType) }
        }
    }

    private fun navigator_of(action: String, target: String): plugin_ui_navigator? {
        val navigator = plugin_ui_navigator_holder.navigator
        if (navigator == null) {
            logger_manager.i("plugin/$plugin_id", "$action($target) 返回空:导航器未接线")
        }
        return navigator
    }
}
