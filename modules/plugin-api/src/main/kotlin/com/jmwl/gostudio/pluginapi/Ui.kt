package com.jmwl.gostudio.pluginapi

import androidx.compose.ui.graphics.vector.ImageVector
import java.io.File

interface Ui {
    fun icon(name: String): ImageVector?
    fun toast(message: String)
    suspend fun confirm(title: String, message: String, confirmText: String = "确定", cancelText: String? = "取消"): Boolean
    suspend fun prompt(title: String, message: String = "", initial: String = ""): String?
    suspend fun choose(title: String, options: List<Choice>): Choice?
    suspend fun <T> withProgress(title: String, block: suspend (Progress) -> T): T
    suspend fun openSheet(viewId: String, title: String? = null, input: Any? = null): Any?
    suspend fun openPage(viewId: String, input: Any? = null): Any?
    suspend fun openScreen(viewId: String, input: Any? = null): Any?
    suspend fun openWeb(url: String, title: String? = null)
    fun openFile(file: String, symbol: String? = null)
    fun showFloating(viewId: String, input: Any? = null): FloatingHandle
    fun saveToDownloads(file: File): Boolean
    suspend fun installApk(file: File): Boolean
    fun share(file: File, mimeType: String)

    data class Choice(val id: String, val label: String)

    fun interface Progress {
        fun update(message: String, percent: Int?)
    }
}

interface FloatingHandle {
    fun close()
}
