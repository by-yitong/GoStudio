package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_theme_provider

internal class config_text_spec(
    val title: String,
    val value: String,
    val placeholder: String,
    val on_confirm: (String) -> Unit,
    val numeric: Boolean = false,
    val password: Boolean = false,
    val problem: (String) -> String? = { null }
)

internal class config_choice_spec(
    val title: String,
    val options: List<Pair<String, String>>,
    val selected: String,
    val on_select: (String) -> Unit
)

internal sealed class config_edit {
    class text(val spec: config_text_spec) : config_edit()
    class choice(val spec: config_choice_spec) : config_edit()
}

internal enum class config_page(val title: String) {
    SIGNING("签名"),
    PERMISSIONS("权限")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun config_sheet(
    on_dismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = app_theme_provider.colors
    val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = on_dismiss,
        sheetState = sheet_state,
        containerColor = colors.dialog_bg,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
            content = content
        )
    }
}

@Composable
internal fun config_sheet_title(text: String) {
    Text(
        text = text,
        fontSize = 17.sp,
        fontWeight = FontWeight.Medium,
        color = app_theme_provider.colors.dialog_text,
        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
    )
}

@Composable
internal fun config_sheet_actions(
    on_cancel: () -> Unit,
    confirm_enabled: Boolean,
    on_confirm: () -> Unit,
    confirm_text: String = "确定"
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(modifier = Modifier.weight(1f))
        TextButton(onClick = on_cancel) {
            Text(text = "取消", fontSize = 14.sp, color = colors.dialog_hint)
        }
        Spacer(modifier = Modifier.width(8.dp))
        config_accent_button(text = confirm_text, enabled = confirm_enabled, fill = false, on_click = on_confirm)
    }
}

@Composable
internal fun config_text_sheet(spec: config_text_spec, on_dismiss: () -> Unit) {
    config_sheet(on_dismiss = on_dismiss) {
        config_text_sheet_body(spec = spec, on_dismiss = on_dismiss)
    }
}

@Composable
internal fun config_text_sheet_body(spec: config_text_spec, on_dismiss: () -> Unit) {
    var field by remember {
        mutableStateOf(TextFieldValue(spec.value, selection = TextRange(0, spec.value.length)))
    }
    var attempted by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val problem = spec.problem(field.text)
    fun confirm() {
        if (problem != null) {
            attempted = true
            return
        }
        spec.on_confirm(field.text.trim())
        on_dismiss()
    }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(modifier = Modifier.fillMaxWidth()) {
        config_sheet_title(spec.title)
        OutlinedTextField(
            value = field,
            onValueChange = { field = it },
            singleLine = true,
            placeholder = { Text(text = spec.placeholder, fontSize = 14.sp) },
            visualTransformation = if (spec.password) PasswordVisualTransformation() else VisualTransformation.None,
            isError = attempted && problem != null,
            supportingText = if (attempted && problem != null) {
                { Text(text = problem, fontSize = 12.sp) }
            } else null,
            keyboardOptions = KeyboardOptions(
                keyboardType = when {
                    spec.numeric -> KeyboardType.Number
                    spec.password -> KeyboardType.Password
                    else -> KeyboardType.Text
                },
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { confirm() }),
            shape = RoundedCornerShape(8.dp),
            colors = config_input_colors(),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
        )
        config_sheet_actions(on_cancel = on_dismiss, confirm_enabled = problem == null, on_confirm = { confirm() })
    }
}

@Composable
internal fun config_choice_sheet(spec: config_choice_spec, on_dismiss: () -> Unit) {
    config_sheet(on_dismiss = on_dismiss) {
        config_choice_sheet_body(spec = spec, on_dismiss = on_dismiss)
    }
}

@Composable
internal fun config_choice_sheet_body(spec: config_choice_spec, on_dismiss: () -> Unit) {
    val colors = app_theme_provider.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        config_sheet_title(spec.title)
        spec.options.forEach { (value, label) ->
            val active = value == spec.selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        spec.on_select(value)
                        on_dismiss()
                    }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    fontSize = 15.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) colors.title_highlight else colors.dialog_text,
                    modifier = Modifier.weight(1f)
                )
                if (active) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = colors.title_highlight,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
