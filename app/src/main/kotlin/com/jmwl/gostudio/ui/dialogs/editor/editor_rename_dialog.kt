package com.jmwl.gostudio.ui.dialogs.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.lsp.gopls.gopls_rename_name_problem
import com.jmwl.gostudio.ui.theme.app_text_field
import com.jmwl.gostudio.ui.theme.app_theme_provider

@Composable
fun editor_rename_dialog(
    current_name: String,
    on_confirm: (String) -> Unit,
    on_dismiss: () -> Unit
) {
    val colors = app_theme_provider.colors
    var field by remember(current_name) {
        mutableStateOf(TextFieldValue(text = current_name, selection = TextRange(0, current_name.length)))
    }
    val problem = gopls_rename_name_problem(field.text)
    val changed = field.text != current_name && problem == null

    AlertDialog(
        onDismissRequest = on_dismiss,
        containerColor = colors.dialog_bg,
        shape = RoundedCornerShape(16.dp),
        title = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Default.DriveFileRenameOutline,
                    contentDescription = null,
                    tint = colors.dialog_icon,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "重命名",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.dialog_text
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                app_text_field(
                    value = field,
                    onValueChange = { field = it },
                    label = { Text("新的名字") },
                    supportingText = problem?.let { message -> { Text(message) } },
                    isError = problem != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "所有用到这个名字的地方会一起改，改完自动保存。有未保存更改的文件会先保存。",
                    color = colors.dialog_hint,
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { on_confirm(field.text) },
                enabled = changed,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.dialog_clone_bg,
                    contentColor = colors.dialog_clone_text
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("重命名", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(
                onClick = on_dismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.dialog_hint)
            ) {
                Text("取消", fontSize = 14.sp)
            }
        }
    )
}
