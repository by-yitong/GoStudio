package com.jmwl.gostudio.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.jmwl.gostudio.plugins.host.plugin_output_channels
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.io.File
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext

internal data class plugin_log_line(val text: String, val error: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun plugin_log_screen(
    plugin_id: String,
    on_back: () -> Unit
) {
    val colors = app_theme_provider.colors
    val plugin_name = remember(plugin_id) {
        plugin_manager.all().firstOrNull { it.id == plugin_id }?.manifest?.name ?: plugin_id
    }
    val channels by plugin_output_channels.channels.collectAsState()
    var file_lines by remember(plugin_id) { mutableStateOf<List<plugin_log_line>>(emptyList()) }
    val scope = rememberCoroutineScope()

    fun reload_file_lines() {
        scope.launch {
            file_lines = withContext(Dispatchers.IO) { read_plugin_host_log_lines(plugin_id) }
        }
    }

    LaunchedEffect(plugin_id) { reload_file_lines() }

    val channel_lines = channels
        .filter { it.plugin_id == plugin_id }
        .flatMap { channel ->
            channel.lines.asReversed().map { line ->
                plugin_log_line("${channel.plugin_name} / ${channel.name}: ${line.text}", line.error)
            }
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("插件日志 · $plugin_name", color = colors.title_large) },
                navigationIcon = {
                    IconButton(onClick = on_back) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = colors.top_button_icon
                        )
                    }
                },
                actions = {
                    Text(
                        "刷新",
                        fontSize = 13.sp,
                        color = colors.title_highlight,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { reload_file_lines() }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        containerColor = Color.Transparent
    ) { padding ->
        val lines = channel_lines + file_lines
        if (lines.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                Text("暂无日志", fontSize = 14.sp, color = colors.subtitle)
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(colors.editor_bg),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            items(lines) { line ->
                Text(
                    text = line.text,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (line.error) colors.danger else colors.editor_text,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** 读取宿主日志文件里标签为 plugin/<id> 的行;只读最近两个小时的日志段 */
internal fun read_plugin_host_log_lines(plugin_id: String): List<plugin_log_line> {
    val log_dir = File(com.jmwl.gostudio.gostudio_application.instance.cacheDir, "logs")
    if (!log_dir.isDirectory) return emptyList()
    val tag = "plugin/$plugin_id"
    val hour_formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH")
    val now = java.time.ZonedDateTime.now()
    val hour_keys = listOf(0L, 1L).map { now.minusHours(it).format(hour_formatter) }.distinct()
    val lines = mutableListOf<plugin_log_line>()
    for (hour_key in hour_keys) {
        val file = File(log_dir, "log_$hour_key.txt")
        if (!file.isFile) continue
        val content = runCatching { file.readText() }.getOrDefault("")
        var previous_hit = false
        for (raw in content.lineSequence()) {
            val match = match_plugin_host_log_line(raw, tag, previous_hit)
            if (!match.include) {
                previous_hit = false
                continue
            }
            previous_hit = true
            lines += plugin_log_line(raw, match.error)
        }
    }
    return lines.asReversed()
}

internal data class plugin_host_log_match(val include: Boolean, val error: Boolean)

internal fun match_plugin_host_log_line(raw: String, tag: String, previous_hit: Boolean): plugin_host_log_match {
    val marker = "$tag: "
    val index = raw.indexOf(marker)
    if (index >= 2) {
        val error = raw[index - 2] == 'E' && raw[index - 1] == '/'
        return plugin_host_log_match(true, error)
    }
    if (previous_hit && raw.startsWith("Caused by:")) {
        return plugin_host_log_match(true, true)
    }
    if (previous_hit && raw.startsWith("... ")) {
        return plugin_host_log_match(true, false)
    }
    if (previous_hit && (raw.startsWith(" ") || raw.startsWith("\t"))) {
        return plugin_host_log_match(true, false)
    }
    return plugin_host_log_match(false, false)
}
