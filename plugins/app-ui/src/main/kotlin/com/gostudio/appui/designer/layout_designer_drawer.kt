package com.gostudio.appui.designer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.gostudio.appui.designer_colors

@Composable
internal fun BoxScope.designer_drawer(
    visible: Boolean,
    from_start: Boolean,
    width: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val direction = if (from_start) -1 else 1
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(animationSpec = tween(MOTION_BASE, easing = quiet_ease)) { direction * it } +
            fadeIn(tween(MOTION_FAST)),
        exit = slideOutHorizontally(animationSpec = tween(MOTION_BASE, easing = soft_ease)) { direction * it } +
            fadeOut(tween(MOTION_FAST)),
        modifier = modifier
            .align(if (from_start) Alignment.TopStart else Alignment.TopEnd)
            .fillMaxHeight()
            .width(width)
    ) {
        content()
    }
}

@Composable
internal fun BoxScope.designer_scrim(visible: Boolean, on_dismiss: () -> Unit) {
    val colors = designer_colors()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(MOTION_BASE)),
        exit = fadeOut(tween(MOTION_FAST)),
        modifier = Modifier.matchParentSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.editor_bg.copy(alpha = 0.4f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = on_dismiss
                )
        )
    }
}
