package com.gostudio.ai.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.jmwl.gostudio.pluginapi.PluginContext

val local_ai_icons = staticCompositionLocalOf<(String) -> ImageVector?> { { _ -> null } }

val Local_ai_services = staticCompositionLocalOf<PluginContext?> { null }

/** 按名字取宿主图标渲染；主名缺失时用 fallback_name 兜底，都没有则不渲染 */
@Composable
internal fun ai_icon(
    name: String,
    tint: Color,
    size: Dp,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    fallback_name: String? = null
) {
    val vector = local_ai_icons.current(name)
        ?: fallback_name?.let { local_ai_icons.current(it) }
        ?: return
    Icon(
        imageVector = vector,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size)
    )
}
