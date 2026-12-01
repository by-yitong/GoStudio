package com.gostudio.git

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_theme_provider

internal fun git_remote_name_problem(name: String, existing: List<String>, editing: String?): String? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> "请填写名称"
        trimmed.startsWith("-") -> "名称不能以 - 开头"
        !trimmed.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' } -> "名称只能用字母、数字、点、横线和下划线"
        trimmed != editing && trimmed in existing -> "已经有同名远程仓库了"
        else -> null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun git_remotes_sheet(
    remotes: List<git_remote>,
    busy: Boolean,
    error: String?,
    on_dismiss: () -> Unit,
    on_save: (name: String, url: String, editing: String?) -> Unit,
    on_remove: (String) -> Unit
) {
    val colors = app_theme_provider.colors
    var editing by remember { mutableStateOf<String?>(null) }
    var form_open by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }

    fun open_form(remote: git_remote?) {
        editing = remote?.name
        name = remote?.name ?: "origin"
        url = remote?.fetch_url.orEmpty()
        attempted = false
        form_open = true
    }

    val name_problem = git_remote_name_problem(name, remotes.map { it.name }, editing)
    val url_problem = if (url.trim().isEmpty()) "请填写仓库地址" else null
    val can_save = !busy && name_problem == null && url_problem == null

    ModalBottomSheet(
        onDismissRequest = { if (!busy) on_dismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.dialog_bg,
        contentColor = colors.editor_text
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = "远程仓库", color = colors.editor_text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = "获取、拉取、推送都走这里配置的仓库。第一次推送会把当前分支和远程的同名分支关联起来。",
                color = colors.editor_hint,
                fontSize = 12.sp
            )
            error?.let { Text(text = it, color = colors.danger, fontSize = 12.sp) }
            if (busy) {
                Text(text = "处理中...", color = colors.title_highlight, fontSize = 12.sp)
            }
            if (remotes.isEmpty() && !form_open) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.editor_button_bg)
                        .padding(14.dp)
                ) {
                    Text(text = "还没有远程仓库", color = colors.editor_hint, fontSize = 13.sp)
                }
            }
            if (form_open) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.editor_button_bg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (editing == null) "添加远程仓库" else "修改 ${editing}",
                        color = colors.editor_text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (editing == null) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("名称") },
                            placeholder = { Text("origin") },
                            singleLine = true,
                            isError = attempted && name_problem != null,
                            supportingText = if (attempted && name_problem != null) {
                                { Text(name_problem) }
                            } else null,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("仓库地址") },
                        placeholder = { Text("https://github.com/user/repo.git") },
                        singleLine = true,
                        isError = attempted && url_problem != null,
                        supportingText = if (attempted && url_problem != null) {
                            { Text(url_problem) }
                        } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !busy, onClick = { form_open = false }) { Text("取消", color = colors.editor_hint) }
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                attempted = true
                                if (can_save) {
                                    form_open = false
                                    on_save(name.trim(), url.trim(), editing)
                                }
                            }
                        ) { Text("保存", color = colors.editor_icon) }
                    }
                }
            } else {
                remotes.forEach { remote ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.editor_button_bg)
                            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = remote.name, color = colors.editor_text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = remote.fetch_url,
                                color = colors.editor_hint,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(enabled = !busy, onClick = { open_form(remote) }) { Text("编辑", color = colors.editor_icon) }
                        TextButton(enabled = !busy, onClick = { on_remove(remote.name) }) { Text("删除", color = colors.danger) }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !busy) { open_form(null) }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    git_icon("Add", colors.editor_icon, 20.dp)
                    Text(text = "添加远程仓库", color = colors.editor_icon, fontSize = 14.sp)
                }
            }
            HorizontalDivider(color = colors.editor_divider)
            Text(
                text = "仓库地址可以是 HTTPS(https://…)或 SSH(git@…),登录方式在「设置 → Git」里配置。",
                color = colors.editor_hint,
                fontSize = 11.sp
            )
        }
    }
}
