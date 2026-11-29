package com.jmwl.gostudio.pluginapi

import android.app.Activity
import androidx.compose.runtime.Composable

interface Views {
    fun register(id: String, content: @Composable (UiScope) -> Unit)
}

interface UiScope {
    val plugin: PluginSelf
    val project: ProjectHandle?
    val input: Any?
    val activity: Activity?
    /** 这个视图当前显示在哪一种容器里(取值见 [UiContainers]);同一个视图可能出现在不同容器,按它决定要不要自己画顶栏。 */
    val container: String get() = ""
    fun setTitle(title: String)
    fun close(result: Any? = null)
}

/** 容器标识常量,与清单视图 `container` 字段的取值一致。 */
object UiContainers {
    const val SHEET = "sheet"
    const val PAGE = "page"
    const val SCREEN = "screen"
    const val EDITOR_PANEL = "editor.panel"
    const val EDITOR_OUTPUT = "editor.output"
    const val EDITOR_SIDE = "editor.side"
    const val HOME_TAB = "home.tab"
    const val FLOATING = "floating"
}
