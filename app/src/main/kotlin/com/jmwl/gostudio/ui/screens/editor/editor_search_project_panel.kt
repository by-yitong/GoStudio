package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.project.project_search_hit
import com.jmwl.gostudio.project.project_search_options
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun editor_search_project_panel(
    project_root_path: String,
    on_search: suspend (String, project_search_options) -> List<project_search_hit>,
    on_open_hit: (project_search_hit) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    var query by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(project_search_options()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var hits by remember { mutableStateOf<List<project_search_hit>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var search_job by remember { mutableStateOf<Job?>(null) }

    fun run_search(keyword: String) {
        search_job?.cancel()
        hits = emptyList()
        error = null
        if (keyword.isBlank() || project_root_path.isBlank()) {
            searching = false
            searched = false
            return
        }
        val current_options = options
        search_job = scope.launch {
            searching = true
            val result = try {
                Result.success(on_search(keyword, current_options))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (problem: Exception) {
                Result.failure(problem)
            }
            searching = false
            searched = true
            result.fold(
                onSuccess = { hits = it },
                onFailure = {
                    hits = emptyList()
                    error = it.message ?: "搜索失败"
                }
            )
        }
    }

    fun on_query_change(next: String) {
        query = next
        search_job?.cancel()
        search_job = scope.launch {
            delay(250)
            run_search(query)
        }
    }

    fun toggle(option: project_search_options.() -> project_search_options) {
        options = options.option()
        if (query.isNotBlank()) run_search(query)
    }

    val grouped = remember(hits) { hits.groupBy { it.path } }

    Column(modifier.fillMaxSize().imePadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp)
                .height(44.dp)
                .background(colors.editor_button_bg, RoundedCornerShape(10.dp))
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = colors.editor_hint,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = if (options.file_names) "按文件名或路径找文件" else "搜索项目里的文本",
                        color = colors.editor_hint,
                        fontSize = 14.sp,
                        maxLines = 1
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { on_query_change(it) },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.editor_text, fontSize = 14.sp),
                    cursorBrush = SolidColor(colors.editor_icon),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            search_job?.cancel()
                            query = ""
                            hits = emptyList()
                            searched = false
                            searching = false
                            error = null
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "清空",
                        tint = colors.editor_hint,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            editor_search_option("文件名", options.file_names) { toggle { copy(file_names = !file_names) } }
            editor_search_option("区分大小写", options.match_case) { toggle { copy(match_case = !match_case) } }
            if (!options.file_names) {
                editor_search_option("全词", options.whole_word) { toggle { copy(whole_word = !whole_word) } }
                editor_search_option("正则", options.regex) { toggle { copy(regex = !regex) } }
            }
            Spacer(Modifier.weight(1f))
            if (searched && error == null) {
                Text(
                    text = if (options.file_names) "${hits.size} 个文件" else "${hits.size} 处 · ${grouped.size} 个文件",
                    color = colors.editor_hint,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
        when {
            error != null -> Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Text(error!!, color = colors.danger, fontSize = 13.sp)
            }
            !searched && !searching -> Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (options.file_names) "输入文件名或路径的一部分，比如 login 或 sdk/ui" else "输入关键字,在项目里的代码、布局、配置等文本文件中查找",
                    color = colors.editor_hint,
                    fontSize = 13.sp
                )
            }
            searched && hits.isEmpty() -> Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Text("没有找到「${query.trim()}」", color = colors.editor_hint, fontSize = 13.sp)
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp)
            ) {
                if (options.file_names) {
                    items(hits, key = { "file-${it.path}" }) { hit ->
                        editor_search_file_row(hit, on_open_hit)
                    }
                }
                grouped.takeIf { !options.file_names }?.forEach { (path, file_hits) ->
                    item(key = "file-$path") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.editor_sidebar_selected_bg.copy(alpha = 0.4f))
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = file_hits.first().relative_path,
                                color = colors.editor_text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(text = "${file_hits.size} 处", color = colors.editor_hint, fontSize = 11.sp)
                        }
                    }
                    items(file_hits, key = { "hit-$path-${it.line}" }) { hit ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { on_open_hit(hit) }
                                .padding(start = 24.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)
                        ) {
                            Text(text = "行 ${hit.line}", color = colors.editor_hint, fontSize = 10.sp)
                            Text(
                                text = editor_search_preview(hit, highlight = colors.title_highlight),
                                color = colors.editor_text,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun editor_search_file_row(hit: project_search_hit, on_open_hit: (project_search_hit) -> Unit) {
    val colors = app_theme_provider.colors
    val name_start = hit.relative_path.length - hit.file_name.length
    val start = (hit.match_start - name_start).coerceAtLeast(0)
    val end = (hit.match_end - name_start).coerceIn(start, hit.file_name.length)
    val directory = hit.relative_path.substringBeforeLast('/', "")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { on_open_hit(hit) }
            .padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        Text(
            text = buildAnnotatedString {
                append(hit.file_name)
                if (end > start) {
                    addStyle(SpanStyle(color = colors.title_highlight, fontWeight = FontWeight.SemiBold), start, end)
                }
            },
            color = colors.editor_text,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (directory.isNotEmpty()) {
            Text(
                text = directory,
                color = colors.editor_hint,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun editor_search_option(label: String, active: Boolean, on_click: () -> Unit) {
    val colors = app_theme_provider.colors
    Text(
        text = label,
        color = if (active) colors.editor_bg else colors.editor_hint,
        fontSize = 11.sp,
        maxLines = 1,
        modifier = Modifier
            .padding(end = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) colors.editor_icon else colors.editor_button_bg)
            .clickable(onClick = on_click)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

internal fun editor_search_preview(hit: project_search_hit, highlight: androidx.compose.ui.graphics.Color): AnnotatedString =
    buildAnnotatedString {
        append(hit.preview)
        if (hit.match_start >= 0 && hit.match_end <= hit.preview.length && hit.match_end > hit.match_start) {
            addStyle(SpanStyle(color = highlight, fontWeight = FontWeight.SemiBold), hit.match_start, hit.match_end)
        }
    }
