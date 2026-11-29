package com.gostudio.git

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** 克隆弹层:填仓库地址/分支/目录名,运行中实时展示进度与日志,成功后可直接打开克隆出的项目。 */
@Composable
internal fun git_clone_view(
    scope: UiScope,
    context: PluginContext,
    clone_flow: git_clone_flow
) {
    val colors = app_theme_provider.colors
    val coroutine_scope = rememberCoroutineScope()
    val list_state = rememberLazyListState()
    var repository_url by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }
    var directory_name by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var logs by remember { mutableStateOf(listOf<String>()) }
    var finished_ok by remember { mutableStateOf(false) }

    val is_valid = remember(repository_url) {
        is_valid_repository_url(repository_url)
    }
    val field_colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.dialog_input_border,
        unfocusedBorderColor = colors.dialog_input_border.copy(alpha = 0.45f),
        focusedTextColor = colors.dialog_input_text,
        unfocusedTextColor = colors.dialog_input_text,
        cursorColor = colors.dialog_input_border,
        focusedLabelColor = colors.dialog_input_border,
        unfocusedLabelColor = colors.dialog_hint,
        focusedContainerColor = colors.dialog_input_bg,
        unfocusedContainerColor = colors.dialog_input_bg
    )

    fun add_log(text: String) {
        logs = logs + text
        coroutine_scope.launch {
            delay(50)
            if (logs.isNotEmpty()) {
                list_state.animateScrollToItem(logs.size - 1)
            }
        }
    }

    fun start_clone() {
        if (running || !is_valid) return
        val url = repository_url.trim()
        val projects_root = context.workspace.projectsRoot
        if (projects_root == null) {
            add_log("无法定位项目根目录，请先在首页打开或新建一个项目")
            return
        }
        running = true
        finished_ok = false
        progress = 0
        val base_name = clone_base_name(url) ?: "github-project"
        val wanted_name = sanitize_directory_name(
            directory_name.ifBlank { base_name },
            base_name
        )
        val target = resolve_clone_target(projects_root, wanted_name)
        coroutine_scope.launch {
            val ok = clone_flow.clone_repository(
                projects_root = projects_root,
                destination_name = target.name,
                repository_url = url,
                branch = branch.trim(),
                on_log = { line -> add_log(line) },
                on_progress = { value -> progress = value }
            )
            if (!ok) {
                running = false
                return@launch
            }
            add_log("正在导入项目...")
            val imported = context.ui.importProject(target.absolutePath)
            if (!imported) {
                add_log("项目导入失败")
                running = false
                return@launch
            }
            progress = 100
            add_log("克隆完成：${target.name}")
            context.ui.toast("项目已克隆: ${target.name}")
            finished_ok = true
            delay(800)
            scope.close(true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = repository_url,
            onValueChange = { repository_url = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("仓库地址") },
            placeholder = { Text("https://github.com/owner/repo") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            leadingIcon = { git_icon("Link", colors.dialog_input_icon, 24.dp) },
            isError = repository_url.isNotBlank() && !is_valid,
            enabled = !running,
            colors = field_colors
        )
        Text(
            if (repository_url.isNotBlank() && !is_valid) "请输入有效的 Git 仓库地址"
            else "支持 GitHub/Gitee/GitLab 的 HTTPS 与 SSH 地址；仅打开根目录含 go.mod 的项目",
            fontSize = 12.sp,
            color = if (repository_url.isNotBlank() && !is_valid) colors.danger else colors.dialog_hint
        )
        OutlinedTextField(
            value = branch,
            onValueChange = { branch = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("分支（可选）") },
            placeholder = { Text("默认仓库默认分支") },
            singleLine = true,
            enabled = !running,
            colors = field_colors
        )
        OutlinedTextField(
            value = directory_name,
            onValueChange = { directory_name = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("目录名（可选）") },
            placeholder = { Text("默认取仓库名，重名自动加序号") },
            singleLine = true,
            enabled = !running,
            colors = field_colors
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (is_valid && !running) colors.editor_sidebar_selected_bg else colors.editor_button_bg)
                    .clickable(enabled = is_valid && !running, onClick = ::start_clone)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (running) "克隆中..." else "克隆",
                    color = if (is_valid && !running) colors.editor_icon else colors.editor_hint,
                    fontSize = 13.sp
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.editor_button_bg)
                    .clickable { scope.close() }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    if (running) "取消" else "关闭",
                    color = colors.editor_hint,
                    fontSize = 13.sp
                )
            }
        }
        if (running || logs.isNotEmpty()) {
            if (running) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = colors.dialog_clone_bg,
                    trackColor = colors.dialog_hint.copy(alpha = 0.3f)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.card_bg)
            ) {
                LazyColumn(
                    state = list_state,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(logs) { log ->
                        val log_color = when {
                            log.contains("失败") -> colors.danger
                            log.contains("成功") || log.contains("完成") -> colors.success
                            else -> colors.card_text_title
                        }
                        Text(
                            text = log,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            color = log_color
                        )
                    }
                    if (logs.isEmpty()) {
                        item {
                            Text(
                                text = "正在准备...",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = colors.card_text_subtitle
                            )
                        }
                    }
                }
            }
        }
    }
}
