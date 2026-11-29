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
    /** 在编辑器里从右侧滑入面板,打开本插件 `container = "editor.side"` 的视图;当前不在编辑器里时自动按 [openPage] 打开。 */
    suspend fun openSide(viewId: String, input: Any? = null): Any? = openPage(viewId, input)
    suspend fun openWeb(url: String, title: String? = null)
    fun openFile(file: String, symbol: String? = null)
    /** 把目录登记为项目并打开编辑器(补项目配置、加入最近项目);目录不是 GoStudio 项目或无法处理时返回 false,克隆完仓库用它把结果交给宿主。 */
    suspend fun importProject(dir: String): Boolean = false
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
