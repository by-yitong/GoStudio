package com.jmwl.gostudio.designer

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
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.theme.motion

/**
 * 从屏幕侧边滑进来的抽屉：左边是组件树，右边是属性面板。高度占满整个屏幕（顶栏、操作栏都被盖住），
 * 开合只是自己滑进滑出，页面上的别的东西都不动。
 *
 * 只负责位置和动画；抽屉自己的底色、圆角、投影由 [content] 画。
 * 在它自己的函数里声明，外面只有 BoxScope 一个接收者：
 * 嵌在 Column 里的 Box 中直接调 AnimatedVisibility 会认到 Column 的那个重载上去。
 *
 * @param from_start true = 贴着左边滑进来（组件树），false = 贴着右边（属性面板）
 */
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
        enter = slideInHorizontally(animationSpec = tween(motion.BASE, easing = motion.quiet)) { direction * it } +
            fadeIn(tween(motion.FAST)),
        exit = slideOutHorizontally(animationSpec = tween(motion.BASE, easing = motion.soft)) { direction * it } +
            fadeOut(tween(motion.FAST)),
        modifier = modifier
            .align(if (from_start) Alignment.TopStart else Alignment.TopEnd)
            .fillMaxHeight()
            .width(width)
    ) {
        content()
    }
}

/** 抽屉后面那层半透明的底色：把抽屉以外的点击都接住，点一下就收起抽屉，不会穿到下面的页面上。 */
@Composable
internal fun BoxScope.designer_scrim(visible: Boolean, on_dismiss: () -> Unit) {
    val colors = app_theme_provider.colors
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(motion.BASE)),
        exit = fadeOut(tween(motion.FAST)),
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
