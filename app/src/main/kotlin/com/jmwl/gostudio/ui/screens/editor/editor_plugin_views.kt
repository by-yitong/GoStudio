package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jmwl.gostudio.pluginruntime.view_def
import com.jmwl.gostudio.plugins.host.editor_project_holder
import com.jmwl.gostudio.plugins.host.plugin_self_of
import com.jmwl.gostudio.plugins.host.plugin_view_host
import com.jmwl.gostudio.plugins.host.plugin_view_scope

internal fun plugin_view_tab_key(owner: String, view_id: String): String = "plugin:$owner/$view_id"

/** 每插件最多 max_per_owner 个页签,超出的按 page 处理(不由页签容器展示) */
internal fun editor_limited_views(views: List<view_def>, container: String, max_per_owner: Int = 2): List<view_def> {
    val per_owner = HashMap<String, Int>()
    return views.filter { def ->
        if (def.container != container) return@filter false
        val count = per_owner.getOrPut(def.owner) { 0 }
        if (count >= max_per_owner) return@filter false
        per_owner[def.owner] = count + 1
        true
    }
}

@Composable
internal fun editor_plugin_view_content(
    owner: String,
    view_id: String,
    on_unavailable: () -> Unit,
    modifier: Modifier = Modifier
) {
    val plugin = remember(owner) { plugin_self_of(owner) }
    if (plugin == null) {
        LaunchedEffect(owner) { on_unavailable() }
        return
    }
    val scope = remember(owner, view_id) {
        plugin_view_scope(
            plugin = plugin,
            project = editor_project_holder.current,
            input = null,
            activity = null,
            container = com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry.views.value
                .firstOrNull { it.owner == owner && it.id == view_id }?.container
                ?: com.jmwl.gostudio.pluginapi.UiContainers.EDITOR_PANEL,
            on_title = {},
            on_close = { on_unavailable() }
        )
    }
    Box(modifier = modifier) {
        plugin_view_host(owner, view_id, scope, on_unavailable = on_unavailable)
    }
}
