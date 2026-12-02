package com.gostudio.git

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

internal enum class git_clone_mode { STEPS, COMMAND }

private const val clone_branch_chip_limit = 50

/** 克隆弹层:默认分两步——填仓库地址,下一步后选分支、改目录名再克隆;也可以切到「输入命令」自己写一条 git clone 命令。
 * 运行中实时展示进度与日志,成功后直接打开克隆出的项目。 */
@Composable
internal fun git_clone_view(
    scope: UiScope,
    context: PluginContext,
    clone_flow: git_clone_flow
) {
    val coroutine_scope = rememberCoroutineScope()
    val list_state = rememberLazyListState()

    var mode by remember { mutableStateOf(git_clone_mode.STEPS) }
    var step by remember { mutableIntStateOf(1) }
    var repository_url by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }
    var directory_name by remember { mutableStateOf("") }
    var directory_edited by remember { mutableStateOf(false) }
    var manual_branch by remember { mutableStateOf(false) }
    var heads by remember { mutableStateOf<git_remote_heads?>(null) }
    var heads_problem by remember { mutableStateOf<String?>(null) }
    var loading_heads by remember { mutableStateOf(false) }
    var heads_job by remember { mutableStateOf<Job?>(null) }
    var command by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var logs by remember { mutableStateOf(listOf<String>()) }

    val url = repository_url.trim()
    val url_valid = is_valid_repository_url(url)
    val command_parts = parse_clone_command(command)
    val command_valid = command_parts != null && is_valid_repository_url(command_parts.repository)

    fun add_log(text: String) {
        logs = logs + text
        coroutine_scope.launch {
            delay(50)
            if (logs.isNotEmpty()) {
                list_state.animateScrollToItem(logs.size - 1)
            }
        }
    }

    fun load_heads() {
        heads_job?.cancel()
        heads = null
        heads_problem = null
        loading_heads = true
        val projects_root = context.workspace.projectsRoot
        heads_job = coroutine_scope.launch {
            val result = clone_flow.remote_heads(url, projects_root?.absolutePath)
            loading_heads = false
            heads = result.heads
            heads_problem = result.problem
        }
    }

    fun go_to_branches() {
        if (!url_valid) return
        if (!directory_edited) {
            directory_name = clone_base_name(url)?.let { sanitize_directory_name(it, it) }.orEmpty()
        }
        step = 2
        load_heads()
    }

    fun start_clone() {
        if (running) return
        val projects_root = context.workspace.projectsRoot
        if (projects_root == null) {
            logs = listOf("无法定位项目根目录，请先在首页打开或新建一个项目")
            return
        }
        val target: File
        val clone: suspend (on_log: (String) -> Unit, on_progress: (Int) -> Unit) -> Boolean
        if (mode == git_clone_mode.COMMAND) {
            val parts = command_parts ?: return
            if (!is_valid_repository_url(parts.repository)) return
            target = File(projects_root, parts.directory.ifBlank { clone_base_name(parts.repository) ?: "github-project" })
            val typed_command = command.trim()
            clone = { on_log, on_progress ->
                clone_flow.clone_with_command(projects_root, typed_command, on_log, on_progress)
            }
        } else {
            if (!url_valid) return
            val base_name = clone_base_name(url) ?: "github-project"
            val wanted_name = sanitize_directory_name(directory_name.ifBlank { base_name }, base_name)
            target = resolve_clone_target(projects_root, wanted_name)
            val chosen_branch = branch.trim()
            clone = { on_log, on_progress ->
                clone_flow.clone_repository(projects_root, target.name, url, chosen_branch, on_log, on_progress)
            }
        }
        running = true
        progress = 0
        logs = emptyList()
        coroutine_scope.launch {
            val ok = clone({ line -> add_log(line) }, { value -> progress = value })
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
            delay(800)
            scope.close(true)
        }
    }

    if (running || logs.isNotEmpty()) {
        git_clone_progress_form(
            progress = progress.takeIf { running },
            running = running,
            logs = logs,
            list_state = list_state,
            on_back = { logs = emptyList() },
            on_retry = { start_clone() },
            on_close = { scope.close() }
        )
        return
    }
    when {
        mode == git_clone_mode.COMMAND -> git_clone_command_form(
            command = command,
            command_valid = command_valid,
            on_mode = { mode = it },
            on_command_change = { command = it },
            on_clone = { start_clone() },
            on_close = { scope.close() }
        )
        step == 1 -> git_clone_address_form(
            address = repository_url,
            address_valid = url_valid,
            on_mode = { mode = it },
            on_address_change = { text ->
                if (looks_like_git_command(text)) {
                    command = text
                    mode = git_clone_mode.COMMAND
                } else {
                    repository_url = text
                }
            },
            on_next = { go_to_branches() },
            on_close = { scope.close() }
        )
        else -> git_clone_details_form(
            url = url,
            on_mode = { mode = it },
            branch = branch,
            on_branch_change = { branch = it },
            directory_name = directory_name,
            on_directory_change = {
                directory_name = it
                directory_edited = true
            },
            heads = heads,
            heads_problem = heads_problem,
            loading_heads = loading_heads,
            manual_branch = manual_branch,
            on_manual_branch = { manual_branch = true },
            on_retry = { load_heads() },
            on_edit_address = { step = 1 },
            on_clone = { start_clone() },
            on_close = { scope.close() }
        )
    }
}

@Composable
private fun git_clone_form_modifier(): Modifier = Modifier
    .fillMaxWidth()
    .imePadding()
    .verticalScroll(rememberScrollState())
    .padding(horizontal = 16.dp, vertical = 14.dp)

@Composable
private fun git_clone_mode_tabs(selected: git_clone_mode, on_select: (git_clone_mode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        git_chip("分步克隆", selected == git_clone_mode.STEPS) { on_select(git_clone_mode.STEPS) }
        git_chip("输入命令", selected == git_clone_mode.COMMAND) { on_select(git_clone_mode.COMMAND) }
    }
}

@Composable
internal fun git_clone_address_form(
    address: String,
    address_valid: Boolean,
    on_mode: (git_clone_mode) -> Unit,
    on_address_change: (String) -> Unit,
    on_next: () -> Unit,
    on_close: () -> Unit
) {
    val colors = app_theme_provider.colors
    Column(modifier = git_clone_form_modifier(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        git_clone_mode_tabs(git_clone_mode.STEPS, on_mode)
        git_field(
            value = address,
            on_value_change = on_address_change,
            placeholder = "https://gitee.com/user/repo",
            caption = "仓库地址",
            leading_icon = "Link",
            problem = "请输入有效的 Git 仓库地址",
            show_problem = address.isNotBlank() && !address_valid,
            keyboard_type = KeyboardType.Uri
        )
        Text(
            "支持 GitHub/Gitee/GitLab 的 HTTPS 与 SSH 地址，直接粘贴 git clone 命令也可以；仅打开根目录含 go.mod 的项目",
            fontSize = 12.sp,
            color = colors.dialog_hint
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            clone_button(label = "下一步", modifier = Modifier.weight(1f), enabled = address_valid, emphasized = true, on_click = on_next)
            clone_button(label = "关闭", on_click = on_close)
        }
    }
}

@Composable
internal fun git_clone_details_form(
    url: String,
    on_mode: (git_clone_mode) -> Unit,
    branch: String,
    on_branch_change: (String) -> Unit,
    directory_name: String,
    on_directory_change: (String) -> Unit,
    heads: git_remote_heads?,
    heads_problem: String?,
    loading_heads: Boolean,
    manual_branch: Boolean,
    on_manual_branch: () -> Unit,
    on_retry: () -> Unit,
    on_edit_address: () -> Unit,
    on_clone: () -> Unit,
    on_close: () -> Unit
) {
    val colors = app_theme_provider.colors
    val default_branch = heads?.default_branch.orEmpty()
    Column(modifier = git_clone_form_modifier(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        git_clone_mode_tabs(git_clone_mode.STEPS, on_mode)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = url,
                color = colors.dialog_hint,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "修改",
                color = colors.editor_icon,
                fontSize = 13.sp,
                modifier = Modifier
                    .clickable(onClick = on_edit_address)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
        git_section_caption("分支")
        when {
            loading_heads -> Text("正在获取远程分支…", color = colors.dialog_hint, fontSize = 12.sp)
            heads_problem != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "没能获取分支列表（$heads_problem）",
                    color = colors.dialog_hint,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "重试",
                    color = colors.editor_icon,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clickable(onClick = on_retry)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            heads != null && heads.branches.isEmpty() -> Text("远程仓库里没有分支", color = colors.dialog_hint, fontSize = 12.sp)
        }
        heads?.branches?.takeIf { it.isNotEmpty() }?.let { branches ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                branches.take(clone_branch_chip_limit).forEach { name ->
                    val selected = branch.trim() == name || (branch.isBlank() && name == default_branch)
                    git_chip(if (name == default_branch) "$name ·默认" else name, selected) {
                        on_branch_change(if (selected) "" else name)
                    }
                }
                git_chip("其他…", manual_branch, on_click = on_manual_branch)
            }
        }
        if (manual_branch || heads_problem != null) {
            git_field(
                value = branch,
                on_value_change = on_branch_change,
                placeholder = if (default_branch.isBlank()) "留空就用仓库的默认分支" else "留空就用默认分支 $default_branch"
            )
        }
        git_field(
            value = directory_name,
            on_value_change = on_directory_change,
            placeholder = "默认取仓库名，重名自动加序号",
            caption = "目录名"
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            clone_button(label = "上一步", on_click = on_edit_address)
            clone_button(label = "克隆", modifier = Modifier.weight(1f), emphasized = true, on_click = on_clone)
            clone_button(label = "关闭", on_click = on_close)
        }
    }
}

@Composable
internal fun git_clone_command_form(
    command: String,
    command_valid: Boolean,
    on_mode: (git_clone_mode) -> Unit,
    on_command_change: (String) -> Unit,
    on_clone: () -> Unit,
    on_close: () -> Unit
) {
    val colors = app_theme_provider.colors
    Column(modifier = git_clone_form_modifier(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        git_clone_mode_tabs(git_clone_mode.COMMAND, on_mode)
        git_section_caption("命令")
        Spacer(Modifier.height(6.dp))
        git_command_field(
            value = command,
            on_value_change = on_command_change,
            placeholder = "git clone https://github.com/user/repo.git 目录名",
            problem = if (command.isNotBlank() && !command_valid) "请输入 git clone 开头的一条命令，后面跟仓库地址" else null
        )
        Text(
            "在项目目录下执行这一条命令；仓库地址后面可以写目录名，不写就按仓库地址起名。",
            fontSize = 12.sp,
            color = colors.dialog_hint
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            clone_button(label = "克隆", modifier = Modifier.weight(1f), enabled = command_valid, emphasized = true, on_click = on_clone)
            clone_button(label = "关闭", on_click = on_close)
        }
    }
}

@Composable
internal fun git_clone_progress_form(
    progress: Int?,
    running: Boolean,
    logs: List<String>,
    list_state: LazyListState,
    on_back: () -> Unit,
    on_retry: () -> Unit,
    on_close: () -> Unit
) {
    val colors = app_theme_provider.colors
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (progress != null) {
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
                .height(220.dp)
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
                        log.contains("失败") || log.contains("无法识别") || log.contains("缺少") || log.contains("已经存在") -> colors.danger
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running) {
                clone_button(label = "取消", on_click = on_close)
            } else {
                clone_button(label = "返回修改", on_click = on_back)
                clone_button(label = "重新克隆", modifier = Modifier.weight(1f), emphasized = true, on_click = on_retry)
                clone_button(label = "关闭", on_click = on_close)
            }
        }
    }
}

@Composable
private fun clone_button(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    emphasized: Boolean = false,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    val active = enabled && emphasized
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) colors.editor_sidebar_selected_bg else colors.editor_button_bg)
            .clickable(enabled = enabled, onClick = on_click)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) colors.editor_icon else colors.editor_hint,
            fontSize = 13.sp
        )
    }
}
