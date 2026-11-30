package com.gostudio.appui.designer

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.gostudio.appui.appui_icon

internal const val MOTION_FAST = 160
internal const val MOTION_BASE = 260
internal const val PRESS_SCALE = 0.96f

internal val soft_ease: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
internal val quiet_ease: Easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
internal val springy_ease: Easing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

private val missing_icon: ImageVector = ImageVector.Builder(
    name = "MissingIcon",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f
).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f) {
        moveTo(5f, 5f)
        lineTo(19f, 5f)
        lineTo(19f, 19f)
        lineTo(5f, 19f)
        close()
    }
}.build()

@Composable
internal fun designer_icon(name: String): ImageVector = appui_icon(name) ?: missing_icon
