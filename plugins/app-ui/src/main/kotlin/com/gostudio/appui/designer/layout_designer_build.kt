package com.gostudio.appui.designer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.expandVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.appui.designer_colors

@Composable
internal fun designer_build_overlay(
    state: designer_build_state,
    log_open: Boolean,
    on_open_log: () -> Unit,
    on_close_log: () -> Unit,
    on_stop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = designer_colors()

    Box(modifier.fillMaxSize()) {
        val pill_visible = state.running && !log_open
        AnimatedVisibility(
            visible = pill_visible,
            enter = fadeIn(tween(MOTION_BASE)) + expandVertically(expandFrom = Alignment.Top, animationSpec = tween(MOTION_BASE, easing = quiet_ease)),
            exit = fadeOut(tween(MOTION_FAST)) + shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = tween(MOTION_BASE, easing = soft_ease)),

            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(start = DESIGNER_PALETTE_WIDTH, top = 8.dp)
        ) {
            val last_line = state.lines.lastOrNull()?.text
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.dialog_bg,
                shadowElevation = 8.dp,
                modifier = Modifier.clickable(onClick = on_open_log)
            ) {
                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .padding(start = 12.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = colors.editor_icon,
                        trackColor = Color.Transparent
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("正在构建…", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.editor_text)
                    if (last_line != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = last_line,
                            fontSize = 10.sp,
                            color = colors.editor_hint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 110.dp)
                        )
                    }
                    designer_icon_button(
                        icon = designer_icon("Stop"),
                        content_description = "停止构建",
                        tint = colors.danger,
                        on_click = on_stop
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = log_open,
            enter = slideInVertically(animationSpec = tween(MOTION_BASE, easing = quiet_ease)) { it } +
                fadeIn(tween(MOTION_FAST)),
            exit = slideOutVertically(animationSpec = tween(MOTION_BASE, easing = soft_ease)) { it } +
                fadeOut(tween(MOTION_FAST)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            designer_build_log(state, on_close_log, on_stop, modifier = Modifier.fillMaxWidth().fillMaxHeight(0.62f))
        }
    }
}

@Composable
private fun designer_build_log(
    state: designer_build_state,
    on_close: () -> Unit,
    on_stop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = designer_colors()
    val list_state = rememberLazyListState()

    var follow_bottom by remember { mutableStateOf(true) }
    val scroll_connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) follow_bottom = false
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!list_state.canScrollForward) follow_bottom = true
                return Offset.Zero
            }
        }
    }
    val line_count = state.lines.size
    LaunchedEffect(line_count) {
        if (follow_bottom && line_count > 0) list_state.scrollToItem(line_count - 1)
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        color = colors.dialog_bg,
        shadowElevation = 10.dp
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (state.running) "正在构建" else if (state.failed) "构建失败" else "构建输出",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.failed) colors.danger else colors.dialog_text
                    )
                    Text(
                        text = "${state.lines.size} 行",
                        fontSize = 10.sp,
                        color = colors.dialog_hint
                    )
                }
                if (state.running) {
                    designer_icon_button(
                        icon = designer_icon("Stop"),
                        content_description = "停止构建",
                        tint = colors.danger,
                        on_click = on_stop
                    )
                }
                designer_icon_button(
                    icon = designer_icon("Close"),
                    content_description = "收起构建日志",
                    tint = colors.dialog_hint,
                    on_click = on_close
                )
            }

            if (state.lines.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("还没有输出", fontSize = 12.sp, color = colors.dialog_hint)
                }
            } else {
                LazyColumn(
                    state = list_state,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .nestedScroll(scroll_connection)
                ) {
                    itemsIndexed(state.lines, key = { index, _ -> index }) { _, line ->
                        Text(
                            text = line.text,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace,
                            color = when (line.level) {
                                build_line_level.ERROR -> colors.danger
                                build_line_level.WARNING -> colors.dialog_icon
                                build_line_level.NORMAL -> colors.dialog_text
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 1.dp)
                        )
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
}
