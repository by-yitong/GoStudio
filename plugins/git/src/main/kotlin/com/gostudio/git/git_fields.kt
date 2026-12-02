package com.gostudio.git

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_text_field
import com.jmwl.gostudio.ui.theme.app_theme_provider

@Composable
internal fun git_field(
    value: String,
    on_value_change: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    leading_icon: String? = null,
    problem: String? = null,
    show_problem: Boolean = false,
    enabled: Boolean = true,
    keyboard_type: KeyboardType = KeyboardType.Text,
    ime_action: ImeAction = ImeAction.Default,
    max_lines: Int = 1
) {
    val colors = app_theme_provider.colors
    Column(modifier = modifier.fillMaxWidth()) {
        if (caption != null) {
            git_section_caption(caption)
            Spacer(Modifier.height(6.dp))
        }
        app_text_field(
            value = value,
            onValueChange = on_value_change,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, maxLines = max_lines, overflow = TextOverflow.Ellipsis) },
            singleLine = max_lines == 1,
            minLines = 1,
            maxLines = max_lines,
            enabled = enabled,
            isError = show_problem && problem != null,
            leadingIcon = leading_icon?.let { icon ->
                { git_icon(icon, colors.dialog_input_icon_hint, 20.dp) }
            },
            supportingText = if (show_problem && problem != null) {
                { Text(problem) }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard_type, imeAction = ime_action)
        )
    }
}

@Composable
internal fun git_section_caption(text: String) {
    Text(text = text, color = app_theme_provider.colors.dialog_hint, fontSize = 12.sp)
}

@Composable
internal fun git_command_field(
    value: String,
    on_value_change: (String) -> Unit,
    placeholder: String,
    problem: String?,
    modifier: Modifier = Modifier
) {
    app_text_field(
        value = value,
        onValueChange = on_value_change,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder, maxLines = 4, overflow = TextOverflow.Ellipsis) },
        minLines = 4,
        maxLines = 10,
        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        isError = problem != null,
        supportingText = problem?.let { message ->
            { Text(message) }
        }
    )
}

@Composable
internal fun git_chip(label: String, selected: Boolean, on_click: () -> Unit) {
    val colors = app_theme_provider.colors
    Text(
        text = label,
        color = if (selected) colors.editor_bg else colors.editor_text,
        fontSize = 12.sp,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.editor_icon else colors.editor_button_bg)
            .clickable(onClick = on_click)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}
