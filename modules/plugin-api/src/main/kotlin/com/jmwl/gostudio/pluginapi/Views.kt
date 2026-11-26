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
    fun setTitle(title: String)
    fun close(result: Any? = null)
}
