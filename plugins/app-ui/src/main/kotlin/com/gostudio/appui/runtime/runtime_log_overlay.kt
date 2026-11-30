package com.gostudio.appui.runtime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gostudio.appui.designer.MOTION_BASE
import com.gostudio.appui.designer.MOTION_FAST
import com.gostudio.appui.designer.PRESS_SCALE
import com.gostudio.appui.designer_colors
import com.gostudio.appui.designer.quiet_ease
import com.gostudio.appui.designer.soft_ease
import com.gostudio.appui.designer.springy_ease
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PANEL_MAX_HEIGHT_FRACTION = 0.46f
private val BUTTON_SIZE = 46.dp
private val EDGE_MARGIN = 16.dp
private val PANEL_SHAPE = RoundedCornerShape(16.dp)
private val fallback_icon: ImageVector = ImageVector.Builder(
    name = "RuntimeLogLines",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f
).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
        moveTo(5f, 7f)
        lineTo(19f, 7f)
        moveTo(5f, 12f)
        lineTo(19f, 12f)
        moveTo(5f, 17f)
        lineTo(13f, 17f)
    }
}.build()

internal fun ViewGroup.attach_runtime_log_overlay(
    state: runtime_log_state,
    colors: designer_colors,
    icon_of: (String) -> ImageVector?
) {
    val view = ComposeView(context).apply {
        setContent { runtime_log_floating(state, colors, icon_of) }
    }
    addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
}

@Composable
internal fun runtime_log_floating(
    state: runtime_log_state,
    colors: designer_colors,
    icon_of: (String) -> ImageVector?,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        val density = LocalDensity.current
        val button_px = with(density) { BUTTON_SIZE.toPx() }
        val margin_px = with(density) { EDGE_MARGIN.toPx() }
        val width_px = constraints.maxWidth.toFloat()
        val height_px = constraints.maxHeight.toFloat()
        val scope = rememberCoroutineScope()

        val x = remember {
            Animatable(if (state.button_x.isNaN()) width_px - button_px - margin_px else state.button_x)
        }
        val y = remember {
            Animatable(if (state.button_y.isNaN()) height_px - button_px - margin_px else state.button_y)
        }
        val left_limit = margin_px
        val right_limit = (width_px - button_px - margin_px).coerceAtLeast(left_limit)
        val top_limit = margin_px
        val bottom_limit = (height_px - button_px - margin_px).coerceAtLeast(top_limit)

        fun settle() {
            val target_x = if (x.value + button_px / 2f < width_px / 2f) left_limit else right_limit
            val target_y = y.value.coerceIn(top_limit, bottom_limit)
            state.button_x = target_x
            state.button_y = target_y
            scope.launch {
                x.animateTo(target_x, tween(MOTION_BASE, easing = soft_ease))
            }
            scope.launch {
                y.animateTo(target_y, tween(MOTION_BASE, easing = soft_ease))
            }
        }

        AnimatedVisibility(
            visible = !state.open,
            enter = fadeIn(tween(MOTION_BASE)) +
                scaleIn(initialScale = 0.6f, animationSpec = tween(MOTION_BASE, easing = springy_ease)),
            exit = fadeOut(tween(MOTION_FAST)) + scaleOut(targetScale = 0.6f, animationSpec = tween(MOTION_FAST)),
            modifier = Modifier
                .offset { IntOffset(x.value.toInt(), y.value.toInt()) }
                .zIndex(1f)
        ) {
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            Box(Modifier.size(BUTTON_SIZE)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val scale = if (pressed) PRESS_SCALE else 1f
                            scaleX = scale
                            scaleY = scale
                        }
                        .shadow(6.dp, CircleShape)
                        .clip(CircleShape)
                        .background(colors.dialog_bg)
                        .border(1.dp, colors.editor_divider, CircleShape)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragEnd = { settle() },
                                onDragCancel = { settle() },
                                onDrag = { change, amount ->
                                    change.consume()
                                    scope.launch {
                                        x.snapTo((x.value + amount.x).coerceIn(0f, width_px - button_px))
                                        y.snapTo((y.value + amount.y).coerceIn(0f, height_px - button_px))
                                    }
                                }
                            )
                        }
                        .clickable(interactionSource = interaction, indication = null) { state.show() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon_of("Notes") ?: fallback_icon,
                        contentDescription = "运行日志",
                        tint = colors.dialog_text,
                        modifier = Modifier.size(22.dp)
                    )
                }
                if (state.unseen > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-5).dp)
                            .height(18.dp)
                            .widthIn(min = 18.dp)
                            .clip(CircleShape)
                            .background(if (state.unseen_has_problem) colors.danger else colors.dialog_icon)
                            .padding(horizontal = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (state.unseen > 99) "99+" else state.unseen.toString(),
                            fontSize = 10.sp,
                            lineHeight = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.dialog_clone_text,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = state.open,
            enter = slideInVertically(animationSpec = tween(MOTION_BASE, easing = quiet_ease)) { it / 3 } +
                fadeIn(tween(MOTION_BASE)),
            exit = slideOutVertically(animationSpec = tween(MOTION_BASE, easing = soft_ease)) { it / 3 } +
                fadeOut(tween(MOTION_FAST)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            runtime_log_panel(
                state,
                colors,
                icon_of,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight * PANEL_MAX_HEIGHT_FRACTION)
            )
        }
    }
}

@Composable
private fun runtime_log_panel(
    state: runtime_log_state,
    colors: designer_colors,
    icon_of: (String) -> ImageVector?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scroll = rememberScrollState()

    var follow_bottom by remember { mutableStateOf(true) }
    val scroll_connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) follow_bottom = false
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!scroll.canScrollForward) follow_bottom = true
                return Offset.Zero
            }
        }
    }
    val line_count = state.lines.size
    LaunchedEffect(line_count) {
        if (follow_bottom && line_count > 0) scroll.scrollTo(scroll.maxValue)
    }

    var pull by remember { mutableFloatStateOf(0f) }
    val dismiss_threshold = with(density) { 72.dp.toPx() }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1400)
            copied = false
        }
    }

    Surface(
        modifier = modifier.graphicsLayer { translationY = pull.coerceAtLeast(0f) },
        shape = PANEL_SHAPE,
        color = colors.dialog_bg,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, colors.editor_divider)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = {
                                if (pull > dismiss_threshold) state.hide()
                                pull = 0f
                            },
                            onDragCancel = { pull = 0f },
                            onDrag = { change, amount ->
                                change.consume()
                                pull += amount.y
                            }
                        )
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.dialog_hint.copy(alpha = 0.45f))
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(start = 18.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "运行日志",
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.dialog_text
                        )
                        val problems = state.lines.count { it.level != runtime_log_level.NORMAL }
                        Text(
                            text = when {
                                state.lines.isEmpty() -> "暂无输出"
                                problems > 0 -> "${state.lines.size} 行 · $problems 条警告或错误"
                                else -> "${state.lines.size} 行"
                            },
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            color = if (problems > 0) colors.danger else colors.dialog_hint
                        )
                    }
                    log_icon_button(
                        icon = (if (copied) icon_of("Check") else icon_of("ContentCopy")) ?: fallback_icon,
                        description = "复制全部日志",
                        tint = if (copied) colors.dialog_icon else colors.dialog_hint,
                        enabled = state.lines.isNotEmpty(),
                        colors = colors
                    ) {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText("GoStudio 运行日志", state.lines.joinToString("\n") { it.text })
                        )
                        copied = true
                    }
                    log_icon_button(
                        icon = icon_of("Delete") ?: fallback_icon,
                        description = "清空日志",
                        tint = colors.dialog_hint,
                        enabled = state.lines.isNotEmpty(),
                        colors = colors
                    ) {
                        state.clear()
                    }
                    log_icon_button(
                        icon = icon_of("Close") ?: fallback_icon,
                        description = "收起日志",
                        tint = colors.dialog_hint,
                        colors = colors
                    ) {
                        state.hide()
                    }
                }
            }

            val lines = state.lines
            if (lines.isEmpty()) {
                Text(
                    text = "程序里的打印和报错会显示在这里",
                    fontSize = 11.sp,
                    color = colors.dialog_hint,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)
                )
            } else {
                SelectionContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nestedScroll(scroll_connection)
                        .verticalScroll(scroll)
                        .padding(start = 18.dp, end = 14.dp, bottom = 14.dp)
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        lines.forEach { line ->
                            Text(
                                text = line.text,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                fontFamily = FontFamily.Monospace,
                                color = when (line.level) {
                                    runtime_log_level.ERROR -> colors.danger
                                    runtime_log_level.WARNING -> colors.dialog_icon
                                    runtime_log_level.NORMAL -> colors.dialog_text
                                },
                                softWrap = true
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun log_icon_button(
    icon: ImageVector,
    description: String,
    tint: Color,
    colors: designer_colors,
    enabled: Boolean = true,
    on_click: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .padding(2.dp)
            .size(34.dp)
            .clip(CircleShape)
            .background(if (pressed && enabled) colors.dialog_icon.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = on_click),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) tint else tint.copy(alpha = 0.3f),
            modifier = Modifier.size(18.dp)
        )
    }
}
