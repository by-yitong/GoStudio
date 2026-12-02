package com.gostudio.git

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_theme_provider

internal val git_field_shape = RoundedCornerShape(10.dp)

@Composable
internal fun git_field_colors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color.Transparent,
    unfocusedBorderColor = Color.Transparent,
    disabledBorderColor = Color.Transparent,
    errorBorderColor = Color.Transparent,
    focusedTextColor = app_theme_provider.colors.dialog_input_text,
    unfocusedTextColor = app_theme_provider.colors.dialog_input_text,
    disabledTextColor = app_theme_provider.colors.dialog_input_hint,
    errorTextColor = app_theme_provider.colors.dialog_input_text,
    cursorColor = app_theme_provider.colors.dialog_input_border,
    errorCursorColor = app_theme_provider.colors.dialog_input_border,
    focusedContainerColor = app_theme_provider.colors.editor_button_bg,
    unfocusedContainerColor = app_theme_provider.colors.editor_button_bg,
    errorContainerColor = app_theme_provider.colors.editor_button_bg,
    focusedPlaceholderColor = app_theme_provider.colors.dialog_input_hint,
    unfocusedPlaceholderColor = app_theme_provider.colors.dialog_input_hint,
    disabledPlaceholderColor = app_theme_provider.colors.dialog_input_hint,
    errorPlaceholderColor = app_theme_provider.colors.dialog_input_hint,
    focusedLeadingIconColor = app_theme_provider.colors.dialog_input_icon,
    unfocusedLeadingIconColor = app_theme_provider.colors.dialog_input_icon_hint,
    focusedSupportingTextColor = app_theme_provider.colors.danger,
    unfocusedSupportingTextColor = app_theme_provider.colors.danger,
    errorSupportingTextColor = app_theme_provider.colors.danger
)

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
    ime_action: ImeAction = ImeAction.Default
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (caption != null) {
            Text(text = caption, color = app_theme_provider.colors.dialog_hint, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
        }
        OutlinedTextField(
            value = value,
            onValueChange = on_value_change,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            shape = git_field_shape,
            enabled = enabled,
            isError = show_problem && problem != null,
            leadingIcon = leading_icon?.let { icon ->
                { git_icon(icon, app_theme_provider.colors.dialog_input_icon_hint, 20.dp) }
            },
            supportingText = if (show_problem && problem != null) {
                { Text(problem) }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard_type, imeAction = ime_action),
            colors = git_field_colors()
        )
    }
}
