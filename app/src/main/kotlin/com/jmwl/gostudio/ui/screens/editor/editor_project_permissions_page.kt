package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.project.app_permission_option
import com.jmwl.gostudio.project.app_permissions
import com.jmwl.gostudio.ui.theme.app_theme_provider

@Composable
internal fun config_permissions_page(
    permissions: List<String>,
    on_change: (List<String>) -> Unit,
    on_back: () -> Unit
) {
    val colors = app_theme_provider.colors
    var selected by remember(permissions) { mutableStateOf(permissions.toSet()) }
    var query by remember { mutableStateOf(TextFieldValue("")) }
    var draft by remember { mutableStateOf(TextFieldValue("")) }
    var draft_attempted by remember { mutableStateOf(false) }

    fun update(next: Set<String>) {
        selected = next
        on_change(app_permissions.ordered(next))
    }
    val needle = query.text.trim()
    val visible_options = app_permissions.options.filter { option ->
        needle.isEmpty() || option.label.contains(needle, ignoreCase = true) ||
            option.name.contains(needle, ignoreCase = true)
    }
    val visible_customs = app_permissions.custom_names(selected.toList()).filter { name ->
        needle.isEmpty() || name.contains(needle, ignoreCase = true)
    }
    val draft_name = app_permissions.full_name(draft.text)
    val draft_problem = when {
        draft_name == null -> null
        !app_permissions.is_valid_name(draft_name) -> "权限名只能有字母、数字、下划线和点"
        draft_name in selected -> "这项权限已经在清单里了"
        else -> null
    }
    fun add_draft() {
        if (draft_problem != null) {
            draft_attempted = true
            return
        }
        val name = draft_name ?: return
        update(selected + name)
        draft = TextFieldValue("")
        draft_attempted = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.editor_bg)
            .imePadding()
    ) {
        config_top_bar(title = config_page.PERMISSIONS.title, on_back = on_back, on_close = null)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
            placeholder = { Text(text = "搜索权限", fontSize = 14.sp) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = colors.dialog_input_hint,
                    modifier = Modifier.size(20.dp)
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            colors = config_input_colors()
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            config_section("Android 权限") {
                visible_options.forEach { option ->
                    permission_option_row(
                        option = option,
                        checked = option.name in selected,
                        on_toggle = {
                            update(if (option.name in selected) selected - option.name else selected + option.name)
                        }
                    )
                }
                visible_customs.forEach { name ->
                    permission_custom_row(
                        name = name,
                        on_remove = { update(selected - name) }
                    )
                }
                if (visible_options.isEmpty() && visible_customs.isEmpty()) {
                    Text(
                        text = "没有匹配的权限",
                        fontSize = 13.sp,
                        color = colors.card_text_subtitle,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
                    )
                }
            }
            config_section("其他权限") {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(text = "android.permission.XXX", fontSize = 13.sp) },
                        singleLine = true,
                        isError = draft_attempted && draft_problem != null,
                        supportingText = if (draft_attempted && draft_problem != null) {
                            { Text(text = draft_problem, fontSize = 12.sp) }
                        } else null,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add_draft() }),
                        shape = RoundedCornerShape(8.dp),
                        colors = config_input_colors()
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = { add_draft() },
                        enabled = draft.text.isNotBlank()
                    ) {
                        Text(text = "添加", fontSize = 14.sp, color = colors.dialog_clone_bg)
                    }
                }
            }
            Text(
                text = "只有勾选的权限会写进安装包,改动立即保存。清单里没有的,写全名或者只写名字" +
                    "(自动补成 android.permission.)再加进来。运行时用 HasPermission 查询、RequestPermission 申请。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = colors.editor_hint,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp)
            )
        }
    }
}

@Composable
private fun permission_option_row(
    option: app_permission_option,
    checked: Boolean,
    on_toggle: () -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = on_toggle)
            .padding(start = 4.dp, top = 2.dp, end = 16.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(
                checkedColor = colors.title_highlight,
                uncheckedColor = colors.subtitle,
                checkmarkColor = colors.dialog_clone_text
            )
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = option.label, fontSize = 14.sp, color = colors.card_text_title)
            if (option.detail.isNotBlank()) {
                Text(
                    text = option.detail,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = colors.card_text_subtitle
                )
            }
        }
    }
}

@Composable
private fun permission_custom_row(
    name: String,
    on_remove: () -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = on_remove)
            .padding(start = 20.dp, top = 2.dp, end = 16.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            tint = colors.title_highlight,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = app_permissions.display_name(name), fontSize = 14.sp, color = colors.card_text_title)
            Text(
                text = name,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.card_text_subtitle
            )
        }
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "移除",
            tint = colors.card_chevron,
            modifier = Modifier.size(18.dp)
        )
    }
}
