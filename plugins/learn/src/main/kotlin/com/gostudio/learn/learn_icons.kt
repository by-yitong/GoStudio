package com.gostudio.learn

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp

val local_learn_icons = staticCompositionLocalOf<(String) -> ImageVector?> { { _ -> null } }

/** 按名称渲染宿主注册的图标,宿主未提供该名称时整体不占位。 */
@Composable
internal fun learn_icon(
    name: String,
    tint: Color,
    size: Dp,
    contentDescription: String? = null
) {
    val vector = local_learn_icons.current(name) ?: return
    Icon(
        imageVector = vector,
        contentDescription = contentDescription,
        tint = tint,
        modifier = Modifier.size(size)
    )
}
