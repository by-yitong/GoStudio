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

class plugin_ui_service(
    private val plugin_id: String,
    private val context: Context
) : Ui {

    override fun icon(name: String) = host_icon_registry.icon(name)

    override fun toast(message: String) {
        val activity = foreground_activity_tracker.current_activity()
        if (activity != null) {
            app_toast.show(activity, message)
        } else {
            logger_manager.i("plugin/$plugin_id", "toast(无前台界面): $message")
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
        val activity = foreground_activity_tracker.current_activity()
        if (activity == null) {
            val silent = Ui.Progress { _, _ -> }
            return block(silent)
        }
        return plugin_dialog_overlay.with_progress(activity, title, block)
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
        if (!context.packageManager.canRequestPackageInstalls()) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return false
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.file_provider", file)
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
            true
        }.getOrDefault(false)
    }

    override fun share(file: File, mimeType: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.file_provider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(
                Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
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
