package com.jmwl.gostudio.runtime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Subject
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.theme.motion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class runtime_log_level { NORMAL, WARNING, ERROR }

/** 一行运行日志算正常、警告还是错误。 */
internal fun runtime_log_level_of(line: String): runtime_log_level {
    val lower = line.lowercase()
    return when {
        line.startsWith("错误") || "失败" in line || "panic:" in lower ||
            "error" in lower || "exception" in lower -> runtime_log_level.ERROR
        line.startsWith("警告") || "warning" in lower -> runtime_log_level.WARNING
        else -> runtime_log_level.NORMAL
    }
}

internal class runtime_log_line(val text: String, val level: runtime_log_level)

/**
 * 运行日志的内容和浮层的开合状态。Activity 在主线程往里 [append]，浮层照着它画。
 *
 * @property open 日志面板展开着；收着的时候只剩一枚悬浮按钮
 * @property unseen 面板收着之后来了多少行没看过的日志（悬浮按钮上的角标）
 */
internal class runtime_log_state {
    val lines = mutableStateListOf<runtime_log_line>()
    var open by mutableStateOf(open_by_default)
    var unseen by mutableIntStateOf(0)
    /** 没看过的日志里有错误或警告：角标标红。 */
    var unseen_has_problem by mutableStateOf(false)

    fun append(text: String) {
        val line = runtime_log_line(text, runtime_log_level_of(text))
        lines += line
        while (lines.size > max_lines) lines.removeAt(0)
        if (!open) {
            unseen++
            if (line.level != runtime_log_level.NORMAL) unseen_has_problem = true
        }
    }

    fun show() {
        open = true
        open_by_default = true
        unseen = 0
        unseen_has_problem = false
    }

    fun hide() {
        open = false
        open_by_default = false
    }

    fun clear() {
        lines.clear()
        unseen = 0
        unseen_has_problem = false
    }

    companion object {
        private const val max_lines = 400

        /** 用户上一次是把日志开着还是收着：同一次使用里，下次运行沿用它，不用回回手动关。 */
        var open_by_default = true
    }
}

private val BUTTON_SIZE = 46.dp
private val EDGE_MARGIN = 16.dp

/** 日志面板最多占屏幕高度的这么一部分，再多就自己在面板里滚。 */
private const val PANEL_MAX_HEIGHT_FRACTION = 0.46f

/**
 * 把日志浮层挂到运行界面的内容上：一枚能拖着走的悬浮按钮，点开是一块浮在底部的日志面板。
 * 被运行的项目自己的界面在下面照常可点——浮层只在按钮和面板自己身上拦触摸。
 */
internal fun AppCompatActivity.attach_runtime_log_overlay(parent: ViewGroup, state: runtime_log_state) {
    val view = ComposeView(this).apply {
        setContent {
            // 系统栏归被运行的项目管（status_bar_color 那些接口），这里只借 IDE 的配色
            app_theme_provider(manage_system_bars = false) { runtime_log_floating(state) }
        }
    }
    parent.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
}

@Composable
internal fun runtime_log_floating(state: runtime_log_state, modifier: Modifier = Modifier) {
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

        // 按钮停在哪：没拖过就在右下角；拖过的话记住位置（转屏、重建界面后还在），并夹回当前范围
        var saved_x by rememberSaveable { mutableFloatStateOf(Float.NaN) }
        var saved_y by rememberSaveable { mutableFloatStateOf(Float.NaN) }
        val x = remember {
            Animatable(if (saved_x.isNaN()) width_px - button_px - margin_px else saved_x)
        }
        val y = remember {
            Animatable(if (saved_y.isNaN()) height_px - button_px - margin_px else saved_y)
        }
        val left_limit = margin_px
        val right_limit = (width_px - button_px - margin_px).coerceAtLeast(left_limit)
        val top_limit = margin_px
        val bottom_limit = (height_px - button_px - margin_px).coerceAtLeast(top_limit)

        /** 松手后贴到离得近的那一边。 */
        fun settle() {
            val target_x = if (x.value + button_px / 2f < width_px / 2f) left_limit else right_limit
            val target_y = y.value.coerceIn(top_limit, bottom_limit)
            saved_x = target_x
            saved_y = target_y
            scope.launch {
                x.animateTo(target_x, tween(motion.BASE, easing = motion.soft))
            }
            scope.launch {
                y.animateTo(target_y, tween(motion.BASE, easing = motion.soft))
            }
        }

        // 悬浮按钮：面板开着时藏起来
        AnimatedVisibility(
            visible = !state.open,
            enter = fadeIn(tween(motion.BASE)) + scaleIn(initialScale = 0.6f, animationSpec = tween(motion.BASE, easing = motion.springy)),
            exit = fadeOut(tween(motion.FAST)) + scaleOut(targetScale = 0.6f, animationSpec = tween(motion.FAST)),
            modifier = Modifier
                .offset { IntOffset(x.value.toInt(), y.value.toInt()) }
                .zIndex(1f)
        ) {
            val colors = app_theme_provider.colors
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            // 外面这层不裁剪：角标要探出圆按钮的边
            Box(Modifier.size(BUTTON_SIZE)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val scale = if (pressed) motion.PRESS_SCALE else 1f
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
                        imageVector = Icons.Default.Subject,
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

        // 日志面板：浮在底部，和两边、底边都留一点空
        AnimatedVisibility(
            visible = state.open,
            enter = slideInVertically(animationSpec = tween(motion.BASE, easing = motion.quiet)) { it / 3 } +
                fadeIn(tween(motion.BASE)),
            exit = slideOutVertically(animationSpec = tween(motion.BASE, easing = motion.soft)) { it / 3 } +
                fadeOut(tween(motion.FAST)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            runtime_log_panel(
                state,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight * PANEL_MAX_HEIGHT_FRACTION)
            )
        }
    }
}

/**
 * 日志面板本体：顶部一条可以往下拽的手柄，一行标题和三个操作（复制全部、清空、收起），下面是可选中的日志。
 * 新日志进来时自动跟到底；往上翻旧日志时不来抢，翻回底部才继续跟。
 */
@Composable
private fun runtime_log_panel(state: runtime_log_state, modifier: Modifier = Modifier) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    var follow_bottom by remember { mutableStateOf(true) }
    val scroll_connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // 手指往下拽 = 往回翻旧日志，离开底部之后不再自动跟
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

    // 往下拽手柄收起面板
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
        shape = RoundedCornerShape(22.dp),
        color = colors.dialog_bg,
        shadowElevation = 12.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.editor_divider)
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
                        .clip(RoundedCornerShape(2.dp))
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
                        Text("运行日志", fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.dialog_text)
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
                        icon = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                        description = "复制全部日志",
                        tint = if (copied) colors.dialog_icon else colors.dialog_hint,
                        enabled = state.lines.isNotEmpty()
                    ) {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText("GoStudio 运行日志", state.lines.joinToString("\n") { it.text })
                        )
                        copied = true
                    }
                    log_icon_button(Icons.Default.DeleteSweep, "清空日志", colors.dialog_hint, enabled = state.lines.isNotEmpty()) {
                        state.clear()
                    }
                    log_icon_button(Icons.Default.Close, "收起日志", colors.dialog_hint) { state.hide() }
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

/** 面板标题行上的小图标键：36dp 的热区，按下有一圈淡底。 */
@Composable
private fun log_icon_button(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: androidx.compose.ui.graphics.Color,
    enabled: Boolean = true,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .padding(2.dp)
            .size(34.dp)
            .clip(CircleShape)
            .background(if (pressed && enabled) colors.dialog_icon.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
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
