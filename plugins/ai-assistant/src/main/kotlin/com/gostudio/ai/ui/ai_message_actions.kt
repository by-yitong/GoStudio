package com.gostudio.ai.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.ui.theme.app_text_field
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.io.File

/**
 * 消息操作菜单（长按触发）。根据消息角色提供不同操作：
 * - 所有：复制、分享、删除
 * - assistant：重新生成
 * - user：编辑并重发
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ai_message_with_actions(
    services: PluginContext,
    message: com.gostudio.ai.ai_message,
    on_copy: (String) -> Unit,
    on_share: (String) -> Unit,
    on_delete: () -> Unit,
    on_regenerate: () -> Unit = {},
    on_edit: ((String) -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val colors = app_theme_provider.colors
    val haptic = LocalHapticFeedback.current
    var menu_open by remember { mutableStateOf(false) }
    var edit_dialog_open by remember { mutableStateOf(false) }
    var edit_text by remember { mutableStateOf(message.text) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    menu_open = true
                }
            )
    ) {
        content()

        DropdownMenu(
            expanded = menu_open,
            onDismissRequest = { menu_open = false }
        ) {
            // 复制
            DropdownMenuItem(
                text = { Text("复制", fontSize = 13.sp, color = colors.dialog_text) },
                leadingIcon = { ai_icon("ContentCopy", colors.subtitle, 20.dp) },
                onClick = {
                    menu_open = false
                    on_copy(message.text)
                    services.ui.toast("已复制")
                }
            )
            // 分享
            DropdownMenuItem(
                text = { Text("分享", fontSize = 13.sp, color = colors.dialog_text) },
                leadingIcon = { ai_icon("Share", colors.subtitle, 20.dp) },
                onClick = {
                    menu_open = false
                    on_share(message.text)
                }
            )
            // assistant 专属：重新生成
            if (message.role == com.gostudio.ai.ai_message_role.ASSISTANT && !message.is_error && !message.streaming) {
                DropdownMenuItem(
                    text = { Text("重新生成", fontSize = 13.sp, color = colors.dialog_text) },
                    leadingIcon = { ai_icon("Refresh", colors.subtitle, 20.dp) },
                    onClick = {
                        menu_open = false
                        on_regenerate()
                    }
                )
            }
            // user 专属：编辑并重发
            if (message.role == com.gostudio.ai.ai_message_role.USER && on_edit != null) {
                DropdownMenuItem(
                    text = { Text("编辑并重发", fontSize = 13.sp, color = colors.dialog_text) },
                    leadingIcon = { ai_icon("Edit", colors.subtitle, 20.dp) },
                    onClick = {
                        menu_open = false
                        edit_text = message.text
                        edit_dialog_open = true
                    }
                )
            }
            // 删除
            DropdownMenuItem(
                text = { Text("删除", fontSize = 13.sp, color = colors.danger) },
                leadingIcon = { ai_icon("Delete", colors.danger, 20.dp) },
                onClick = {
                    menu_open = false
                    on_delete()
                }
            )
        }
    }

    // 编辑对话框
    if (edit_dialog_open && on_edit != null) {
        ai_edit_message_dialog(
            initial_text = edit_text,
            on_confirm = { new_text ->
                edit_dialog_open = false
                on_edit(new_text)
            },
            on_dismiss = { edit_dialog_open = false }
        )
    }
}

/** 编辑消息的小对话框 */
@Composable
private fun ai_edit_message_dialog(
    initial_text: String,
    on_confirm: (String) -> Unit,
    on_dismiss: () -> Unit
) {
    val colors = app_theme_provider.colors
    var text by remember(initial_text) { mutableStateOf(initial_text) }
    AlertDialog(
        onDismissRequest = on_dismiss,
        title = { Text("编辑消息", color = colors.dialog_text) },
        text = {
            app_text_field(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                minLines = 2,
                maxLines = 6,
            )
        },
        confirmButton = {
            TextButton(onClick = { on_confirm(text) }) {
                Text("重发", color = colors.title_highlight)
            }
        },
        dismissButton = {
            TextButton(onClick = on_dismiss) {
                Text("取消", color = colors.subtitle)
            }
        }
    )
}

/** 分享消息文本：写入插件数据目录的临时文件，交给宿主分享能力调起系统分享 */
internal fun share_text(services: PluginContext, text: String) {
    val dir = File(services.plugin.dataDir, "share").apply { mkdirs() }
    val file = File(dir, "ai-message.txt")
    runCatching { file.writeText(text) }
    services.ui.share(file, "text/plain")
}
