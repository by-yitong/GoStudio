package com.gostudio.git

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

private data class git_diff_target(val path: String, val cached: Boolean)

private const val git_staging_batch_size = 60

private sealed class git_confirmation {
    class discard(val entry: git_change_entry) : git_confirmation()
    class stop_tracking(val entry: git_change_entry) : git_confirmation()
    class drop_stash(val stash: git_stash_entry) : git_confirmation()
    class remove_remote(val name: String, val url: String) : git_confirmation()
    object abort_merge : git_confirmation()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun git_panel_view(
    scope: UiScope,
    context: PluginContext,
    manager: git_manager,
    history: git_history_manager
) {
    val colors = app_theme_provider.colors
    val clipboard = LocalClipboardManager.current
    val project = scope.project
    if (project == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有打开的项目", color = colors.editor_hint, fontSize = 13.sp)
        }
        return
    }
    val project_root_path = project.root.absolutePath
    val coroutine_scope = rememberCoroutineScope()
    val staging = remember { git_staging_queue() }

    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var git_missing by remember { mutableStateOf(false) }
    var not_a_repo by remember { mutableStateOf(false) }
    var branch by remember { mutableStateOf("") }
    var upstream by remember { mutableStateOf("") }
    var merging by remember { mutableStateOf(false) }
    var ahead_count by remember { mutableIntStateOf(0) }
    var behind_count by remember { mutableIntStateOf(0) }
    var branches by remember { mutableStateOf<List<String>>(emptyList()) }
    var entries by remember { mutableStateOf<List<git_change_entry>>(emptyList()) }
    var remotes by remember { mutableStateOf<List<git_remote>>(emptyList()) }
    var stashes by remember { mutableStateOf<List<git_stash_entry>>(emptyList()) }
    var operation_busy by remember { mutableStateOf(false) }
    var operation_error by remember { mutableStateOf<String?>(null) }
    var operation_notice by remember { mutableStateOf<String?>(null) }
    var applying by remember { mutableStateOf(false) }
    var commit_message by remember { mutableStateOf("") }
    var committing by remember { mutableStateOf(false) }
    var commit_error by remember { mutableStateOf<String?>(null) }
    var viewing_diff by remember { mutableStateOf<git_diff_target?>(null) }
    var diff_text by remember { mutableStateOf("") }
    var diff_loading by remember { mutableStateOf(false) }
    var stashes_loaded by remember { mutableStateOf(false) }
    var stash_expanded by remember { mutableStateOf(false) }
    var stash_dialog_open by remember { mutableStateOf(false) }
    var stash_message by remember { mutableStateOf("") }
    var row_entry by remember { mutableStateOf<git_change_entry?>(null) }
    var confirmation by remember { mutableStateOf<git_confirmation?>(null) }
    var remotes_open by remember { mutableStateOf(false) }
    var remotes_busy by remember { mutableStateOf(false) }
    var remotes_error by remember { mutableStateOf<String?>(null) }
    var branch_menu_open by remember { mutableStateOf(false) }
    var creating_branch by remember { mutableStateOf(false) }
    var new_branch_name by remember { mutableStateOf("") }

    suspend fun read_status() {
        val status = manager.status(project_root_path)
        entries = status.entries
        branch = status.branch
        upstream = status.upstream
        merging = status.merging
        ahead_count = status.ahead_count
        behind_count = status.behind_count
        staging.reconcile(status.entries)
    }

    suspend fun read_stashes() {
        stashes = history.stash_list(project_root_path)
        stashes_loaded = true
    }

    fun refresh(initial: Boolean = false) {
        coroutine_scope.launch {
            if (initial) loading = true else refreshing = true
            git_missing = !manager.is_git_available()
            if (!git_missing) {
                not_a_repo = !manager.is_repository(project_root_path)
                if (!not_a_repo) {
                    read_status()
                    remotes = manager.remotes(project_root_path)
                    read_stashes()
                }
            }
            loading = false
            refreshing = false
        }
    }

    fun load_branches() {
        coroutine_scope.launch {
            branches = manager.branches(project_root_path)
            branch_menu_open = true
        }
    }

    fun apply_staging() {
        if (applying) return
        applying = true
        coroutine_scope.launch {
            try {
                while (true) {
                    val plan = staging.plan(entries)
                    if (plan.is_empty) break
                    var ok = true
                    for (batch in plan.to_stage.chunked(git_staging_batch_size)) {
                        ok = manager.stage(project_root_path, batch) && ok
                    }
                    for (batch in plan.to_unstage.chunked(git_staging_batch_size)) {
                        ok = manager.unstage(project_root_path, batch) && ok
                    }
                    read_status()
                    if (!ok) {
                        staging.clear()
                        operation_error = git_failure_message("Git 操作失败", manager.failure_detail())
                        break
                    }
                }
            } finally {
                applying = false
            }
        }
    }

    fun toggle_staged(entry: git_change_entry, checked: Boolean) {
        staging.set(entry.path, checked)
        operation_error = null
        apply_staging()
    }

    fun stage_all(targets: List<git_change_entry>) {
        if (targets.isEmpty()) return
        staging.set_all(targets, staged = true)
        operation_error = null
        apply_staging()
    }

    fun unstage_all(targets: List<git_change_entry>) {
        if (targets.isEmpty()) return
        staging.set_all(targets, staged = false)
        operation_error = null
        apply_staging()
    }

    fun run_repo_action(
        action: suspend () -> Boolean,
        on_success: () -> Unit = {},
        failure: String = "Git 操作失败"
    ) {
        if (operation_busy) return
        operation_busy = true
        operation_error = null
        operation_notice = null
        coroutine_scope.launch {
            val ok = action()
            operation_busy = false
            if (ok) {
                on_success()
                read_status()
            } else {
                operation_error = git_failure_message(failure, manager.failure_detail())
            }
        }
    }

    fun run_file_action(action: suspend () -> Boolean, failure: String = "Git 操作失败") {
        if (operation_busy) return
        operation_busy = true
        operation_error = null
        operation_notice = null
        coroutine_scope.launch {
            val ok = action()
            operation_busy = false
            if (!ok) operation_error = git_failure_message(failure, manager.failure_detail())
            read_status()
            read_stashes()
        }
    }

    fun open_diff(target: git_diff_target) {
        viewing_diff = target
        diff_loading = true
        coroutine_scope.launch {
            val entry = entries.firstOrNull { it.path == target.path }
            diff_text = when {
                entry?.is_untracked == true -> untracked_preview(project_root_path, target.path)
                target.cached -> manager.diff(project_root_path, target.path, cached = true)
                else -> manager.diff_against_head(project_root_path, target.path)
            }
            diff_loading = false
        }
    }

    fun ignore(entry: git_change_entry, stop_tracking: Boolean) {
        run_file_action(
            action = {
                val rule = gitignore_rule_for(entry.path)
                val written = withContext(Dispatchers.IO) {
                    val current = context.workspace.readFile(project, ".gitignore").orEmpty()
                    context.workspace.writeFile(project, ".gitignore", merged_gitignore(current, rule))
                }
                if (!written) return@run_file_action false
                if (entry.is_staged && !manager.unstage(project_root_path, listOf(entry.path))) return@run_file_action false
                !stop_tracking || manager.stop_tracking(project_root_path, entry.path)
            },
            failure = "写入 .gitignore 失败，请查看日志"
        )
    }

    fun commit() {
        if (committing || applying) return
        committing = true
        commit_error = null
        coroutine_scope.launch {
            val ok = manager.commit_staged(project_root_path, commit_message)
            committing = false
            if (ok) {
                commit_message = ""
                read_status()
            } else {
                commit_error = git_failure_message("提交失败", manager.failure_detail())
            }
        }
    }

    fun open_side_page(tab: git_page_tab) {
        coroutine_scope.launch {
            context.ui.openSide("history", input = tab)
            refresh()
        }
    }

    fun push() {
        val remote = default_remote_name(remotes)
        if (remote.isEmpty()) {
            remotes_open = true
            return
        }
        val address = remotes.firstOrNull { it.name == remote }?.let { it.push_url.ifBlank { it.fetch_url } }.orEmpty()
        git_push_unavailable_message(address)?.let {
            operation_error = it
            return
        }
        var pushed_to = ""
        run_repo_action(
            action = {
                val status = manager.status(project_root_path)
                status.branch.isNotBlank() &&
                    manager.push_to(project_root_path, remote, status.branch, set_upstream = status.upstream.isBlank())
                        .also { if (it) pushed_to = "$remote/${status.branch}" }
            },
            on_success = { operation_notice = "已推送到 $pushed_to" },
            failure = "推送失败"
        )
    }

    fun pull() {
        val remote = default_remote_name(remotes)
        if (remote.isEmpty()) {
            remotes_open = true
            return
        }
        if (operation_busy) return
        operation_busy = true
        operation_error = null
        operation_notice = null
        coroutine_scope.launch {
            val status = manager.status(project_root_path)
            val result = history.pull_merge(
                project_root_path,
                remote = if (status.upstream.isBlank()) remote else "",
                branch = status.branch
            )
            val detail = manager.failure_detail()
            operation_busy = false
            read_status()
            if (!result.ok && result.conflict_paths.isEmpty()) {
                operation_error = git_failure_message("拉取失败", detail)
            } else if (result.ok) {
                operation_notice = git_pull_notice(result.message)
            }
        }
    }

    val conflicted_entries = entries.filter { it.is_conflicted }

    fun resolve_conflict(entry: git_change_entry, take_remote: Boolean) {
        run_file_action(
            action = {
                manager.resolve_conflict(project_root_path, take_remote, listOf(entry.path)) &&
                    manager.stage(project_root_path, listOf(entry.path))
            },
            failure = "处理冲突失败"
        )
    }

    fun complete_merge() {
        if (committing || applying || conflicted_entries.isNotEmpty()) return
        committing = true
        commit_error = null
        coroutine_scope.launch {
            val ok = manager.complete_merge(project_root_path, commit_message)
            committing = false
            if (ok) {
                commit_message = ""
                read_status()
            } else {
                commit_error = git_failure_message("完成合并失败", manager.failure_detail())
            }
        }
    }

    LaunchedEffect(operation_notice) {
        if (operation_notice != null) {
            delay(4000)
            operation_notice = null
        }
    }
    LaunchedEffect(project_root_path) { refresh(initial = true) }
    LaunchedEffect(entries) {
        val target = viewing_diff ?: return@LaunchedEffect
        if (entries.none { it.path == target.path }) viewing_diff = null
    }

    val staged_entries = entries.filter { !it.is_conflicted && staging.is_staged(it) }
    val unstaged_entries = entries.filter { !it.is_conflicted && !staging.is_staged(it) && it.is_modified && !it.is_untracked }
    val untracked_entries = entries.filter { !it.is_conflicted && !staging.is_staged(it) && it.is_untracked }
    val pending_count = staging.pending_count
    val has_remote = remotes.isNotEmpty()
    val target_entry = viewing_diff

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        if (target_entry != null) {
            git_diff_header(
                path = target_entry.path,
                on_back = { viewing_diff = null },
                on_open = { context.ui.openFile(File(project_root_path, target_entry.path).absolutePath) },
                on_actions = { entries.firstOrNull { it.path == target_entry.path }?.let { row_entry = it } }
            )
            val target_is_untracked = entries.firstOrNull { it.path == target_entry.path }?.is_untracked == true
            if (!target_is_untracked) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    git_diff_mode("对比上次提交", target_entry.cached.not()) { open_diff(git_diff_target(target_entry.path, cached = false)) }
                    git_diff_mode("已暂存的改动", target_entry.cached) { open_diff(git_diff_target(target_entry.path, cached = true)) }
                }
            }
            if (diff_loading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("加载 diff...", color = colors.editor_hint, fontSize = 13.sp)
                }
            } else {
                git_diff_viewer(diff_text, Modifier.weight(1f).fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !operation_busy) { load_branches() }
                            .padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = branch.ifBlank { "源代码管理" },
                            color = colors.editor_text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        git_icon("ExpandMore", colors.editor_hint, 16.dp, content_description = "切换分支")
                    }
                    DropdownMenu(expanded = branch_menu_open, onDismissRequest = { branch_menu_open = false }) {
                        branches.forEach { item_branch ->
                            DropdownMenuItem(
                                text = { Text(item_branch) },
                                onClick = {
                                    branch_menu_open = false
                                    if (item_branch != branch) {
                                        run_repo_action(action = { manager.checkout(project_root_path, item_branch) })
                                    }
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("新建分支...") },
                            leadingIcon = { git_icon("Add", colors.editor_icon, 16.dp) },
                            onClick = {
                                branch_menu_open = false
                                new_branch_name = ""
                                creating_branch = true
                            }
                        )
                    }
                }
                IconButton(onClick = { open_side_page(git_page_tab.BRANCHES) }, modifier = Modifier.size(30.dp)) {
                    git_icon("CallSplit", colors.editor_hint, 18.dp, content_description = "分支")
                }
                IconButton(onClick = { remotes_open = true }, modifier = Modifier.size(30.dp)) {
                    git_icon(
                        "Cloud",
                        if (has_remote) colors.editor_hint else colors.title_highlight,
                        18.dp,
                        content_description = "远程仓库"
                    )
                }
                IconButton(onClick = { open_side_page(git_page_tab.HISTORY) }, modifier = Modifier.size(30.dp)) {
                    git_icon("History", colors.editor_hint, 18.dp, content_description = "提交历史")
                }
                IconButton(
                    onClick = { refresh() },
                    modifier = Modifier.size(30.dp)
                ) {
                    git_icon("Refresh", if (refreshing) colors.title_highlight else colors.editor_hint, 18.dp, content_description = "刷新")
                }
            }

            if (!not_a_repo && !git_missing && !loading) {
                operation_error?.let {
                    Text(
                        text = it,
                        color = colors.danger,
                        fontSize = 11.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }
                if (operation_error == null) {
                    operation_notice?.let {
                        Text(
                            text = it,
                            color = colors.editor_hint,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (has_remote) {
                        git_panel_action(label = if (operation_busy) "处理中..." else "获取", enabled = !operation_busy) {
                            run_repo_action(
                                action = { history.fetch(project_root_path) },
                                on_success = { operation_notice = git_fetch_notice(manager.take_output()) }
                            )
                        }
                        git_panel_action(label = "拉取", enabled = !operation_busy) { pull() }
                        git_panel_action(label = "推送", enabled = !operation_busy && branch.isNotBlank()) { push() }
                        Spacer(Modifier.weight(1f))
                        val tracking_text = buildList {
                            if (ahead_count > 0) add("↑$ahead_count")
                            if (behind_count > 0) add("↓$behind_count")
                        }.joinToString(" ")
                        if (tracking_text.isNotEmpty()) {
                            Text(text = tracking_text, color = colors.editor_hint, fontSize = 11.sp, maxLines = 1)
                        }
                    } else {
                        Text(
                            text = "还没有远程仓库",
                            color = colors.editor_hint,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                        git_panel_action(label = "添加", enabled = true, emphasized = true) { remotes_open = true }
                    }
                }
            }

            if (merging) {
                git_merge_banner(
                    conflicts = conflicted_entries.size,
                    busy = operation_busy,
                    on_abort = { confirmation = git_confirmation.abort_merge }
                )
            }
            when {
                loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("读取中...", color = colors.editor_hint, fontSize = 13.sp)
                }
                git_missing -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        "git 未安装\n到「开发工具」页安装 git",
                        color = colors.editor_hint,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                not_a_repo -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("当前项目不是 git 仓库", color = colors.editor_hint, fontSize = 13.sp)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.editor_button_bg)
                                .clickable {
                                    run_repo_action(
                                        action = { manager.init_repository(project_root_path) },
                                        on_success = {
                                            not_a_repo = false
                                            refresh()
                                        }
                                    )
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text("初始化仓库", color = colors.editor_icon, fontSize = 13.sp)
                        }
                    }
                }
                else -> {
                    if (entries.isEmpty() && stashes.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("没有变更", color = colors.editor_hint, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                        }
                    } else {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                            stash_group(
                                stash_entries = stashes,
                                loaded = stashes_loaded,
                                expanded = stash_expanded,
                                busy = operation_busy,
                                on_toggle_expand = { stash_expanded = !stash_expanded },
                                on_stash_push = {
                                    stash_message = ""
                                    stash_dialog_open = true
                                },
                                on_pop = { stash ->
                                    run_file_action(action = { history.stash_pop(project_root_path, stash.index) })
                                },
                                on_drop = { stash -> confirmation = git_confirmation.drop_stash(stash) }
                            )
                            conflict_group(
                                group_entries = conflicted_entries,
                                busy = operation_busy,
                                on_keep_mine = { entry -> resolve_conflict(entry, take_remote = false) },
                                on_take_remote = { entry -> resolve_conflict(entry, take_remote = true) },
                                on_more = { row_entry = it }
                            )
                            if (entries.isEmpty()) {
                                item(key = "no-changes") {
                                    Text(
                                        "没有变更",
                                        color = colors.editor_hint,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                            change_group(
                                title = "已暂存",
                                group_entries = staged_entries,
                                action_label = "全部取消暂存",
                                busy = operation_busy,
                                on_group_action = { unstage_all(staged_entries) },
                                staged_of = { entry -> true },
                                on_entry_click = { entry -> open_diff(git_diff_target(entry.path, cached = true)) },
                                on_entry_toggle = { entry, check -> toggle_staged(entry, check) },
                                on_entry_more = { row_entry = it }
                            )
                            change_group(
                                title = "更改",
                                group_entries = unstaged_entries,
                                action_label = "全部暂存",
                                busy = operation_busy,
                                staged_of = { entry -> false },
                                on_group_action = { stage_all(unstaged_entries) },
                                on_entry_click = { entry -> open_diff(git_diff_target(entry.path, cached = false)) },
                                on_entry_toggle = { entry, check -> toggle_staged(entry, check) },
                                on_entry_more = { row_entry = it }
                            )
                            change_group(
                                title = "未跟踪",
                                group_entries = untracked_entries,
                                action_label = "全部暂存",
                                busy = operation_busy,
                                staged_of = { entry -> false },
                                on_group_action = { stage_all(untracked_entries) },
                                on_entry_click = { entry -> open_diff(git_diff_target(entry.path, cached = false)) },
                                on_entry_toggle = { entry, check -> toggle_staged(entry, check) },
                                on_entry_more = { row_entry = it }
                            )
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(colors.editor_sidebar_selected_bg.copy(alpha = 0.3f))
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when {
                                    applying -> "正在暂存..."
                                    pending_count > 0 -> "还有 $pending_count 项待处理"
                                    merging -> "合并说明（留空用默认的）"
                                    else -> "提交说明"
                                },
                                color = if (applying || pending_count > 0) colors.title_highlight else colors.editor_hint,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .background(colors.editor_button_bg, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            if (commit_message.isEmpty()) {
                                Text("写一句这次改了什么", color = colors.editor_hint, fontSize = 13.sp)
                            }
                            BasicTextField(
                                value = commit_message,
                                onValueChange = { commit_message = it },
                                textStyle = TextStyle(color = colors.editor_text, fontSize = 13.sp),
                                cursorBrush = SolidColor(colors.editor_icon),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 36.dp)
                            )
                        }
                        commit_error?.let {
                            Text(it, color = colors.danger, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (staged_entries.isNotEmpty() && commit_message.isNotBlank()) colors.editor_sidebar_selected_bg
                                    else colors.editor_button_bg
                                )
                                .clickable(
                                    enabled = !committing && !applying && if (merging) {
                                        conflicted_entries.isEmpty()
                                    } else {
                                        staged_entries.isNotEmpty() && commit_message.isNotBlank()
                                    }
                                ) {
                                    if (merging) complete_merge() else commit()
                                }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            git_icon("Check", colors.editor_icon, 16.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    committing -> if (merging) "正在完成合并..." else "提交中..."
                                    merging && conflicted_entries.isNotEmpty() -> "还有 ${conflicted_entries.size} 个文件有冲突"
                                    merging -> "完成合并"
                                    staged_entries.isEmpty() -> "先勾选要提交的文件"
                                    commit_message.isBlank() -> "写提交说明后提交 (${staged_entries.size})"
                                    else -> "提交已暂存 (${staged_entries.size})"
                                },
                                color = if (staged_entries.isNotEmpty() && commit_message.isNotBlank()) colors.editor_icon else colors.editor_hint,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }

    if (creating_branch) {
        val branch_name_invalid = new_branch_name.trim().startsWith("-")
        AlertDialog(
            onDismissRequest = { creating_branch = false },
            shape = RoundedCornerShape(16.dp),
            title = { Text("新建分支") },
            text = {
                git_field(
                    value = new_branch_name,
                    on_value_change = { new_branch_name = it },
                    placeholder = "分支名",
                    problem = "分支名不能以 - 开头",
                    show_problem = branch_name_invalid
                )
            },
            confirmButton = {
                TextButton(
                    enabled = new_branch_name.isNotBlank() && !branch_name_invalid && !operation_busy,
                    onClick = {
                        creating_branch = false
                        run_repo_action(action = { manager.create_branch(project_root_path, new_branch_name) })
                    }
                ) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { creating_branch = false }) { Text("取消") }
            }
        )
    }

    if (stash_dialog_open) {
        AlertDialog(
            onDismissRequest = { stash_dialog_open = false },
            shape = RoundedCornerShape(16.dp),
            title = { Text("贮藏当前修改") },
            text = {
                git_field(
                    value = stash_message,
                    on_value_change = { stash_message = it },
                    placeholder = "贮藏消息（可选）"
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !operation_busy,
                    onClick = {
                        stash_dialog_open = false
                        run_file_action(action = { history.stash_push(project_root_path, stash_message.trim()) })
                    }
                ) { Text("贮藏") }
            },
            dismissButton = {
                TextButton(onClick = { stash_dialog_open = false }) { Text("取消") }
            }
        )
    }

    row_entry?.let { entry ->
        val staged = staging.is_staged(entry)
        val untracked = entry.is_untracked
        ModalBottomSheet(
            onDismissRequest = { row_entry = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.dialog_bg,
            contentColor = colors.editor_text,
            dragHandle = null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = entry.path,
                    color = colors.editor_text,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                if (entry.is_conflicted) {
                    git_sheet_action("Check", "保留我的修改", subtitle = "丢掉远程对这个文件的改动") {
                        row_entry = null
                        resolve_conflict(entry, take_remote = false)
                    }
                    git_sheet_action("CloudDownload", "使用远程的版本", subtitle = "丢掉本地对这个文件的改动") {
                        row_entry = null
                        resolve_conflict(entry, take_remote = true)
                    }
                    git_sheet_action("OpenInNew", "打开文件手动处理", subtitle = "改完后用下面的「标记为已解决」") {
                        row_entry = null
                        context.ui.openFile(File(project_root_path, entry.path).absolutePath)
                    }
                    git_sheet_action("CheckCircle", "标记为已解决") {
                        row_entry = null
                        run_file_action(action = { manager.stage(project_root_path, listOf(entry.path)) })
                    }
                } else {
                    git_sheet_action("SwapHoriz", if (untracked) "查看内容" else "查看改动") {
                        row_entry = null
                        open_diff(git_diff_target(entry.path, cached = entry.is_staged && !entry.is_modified))
                    }
                    git_sheet_action(if (staged) "Remove" else "Add", if (staged) "取消暂存" else "暂存") {
                        row_entry = null
                        toggle_staged(entry, !staged)
                    }
                    if (untracked) {
                        git_sheet_action("VisibilityOff", "加入 .gitignore", subtitle = "以后不再出现在未跟踪列表里") {
                            row_entry = null
                            ignore(entry, stop_tracking = false)
                        }
                    } else {
                        git_sheet_action(
                            "VisibilityOff",
                            "停止跟踪并加入 .gitignore",
                            subtitle = "保留本地文件,仓库里删除它"
                        ) {
                            row_entry = null
                            confirmation = git_confirmation.stop_tracking(entry)
                        }
                    }
                    if (entry.is_modified && !untracked) {
                        git_sheet_action("Undo", "放弃修改", subtitle = "恢复成上次提交的内容", danger = true) {
                            row_entry = null
                            confirmation = git_confirmation.discard(entry)
                        }
                    }
                    git_sheet_action("OpenInNew", "在编辑器中打开") {
                        row_entry = null
                        context.ui.openFile(File(project_root_path, entry.path).absolutePath)
                    }
                git_sheet_action("ContentCopy", "复制路径") {
                    row_entry = null
                    clipboard.setText(AnnotatedString(entry.path))
                }
                }
            }
        }
    }

    fun remove_remote(name: String) {
        remotes_busy = true
        remotes_error = null
        operation_error = null
        operation_notice = null
        coroutine_scope.launch {
            val ok = manager.remove_remote(project_root_path, name)
            remotes = manager.remotes(project_root_path)
            remotes_busy = false
            if (!ok) remotes_error = git_failure_message("删除失败", manager.failure_detail())
        }
    }

    confirmation?.let { pending ->
        val (title, body, action) = when (pending) {
            is git_confirmation.discard -> Triple(
                "放弃修改",
                "「${pending.entry.path}」的修改会丢失,无法恢复。",
                { run_file_action(action = { manager.discard(project_root_path, listOf(pending.entry.path)) }) }
            )
            is git_confirmation.stop_tracking -> Triple(
                "停止跟踪",
                "「${pending.entry.path}」会从仓库里删除(本地文件保留),并加入 .gitignore。",
                { ignore(pending.entry, stop_tracking = true) }
            )
            is git_confirmation.drop_stash -> Triple(
                "丢弃贮藏",
                "stash@{${pending.stash.index}} 将被永久删除。",
                { run_file_action(action = { history.stash_drop(project_root_path, pending.stash.index) }) }
            )
            is git_confirmation.abort_merge -> Triple(
                "放弃合并",
                "这次拉取带来的合并会被撤销，项目回到拉取之前的样子。",
                { run_repo_action(action = { manager.abort_merge(project_root_path) }, on_success = { operation_notice = "已放弃合并" }) }
            )
            is git_confirmation.remove_remote -> Triple(
                "删除远程仓库",
                "「${pending.name}」的地址 ${pending.url} 会从仓库配置里移除,本地提交不受影响。",
                { remove_remote(pending.name) }
            )
        }
        AlertDialog(
            onDismissRequest = { confirmation = null },
            shape = RoundedCornerShape(16.dp),
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(
                    enabled = !operation_busy,
                    onClick = {
                        confirmation = null
                        action()
                    }
                ) { Text("确定", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmation = null }) { Text("取消") }
            }
        )
    }

    if (remotes_open) {
        git_remotes_sheet(
            remotes = remotes,
            busy = remotes_busy,
            error = remotes_error,
            on_dismiss = { if (!remotes_busy) remotes_open = false },
            on_save = { name, url, editing ->
                remotes_busy = true
                remotes_error = null
                operation_error = null
                operation_notice = null
                coroutine_scope.launch {
                    val ok = if (editing == null) {
                        manager.add_remote(project_root_path, name, url)
                    } else {
                        manager.set_remote_url(project_root_path, editing, url)
                    }
                    remotes = manager.remotes(project_root_path)
                    remotes_busy = false
                    if (!ok) {
                        remotes_error = git_failure_message(if (editing == null) "添加失败" else "修改失败", manager.failure_detail())
                    }
                }
            },
            on_remove = { name ->
                val url = remotes.firstOrNull { it.name == name }?.push_url.orEmpty()
                confirmation = git_confirmation.remove_remote(name, url)
            }
        )
    }
}

internal fun git_change_row_labels(path: String): Pair<String, String> {
    val trimmed = path.removeSuffix("/")
    val name = trimmed.substringAfterLast('/').ifBlank { trimmed }
    return (if (path.endsWith("/")) "$name/" else name) to trimmed.substringBeforeLast('/', "")
}

internal const val git_untracked_preview_read_limit = 1 shl 20
private const val git_untracked_preview_text_limit = 200_000

internal fun git_untracked_preview(input: InputStream, file_size: Long): String {
    val buffer = ByteArray(file_size.coerceIn(1L, git_untracked_preview_read_limit.toLong()).toInt())
    var filled = 0
    while (filled < buffer.size) {
        val read = input.read(buffer, filled, buffer.size - filled)
        if (read < 0) break
        filled += read
    }
    val head_end = minOf(filled, 8192)
    for (i in 0 until head_end) {
        if (buffer[i] == 0.toByte()) return "这是二进制文件,没有可显示的文本内容"
    }
    val text = String(buffer, 0, filled, Charsets.UTF_8)
    val shown = if (text.length > git_untracked_preview_text_limit) text.take(git_untracked_preview_text_limit) else text
    val body = shown.lines().joinToString("\n") { "+$it" }
    val truncated = filled < file_size || shown.length < text.length
    return if (truncated) "$body\n... (文件过大已截断)" else body
}

private suspend fun untracked_preview(project_root: String, path: String): String = withContext(Dispatchers.IO) {
    val file = File(project_root, path)
    if (path.endsWith("/") || file.isDirectory) {
        return@withContext "这是一个新的文件夹,里面的文件还没有被 git 跟踪。"
    }
    try {
        file.inputStream().use { git_untracked_preview(it, file.length()) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        "无法预览新文件内容"
    }
}

@Composable
private fun git_diff_header(
    path: String,
    on_back: () -> Unit,
    on_open: () -> Unit,
    on_actions: () -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = on_back, modifier = Modifier.size(32.dp)) {
            git_icon("ArrowBack", colors.editor_icon, 18.dp, content_description = "返回")
        }
        Text(
            text = path.substringAfterLast('/'),
            color = colors.editor_text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = on_actions, modifier = Modifier.size(32.dp)) {
            git_icon("MoreVert", colors.editor_hint, 18.dp, content_description = "更多操作")
        }
        IconButton(onClick = on_open, modifier = Modifier.size(32.dp)) {
            git_icon("Edit", colors.editor_hint, 18.dp, content_description = "编辑")
        }
    }
}

@Composable
private fun git_diff_mode(label: String, active: Boolean, on_click: () -> Unit) {
    val colors = app_theme_provider.colors
    Text(
        text = label,
        color = if (active) colors.editor_bg else colors.editor_hint,
        fontSize = 11.sp,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) colors.editor_icon else colors.editor_button_bg)
            .clickable(onClick = on_click)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

@Composable
private fun git_merge_banner(conflicts: Int, busy: Boolean, on_abort: () -> Unit) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = if (conflicts > 0) "合并进行中，还有 $conflicts 个文件有冲突" else "冲突都处理完了，可以完成合并",
            color = if (conflicts > 0) colors.warning else colors.editor_hint,
            fontSize = 11.sp,
            modifier = Modifier.weight(1f)
        )
        git_panel_action(label = "放弃合并", enabled = !busy, danger = true, on_click = on_abort)
    }
}

private fun LazyListScope.conflict_group(
    group_entries: List<git_change_entry>,
    busy: Boolean,
    on_keep_mine: (git_change_entry) -> Unit,
    on_take_remote: (git_change_entry) -> Unit,
    on_more: (git_change_entry) -> Unit
) {
    if (group_entries.isEmpty()) return
    item(key = "group-conflicts") {
        val colors = app_theme_provider.colors
        Text(
            text = "有冲突 (${group_entries.size}) · 「我的」保留你的修改，「远程」用拉下来的版本",
            color = colors.warning,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp)
        )
    }
    items(group_entries, key = { "conflict-${it.path}" }) { entry ->
        git_conflict_row(entry, busy, on_keep_mine, on_take_remote, on_more)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun git_conflict_row(
    entry: git_change_entry,
    busy: Boolean,
    on_keep_mine: (git_change_entry) -> Unit,
    on_take_remote: (git_change_entry) -> Unit,
    on_more: (git_change_entry) -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(enabled = true, onClick = { on_more(entry) }, onLongClick = { on_more(entry) })
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .background(colors.danger.copy(alpha = 0.16f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("!", color = colors.danger, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            val (file_name, directory) = git_change_row_labels(entry.path)
            Text(
                text = file_name,
                color = colors.editor_text,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (directory.isNotEmpty()) {
                Text(
                    text = directory,
                    color = colors.editor_hint,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        git_panel_action(label = "我的", enabled = !busy) { on_keep_mine(entry) }
        git_panel_action(label = "远程", enabled = !busy) { on_take_remote(entry) }
    }
}

private fun LazyListScope.change_group(
    title: String,
    group_entries: List<git_change_entry>,
    action_label: String,
    busy: Boolean,
    staged_of: (git_change_entry) -> Boolean,
    on_group_action: () -> Unit,
    on_entry_click: (git_change_entry) -> Unit,
    on_entry_toggle: (git_change_entry, Boolean) -> Unit,
    on_entry_more: (git_change_entry) -> Unit
) {
    if (group_entries.isEmpty()) return
    item(key = "group-$title") {
        val colors = app_theme_provider.colors
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 8.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$title (${group_entries.size})",
                color = colors.editor_hint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = action_label,
                color = if (busy) colors.editor_hint.copy(alpha = 0.5f) else colors.editor_icon,
                fontSize = 11.sp,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !busy, onClick = on_group_action)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
    items(group_entries, key = { "$title-${it.path}" }) { entry ->
        git_change_row(
            entry = entry,
            staged = staged_of(entry),
            enabled = !busy,
            on_click = { on_entry_click(entry) },
            on_toggle = { check -> on_entry_toggle(entry, check) },
            on_more = { on_entry_more(entry) }
        )
    }
}

private fun LazyListScope.stash_group(
    stash_entries: List<git_stash_entry>,
    loaded: Boolean,
    expanded: Boolean,
    busy: Boolean,
    on_toggle_expand: () -> Unit,
    on_stash_push: () -> Unit,
    on_pop: (git_stash_entry) -> Unit,
    on_drop: (git_stash_entry) -> Unit
) {
    item(key = "group-stash") {
        val colors = app_theme_provider.colors
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = loaded, onClick = on_toggle_expand)
                .padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            git_icon(
                "ExpandMore",
                colors.editor_hint,
                14.dp,
                modifier = Modifier.rotate(if (expanded) 0f else -90f),
                content_description = if (expanded) "收起贮藏" else "展开贮藏"
            )
            Text(
                text = if (loaded) "贮藏 (${stash_entries.size})" else "贮藏",
                color = colors.editor_hint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.editor_button_bg)
                    .clickable(enabled = !busy, onClick = on_stash_push)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text("贮藏", color = colors.editor_icon, fontSize = 10.sp)
            }
        }
    }
    if (expanded) {
        items(stash_entries, key = { "stash-${it.index}" }) { stash ->
            val colors = app_theme_provider.colors
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stash.message,
                        color = colors.editor_text,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stash.relative_time,
                        color = colors.editor_hint,
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }
                git_panel_action(label = "恢复", enabled = !busy) { on_pop(stash) }
                git_panel_action(label = "丢弃", danger = true, enabled = !busy) { on_drop(stash) }
            }
        }
    }
}

@Composable
private fun git_panel_action(
    label: String,
    enabled: Boolean,
    danger: Boolean = false,
    emphasized: Boolean = false,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    emphasized -> colors.editor_sidebar_selected_bg
                    danger -> colors.danger_bg
                    else -> colors.editor_button_bg
                }
            )
            .clickable(enabled = enabled, onClick = on_click)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (danger) colors.danger else colors.editor_icon,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun git_sheet_action(
    icon: String,
    title: String,
    subtitle: String = "",
    danger: Boolean = false,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = on_click)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        git_icon(icon, if (danger) colors.danger else colors.editor_icon, 20.dp)
        Column(Modifier.weight(1f)) {
            Text(text = title, color = if (danger) colors.danger else colors.editor_text, fontSize = 14.sp)
            if (subtitle.isNotEmpty()) {
                Text(text = subtitle, color = colors.editor_hint, fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun git_change_row(
    entry: git_change_entry,
    staged: Boolean,
    enabled: Boolean,
    on_click: () -> Unit,
    on_toggle: (Boolean) -> Unit,
    on_more: () -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(enabled = true, onClick = on_click, onLongClick = on_more)
            .padding(start = 8.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val checked = staged
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled) { on_toggle(!checked) },
            contentAlignment = Alignment.Center
        ) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = null,
                    enabled = enabled,
                    modifier = Modifier.size(18.dp),
                    colors = CheckboxDefaults.colors(
                        checkedColor = colors.editor_icon,
                        checkmarkColor = colors.editor_bg,
                        uncheckedColor = colors.editor_hint.copy(alpha = 0.6f)
                    )
                )
            }
        }
        val (badge, tint) = when {
            staged -> (if (entry.is_untracked) "A" else entry.staged_status.takeIf { it != ' ' }?.toString() ?: "M") to colors.success
            entry.is_untracked -> "U" to colors.editor_hint
            entry.worktree_status == 'D' -> "D" to colors.danger
            else -> "M" to colors.warning
        }
        Box(
            modifier = Modifier
                .size(18.dp)
                .background(tint.copy(alpha = 0.16f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(badge, color = tint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            val (file_name, directory) = git_change_row_labels(entry.path)
            Text(
                text = file_name,
                color = colors.editor_text,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (directory.isNotEmpty()) {
                Text(
                    text = directory,
                    color = colors.editor_hint,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = on_more),
            contentAlignment = Alignment.Center
        ) {
            git_icon("MoreVert", colors.editor_hint, 16.dp, content_description = "更多操作")
        }
    }
}
