package com.gostudio.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.launch

/**
 * 课程轨道页：轨道标题 + 课程卡片列表（完成状态 / 预计时长 / 步数进度）。
 * 顶栏与返回由宿主整页容器提供。
 */
@Composable
fun learn_track_screen(scope: UiScope, services: PluginContext, progress: learn_progress) {
    val colors = app_theme_provider.colors
    val coroutine = rememberCoroutineScope()
    val track_id = scope.input as? String ?: ""
    val track = remember(track_id) { learn_content.tracks.firstOrNull { it.id == track_id } }
    if (track == null) {
        LaunchedEffect(track_id) { scope.close() }
        return
    }
    LaunchedEffect(track.id, track.title) { scope.setTitle(track.title) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(track.lessons, key = { it.id }) { lesson ->
            val done = remember(lesson.id) { progress.completed_steps(lesson.id) }
            val completed_count = lesson.steps.count { it.id in done }
            val lesson_done = completed_count >= lesson.steps.size
            val accent = Color(track.accent_color.toInt())

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.card_bg)
                    .clickable {
                        coroutine.launch { services.ui.openPage("lesson", input = lesson_input(lesson.id, 0)) }
                    }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (lesson_done) colors.success_bg else accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (lesson_done) {
                        learn_icon("CheckCircle", colors.success, 22.dp, "已完成")
                    } else {
                        Text(
                            text = "${track.lessons.indexOf(lesson) + 1}",
                            color = accent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = lesson.title,
                        color = colors.card_text_title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = lesson.summary,
                        color = colors.card_text_subtitle,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        learn_icon("Schedule", colors.card_chevron, 12.dp)
                        Text(
                            text = "${lesson.est_minutes} 分钟 · ${completed_count}/${lesson.steps.size} 步",
                            color = colors.card_chevron,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
