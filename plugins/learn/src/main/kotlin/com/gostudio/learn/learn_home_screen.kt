package com.gostudio.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
 * 「学习」首页标签：课程目录主体（继续学习卡 + 分组轨道卡）。
 */
@Composable
fun learn_home_view(scope: UiScope, services: PluginContext, progress: learn_progress, catalog: learn_catalog) {
    val coroutine = rememberCoroutineScope()
    learn_catalog_content(
        on_open_track = { track_id ->
            coroutine.launch { services.ui.openPage("track", input = track_id) }
        },
        on_resume = { lesson_id, step_index ->
            coroutine.launch { services.ui.openPage("lesson", input = lesson_input(lesson_id, step_index)) }
        },
        progress = progress,
        modifier = Modifier.fillMaxSize(),
        show_header = true,
        catalog = catalog
    )
}

/**
 * 学习目录主体：继续学习卡 + 分组轨道卡。
 */
@Composable
fun learn_catalog_content(
    on_open_track: (String) -> Unit,
    on_resume: (lesson_id: String, step_index: Int) -> Unit,
    progress: learn_progress,
    modifier: Modifier = Modifier,
    show_header: Boolean = false,
    catalog: learn_catalog = learn_catalog.builtin_only
) {
    val colors = app_theme_provider.colors
    val resume = remember { progress.resume() }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (show_header) {
            item(key = "header") {
                Text(
                    text = "学习",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.title_large
                )
            }
        }
        if (resume != null) {
            item(key = "resume") {
                resume_card(resume) {
                    on_resume(resume.lesson_id, resume.step_index)
                }
            }
        }

        catalog.tracks.groupBy { it.category }.forEach { (category, tracks) ->
            item(key = "cat-$category") {
                Text(
                    text = category,
                    color = colors.section_title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                )
            }
            items(tracks, key = { it.id }) { track ->
                track_card(track, progress) { on_open_track(track.id) }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun resume_card(
    resume: learn_progress.resume_point,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.card_bg)
            .clickable(onClick = on_click)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            learn_icon("PlayArrow", colors.title_highlight, 20.dp)
            Text(
                "继续学习",
                color = colors.title_highlight,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            text = "${resume.track_title} · ${resume.lesson_title}",
            color = colors.card_text_title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LinearProgressIndicator(
                progress = { resume.fraction },
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = colors.title_highlight,
                trackColor = colors.card_icon_bg
            )
            learn_icon("ArrowForward", colors.card_chevron, 16.dp)
        }
    }
}

@Composable
private fun track_card(
    track: learn_track,
    progress: learn_progress,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    val accent = Color(track.accent_color.toInt())
    // 轨道完成度 = 已完成课程（全部 step 完成）/ 总课程
    val completed_lessons = track.lessons.count { lesson ->
        val done = progress.completed_steps(lesson.id)
        lesson.steps.all { it.id in done }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.card_bg)
            .border(1.dp, colors.editor_divider, RoundedCornerShape(14.dp))
            .clickable(onClick = on_click)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "${track.title.take(1)}",
                color = accent,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = track.title,
                color = colors.card_text_title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = track.subtitle,
                color = colors.card_text_subtitle,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (completed_lessons > 0) "已完成 $completed_lessons/${track.lessons.size} 课"
                else "${track.lessons.size} 课",
                color = colors.card_chevron,
                fontSize = 11.sp
            )
        }
        learn_icon("ArrowForward", colors.card_chevron, 16.dp)
    }
}
