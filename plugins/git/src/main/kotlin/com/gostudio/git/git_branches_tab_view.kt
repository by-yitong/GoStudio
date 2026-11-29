package com.gostudio.git

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.launch

data class git_branch_ref_row(
    val node: git_ref_tree_node,
    val depth: Int,
    val is_expanded: Boolean
)

private fun flatten_ref_tree(
    nodes: List<git_ref_tree_node>,
    expanded: Map<String, Boolean>
): List<git_branch_ref_row> {
    val rows = mutableListOf<git_branch_ref_row>()
    fun walk(level: List<git_ref_tree_node>, depth: Int) {
        for (node in level) {
            val open = expanded[node.full_path] ?: false
            rows += git_branch_ref_row(node, depth, open)
            if (!node.is_leaf && open) walk(node.children, depth + 1)
        }
    }
    walk(nodes, 0)
    return rows
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun git_branches_tab_view(
    project_root_path: String,
    manager: git_manager,
    refs: git_ref_manager,
    refresh_tick: Int = 0,
    on_state_changed: () -> Unit = {}
) {
    val colors = app_theme_provider.colors
    val coroutine_scope = rememberCoroutineScope()
    var ref_entries by remember { mutableStateOf<List<git_ref_entry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var local_expanded by rememberSaveable { mutableStateOf(true) }
    var remote_expanded by rememberSaveable { mutableStateOf(false) }
    var tags_expanded by rememberSaveable { mutableStateOf(false) }
    val folder_expanded = remember { mutableStateMapOf<String, Boolean>() }

    var action_busy by remember { mutableStateOf(false) }
    var action_error by remember { mutableStateOf<String?>(null) }
    var sheet_ref by remember { mutableStateOf<git_ref_entry?>(null) }
    var renaming_ref by remember { mutableStateOf<git_ref_entry?>(null) }
    var rename_text by remember { mutableStateOf("") }
    var deleting_ref by remember { mutableStateOf<git_ref_entry?>(null) }
    var force_deleting_ref by remember { mutableStateOf<git_ref_entry?>(null) }
    var show_create_branch by remember { mutableStateOf(false) }
    var new_branch_name by remember { mutableStateOf("") }
    var show_create_tag by remember { mutableStateOf(false) }
    var new_tag_name by remember { mutableStateOf("") }

    fun load_refs(show_progress: Boolean) {
        coroutine_scope.launch {
            if (show_progress) loading = true
            ref_entries = refs.all_refs(project_root_path)
            loading = false
        }
    }

    LaunchedEffect(project_root_path, refresh_tick) { load_refs(show_progress = true) }

    /** 统一操作执行：防重复点击；成功 → 回调 + 通知壳页 + 静默重载；失败 → 显示 error_text（空串则交给 on_fail）。 */
    fun run_action(
        action: suspend () -> Boolean,
        on_success: () -> Unit = {},
        error_text: String = "Git 操作失败，请查看日志",
        on_fail: () -> Unit = {}
    ) {
        if (action_busy) return
        action_busy = true
        action_error = null
        coroutine_scope.launch {
            val ok = action()
            action_busy = false
            if (ok) {
                on_success()
                on_state_changed()
                load_refs(show_progress = false)
            } else {
                if (error_text.isNotEmpty()) action_error = error_text
                on_fail()
            }
        }
    }

    val local_refs = ref_entries.filter { it.kind == git_ref_kind.LOCAL }
    val remote_refs = ref_entries.filter { it.kind == git_ref_kind.REMOTE }
    val tag_refs = ref_entries.filter { it.kind == git_ref_kind.TAG }
    val current_ref = local_refs.firstOrNull { it.is_head }

    Column(Modifier.fillMaxSize()) {
        branches_overview_card(
            current_ref = current_ref,
            local_count = local_refs.size,
            remote_count = remote_refs.size,
            tag_count = tag_refs.size,
            action_busy = action_busy,
            on_create_branch = {
                new_branch_name = ""
                show_create_branch = true
            },
            on_create_tag = {
                new_tag_name = ""
                show_create_tag = true
            }
        )
        action_error?.let {
            Text(
                text = it,
                color = colors.danger,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
            )
        }
        when {
            loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("读取中...", color = colors.editor_hint, fontSize = 13.sp)
            }
            ref_entries.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "未找到分支",
                    color = colors.editor_hint,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp)
                )
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                ref_section(
                    section_key = "local",
                    title = "本地",
                    section_refs = local_refs,
                    expanded = local_expanded,
                    on_toggle_section = { local_expanded = !local_expanded },
                    folder_expanded = folder_expanded,
                    on_toggle_folder = { path -> folder_expanded[path] = !(folder_expanded[path] ?: false) },
                    on_leaf_click = { sheet_ref = it }
                )
                ref_section(
                    section_key = "remote",
                    title = "远程",
                    section_refs = remote_refs,
                    expanded = remote_expanded,
                    on_toggle_section = { remote_expanded = !remote_expanded },
                    folder_expanded = folder_expanded,
                    on_toggle_folder = { path -> folder_expanded[path] = !(folder_expanded[path] ?: false) },
                    on_leaf_click = { sheet_ref = it }
                )
                ref_section(
                    section_key = "tags",
                    title = "标签",
                    section_refs = tag_refs,
                    expanded = tags_expanded,
                    on_toggle_section = { tags_expanded = !tags_expanded },
                    folder_expanded = folder_expanded,
                    on_toggle_folder = { path -> folder_expanded[path] = !(folder_expanded[path] ?: false) },
                    on_leaf_click = { sheet_ref = it }
                )
            }
        }

        sheet_ref?.let { target ->
            val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { sheet_ref = null },
                sheetState = sheet_state,
                containerColor = colors.dialog_bg,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp)
                ) {
                    Text(
                        text = target.short_name,
                        color = colors.dialog_text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val kind_label = when {
                        target.kind == git_ref_kind.LOCAL && target.is_head -> "当前分支"
                        target.kind == git_ref_kind.LOCAL -> "本地分支"
                        target.kind == git_ref_kind.REMOTE -> "远程分支"
                        else -> "标签"
                    }
                    Text(
                        text = kind_label,
                        color = colors.dialog_hint,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                    )
                    if (action_busy) {
                        Text(
                            "处理中...",
                            color = colors.editor_hint,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    HorizontalDivider(color = colors.editor_divider)
                    when {
                        target.kind == git_ref_kind.LOCAL && target.is_head -> {
                            sheet_action("重命名", "Edit", enabled = !action_busy) {
                                sheet_ref = null
                                renaming_ref = target
                                rename_text = target.short_name
                            }
                        }
                        target.kind == git_ref_kind.LOCAL -> {
                            sheet_action("切换到该分支", "SwapHoriz", enabled = !action_busy) {
                                run_action(
                                    action = {
                                        manager.checkout(project_root_path, target.short_name)
                                    },
                                    on_success = { sheet_ref = null }
                                )
                            }
                            sheet_action("重命名", "Edit", enabled = !action_busy) {
                                sheet_ref = null
                                renaming_ref = target
                                rename_text = target.short_name
                            }
                            sheet_action("删除", "Delete", danger = true, enabled = !action_busy) {
                                sheet_ref = null
                                deleting_ref = target
                            }
                        }
                        target.kind == git_ref_kind.REMOTE -> {
                            sheet_action("检出为本地分支", "CloudDownload", enabled = !action_busy) {
                                run_action(
                                    action = {
                                        refs.checkout_remote(project_root_path, target.short_name)
                                    },
                                    on_success = { sheet_ref = null }
                                )
                            }
                        }
                        else -> {
                            sheet_action("删除", "Delete", danger = true, enabled = !action_busy) {
                                sheet_ref = null
                                deleting_ref = target
                            }
                        }
                    }
                }
            }
        }

        renaming_ref?.let { target ->
            val rename_invalid = rename_text.trim().startsWith("-")
            AlertDialog(
                onDismissRequest = { if (!action_busy) renaming_ref = null },
                shape = RoundedCornerShape(16.dp),
                title = { Text("重命名分支") },
                text = {
                    Column {
                        OutlinedTextField(
                            value = rename_text,
                            onValueChange = { rename_text = it },
                            singleLine = true,
                            placeholder = { Text("新分支名") },
                            enabled = !action_busy,
                            isError = rename_invalid
                        )
                        if (rename_invalid) {
                            Text(
                                "分支名不能以 - 开头",
                                color = colors.danger,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = rename_text.isNotBlank() && !rename_invalid && !action_busy,
                        onClick = {
                            run_action(
                                action = {
                                    refs.rename_branch(
                                        project_root_path, target.short_name, rename_text
                                    )
                                },
                                on_success = { renaming_ref = null }
                            )
                        }
                    ) { Text(if (action_busy) "处理中..." else "重命名") }
                },
                dismissButton = {
                    TextButton(onClick = { renaming_ref = null }, enabled = !action_busy) { Text("取消") }
                }
            )
        }

        deleting_ref?.let { target ->
            val is_tag = target.kind == git_ref_kind.TAG
            AlertDialog(
                onDismissRequest = { if (!action_busy) deleting_ref = null },
                shape = RoundedCornerShape(16.dp),
                title = { Text(if (is_tag) "删除标签" else "删除分支") },
                text = {
                    Text("确定删除${if (is_tag) "标签" else "分支"} ${target.short_name}？")
                },
                confirmButton = {
                    TextButton(
                        enabled = !action_busy,
                        onClick = {
                            if (is_tag) {
                                run_action(
                                    action = { refs.delete_tag(project_root_path, target.short_name) },
                                    on_success = { deleting_ref = null }
                                )
                            } else {
                                run_action(
                                    action = {
                                        refs.delete_branch(
                                            project_root_path, target.short_name, force = false
                                        )
                                    },
                                    on_success = { deleting_ref = null },
                                    error_text = "",
                                    on_fail = {
                                        deleting_ref = null
                                        force_deleting_ref = target
                                    }
                                )
                            }
                        }
                    ) { Text(if (action_busy) "处理中..." else "删除", color = colors.danger) }
                },
                dismissButton = {
                    TextButton(onClick = { deleting_ref = null }, enabled = !action_busy) { Text("取消") }
                }
            )
        }

        force_deleting_ref?.let { target ->
            AlertDialog(
                onDismissRequest = { if (!action_busy) force_deleting_ref = null },
                shape = RoundedCornerShape(16.dp),
                title = { Text("强制删除分支") },
                text = {
                    Text(
                        "删除失败，若分支未完全合并可强制删除。\n" +
                            "强制删除 ${target.short_name}？未合并到其他分支的提交将无法通过该分支访问。"
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = !action_busy,
                        onClick = {
                            run_action(
                                action = {
                                    refs.delete_branch(
                                        project_root_path, target.short_name, force = true
                                    )
                                },
                                on_success = { force_deleting_ref = null },
                                error_text = "强制删除失败，请查看日志"
                            )
                        }
                    ) { Text(if (action_busy) "处理中..." else "强制删除", color = colors.danger) }
                },
                dismissButton = {
                    TextButton(
                        onClick = { force_deleting_ref = null },
                        enabled = !action_busy
                    ) { Text("取消") }
                }
            )
        }

        if (show_create_branch) {
            val branch_name_invalid = new_branch_name.trim().startsWith("-")
            val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { if (!action_busy) show_create_branch = false },
                sheetState = sheet_state,
                containerColor = colors.dialog_bg,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp)
                ) {
                    Text(
                        "新建分支",
                        color = colors.dialog_text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "基于当前分支创建并切换",
                        color = colors.dialog_hint,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
                    )
                    OutlinedTextField(
                        value = new_branch_name,
                        onValueChange = { new_branch_name = it },
                        singleLine = true,
                        placeholder = { Text("分支名") },
                        enabled = !action_busy,
                        isError = branch_name_invalid,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (branch_name_invalid) {
                        Text(
                            "分支名不能以 - 开头",
                            color = colors.danger,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.editor_button_bg)
                                .clickable(enabled = !action_busy) { show_create_branch = false }
                                .padding(horizontal = 16.dp, vertical = 9.dp)
                        ) {
                            Text("取消", color = colors.editor_hint, fontSize = 13.sp)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.editor_sidebar_selected_bg)
                                .clickable(
                                    enabled = new_branch_name.isNotBlank() &&
                                        !branch_name_invalid && !action_busy
                                ) {
                                    run_action(
                                        action = {
                                            manager.create_branch(
                                                project_root_path, new_branch_name
                                            )
                                        },
                                        on_success = { show_create_branch = false }
                                    )
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (action_busy) "处理中..." else "创建",
                                color = colors.editor_icon,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        if (show_create_tag) {
            val tag_name_invalid = new_tag_name.trim().startsWith("-")
            val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val head_note = if (current_ref != null) {
                "标签将创建在当前 HEAD（${current_ref.short_name}）"
            } else {
                "标签将创建在当前 HEAD"
            }
            ModalBottomSheet(
                onDismissRequest = { if (!action_busy) show_create_tag = false },
                sheetState = sheet_state,
                containerColor = colors.dialog_bg,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp)
                ) {
                    Text(
                        "新建标签",
                        color = colors.dialog_text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        head_note,
                        color = colors.dialog_hint,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
                    )
                    OutlinedTextField(
                        value = new_tag_name,
                        onValueChange = { new_tag_name = it },
                        singleLine = true,
                        placeholder = { Text("标签名") },
                        enabled = !action_busy,
                        isError = tag_name_invalid,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (tag_name_invalid) {
                        Text(
                            "标签名不能以 - 开头",
                            color = colors.danger,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.editor_button_bg)
                                .clickable(enabled = !action_busy) { show_create_tag = false }
                                .padding(horizontal = 16.dp, vertical = 9.dp)
                        ) {
                            Text("取消", color = colors.editor_hint, fontSize = 13.sp)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.editor_sidebar_selected_bg)
                                .clickable(
                                    enabled = new_tag_name.isNotBlank() &&
                                        !tag_name_invalid && !action_busy
                                ) {
                                    run_action(
                                        action = { refs.create_tag(project_root_path, new_tag_name) },
                                        on_success = { show_create_tag = false }
                                    )
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (action_busy) "处理中..." else "创建",
                                color = colors.editor_icon,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun branches_overview_card(
    current_ref: git_ref_entry?,
    local_count: Int,
    remote_count: Int,
    tag_count: Int,
    action_busy: Boolean,
    on_create_branch: () -> Unit,
    on_create_tag: () -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.editor_sidebar_selected_bg.copy(alpha = 0.3f))
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = current_ref?.short_name ?: "分离 HEAD",
                    color = colors.editor_text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (current_ref != null && current_ref.upstream.isNotBlank() &&
                    (current_ref.ahead > 0 || current_ref.behind > 0)
                ) {
                    Text(
                        text = "↑${current_ref.ahead} ↓${current_ref.behind}",
                        color = colors.editor_hint,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = "本地 $local_count · 远程 $remote_count · 标签 $tag_count",
                color = colors.editor_hint,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        IconButton(
            onClick = on_create_branch,
            enabled = !action_busy,
            modifier = Modifier.size(32.dp)
        ) {
            git_icon("Add", colors.editor_icon, 18.dp, content_description = "新建分支")
        }
        IconButton(
            onClick = on_create_tag,
            enabled = !action_busy,
            modifier = Modifier.size(32.dp)
        ) {
            git_icon("Label", colors.editor_icon, 18.dp, content_description = "新建标签")
        }
    }
}

/** 一个折叠 Section：头（名称 + 数量 + 箭头）+ 展开后的层级树行（空则显示「无」）。 */
private fun LazyListScope.ref_section(
    section_key: String,
    title: String,
    section_refs: List<git_ref_entry>,
    expanded: Boolean,
    on_toggle_section: () -> Unit,
    folder_expanded: Map<String, Boolean>,
    on_toggle_folder: (String) -> Unit,
    on_leaf_click: (git_ref_entry) -> Unit
) {
    item(key = "$section_key-header") {
        val colors = app_theme_provider.colors
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = on_toggle_section)
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$title (${section_refs.size})",
                color = colors.editor_hint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            git_icon(
                "ExpandMore",
                colors.editor_hint,
                18.dp,
                modifier = Modifier.rotate(if (expanded) 0f else -90f),
                content_description = if (expanded) "收起" else "展开"
            )
        }
    }
    if (expanded) {
        if (section_refs.isEmpty()) {
            item(key = "$section_key-empty") {
                Text(
                    text = "无",
                    color = app_theme_provider.colors.editor_hint,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 36.dp, top = 4.dp, bottom = 8.dp)
                )
            }
        } else {
            val rows = flatten_ref_tree(build_ref_tree(section_refs), folder_expanded)
            items(
                rows,
                key = { row ->
                    "$section_key-${row.depth}-${row.node.ref?.kind}-" +
                        "${row.node.full_path}-${if (row.node.is_leaf) "leaf" else "dir"}"
                }
            ) { row ->
                if (row.node.is_leaf) {
                    ref_leaf_row(row.node, row.depth, on_leaf_click)
                } else {
                    ref_folder_row(row.node, row.depth, row.is_expanded, on_toggle_folder)
                }
            }
        }
    }
}

@Composable
private fun ref_folder_row(
    node: git_ref_tree_node,
    depth: Int,
    is_expanded: Boolean,
    on_toggle: (String) -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { on_toggle(node.full_path) }
            .padding(start = (16 + depth * 14).dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        git_icon(
            "ExpandMore",
            colors.editor_hint,
            16.dp,
            modifier = Modifier.rotate(if (is_expanded) 0f else -90f),
            content_description = if (is_expanded) "收起" else "展开"
        )
        Text(
            text = node.name,
            color = colors.editor_text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "(${count_ref_leaves(node)})",
            color = colors.editor_hint,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun ref_leaf_row(
    node: git_ref_tree_node,
    depth: Int,
    on_click: (git_ref_entry) -> Unit
) {
    val colors = app_theme_provider.colors
    val ref = node.ref ?: return
    val is_current = ref.kind == git_ref_kind.LOCAL && ref.is_head
    val is_remote = ref.kind == git_ref_kind.REMOTE
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (is_current) colors.editor_sidebar_selected_bg else Color.Transparent)
            .clickable { on_click(ref) }
            .padding(start = (4 + depth * 14).dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (is_remote) {
            git_icon("Cloud", colors.editor_hint, 14.dp, content_description = "远程分支")
        } else {
            Spacer(Modifier.width(20.dp))
        }
        Text(
            text = node.name,
            color = colors.editor_text,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (is_current) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.editor_button_bg)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "当前",
                    color = colors.editor_icon,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (ref.kind == git_ref_kind.LOCAL && ref.upstream.isNotBlank() &&
            (ref.ahead > 0 || ref.behind > 0)
        ) {
            Text(
                text = "↑${ref.ahead} ↓${ref.behind}",
                color = colors.editor_hint,
                fontSize = 10.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun sheet_action(
    label: String,
    icon_name: String,
    danger: Boolean = false,
    enabled: Boolean = true,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = on_click)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            git_icon(icon_name, if (danger) colors.danger else colors.editor_icon, 18.dp)
        }
        Text(
            text = label,
            color = if (danger) colors.danger else colors.dialog_text,
            fontSize = 14.sp
        )
    }
}
