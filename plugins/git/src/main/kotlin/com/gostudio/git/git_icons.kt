package com.gostudio.git

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp

val local_git_icons = staticCompositionLocalOf<(String) -> ImageVector?> { { null } }

/** 按名称渲染宿主注册的图标,宿主未提供该名称时整体不占位。 */
@Composable
internal fun git_icon(
    name: String,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    content_description: String? = null
) {
    val vector = local_git_icons.current(name) ?: return
    Icon(
        imageVector = vector,
        contentDescription = content_description,
        tint = tint,
        modifier = modifier.size(size)
    )
}
