package com.jmwl.gostudio.ui.theme

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun app_text_field(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null
) {
    var field_state by remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    val field_value = field_state.copy(text = value)
    SideEffect { field_state = field_value }
    app_text_field(
        value = field_value,
        onValueChange = {
            field_state = it
            onValueChange(it.text)
        },
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        interactionSource = interactionSource
    )
}

@Composable
fun app_text_field(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null
) {
    val colors = app_theme_provider.colors
    Column(modifier) {
        if (label != null) {
            ProvideTextStyle(LocalTextStyle.current.copy(fontSize = 12.sp, lineHeight = 15.sp)) {
                CompositionLocalProvider(LocalContentColor provides colors.dialog_input_hint, content = label)
            }
            Spacer(Modifier.height(3.dp))
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle,
            label = null,
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            supportingText = supportingText,
            isError = isError,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            interactionSource = interactionSource,
            shape = RoundedCornerShape(8.dp),
            colors = app_text_field_colors()
        )
    }
}

fun app_input_container_color(base: Color, surface: Color): Color {
    val base_luminance = base.luminance()
    val surface_luminance = surface.luminance()
    if (kotlin.math.abs(base_luminance - surface_luminance) >= 0.02f) return base
    return if (surface_luminance < 0.5f) {
        Color.White.copy(alpha = 0.12f).compositeOver(base)
    } else {
        Color.Black.copy(alpha = 0.05f).compositeOver(base)
    }
}

@Composable
private fun app_text_field_colors(): TextFieldColors {
    val colors = app_theme_provider.colors
    val container = app_input_container_color(colors.editor_button_bg, colors.dialog_bg)
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color.Transparent,
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        errorBorderColor = Color.Transparent,
        focusedTextColor = colors.dialog_input_text,
        unfocusedTextColor = colors.dialog_input_text,
        disabledTextColor = colors.dialog_input_hint,
        errorTextColor = colors.dialog_input_text,
        cursorColor = colors.dialog_input_border,
        errorCursorColor = colors.dialog_input_border,
        focusedContainerColor = container,
        unfocusedContainerColor = container,
        disabledContainerColor = container,
        errorContainerColor = container,
        focusedPlaceholderColor = colors.dialog_input_hint,
        unfocusedPlaceholderColor = colors.dialog_input_hint,
        disabledPlaceholderColor = colors.dialog_input_hint,
        errorPlaceholderColor = colors.dialog_input_hint,
        focusedLabelColor = colors.dialog_input_hint,
        unfocusedLabelColor = colors.dialog_input_hint,
        disabledLabelColor = colors.dialog_input_hint,
        errorLabelColor = colors.danger,
        focusedLeadingIconColor = colors.dialog_input_icon,
        unfocusedLeadingIconColor = colors.dialog_input_icon_hint,
        disabledLeadingIconColor = colors.dialog_input_icon_hint,
        errorLeadingIconColor = colors.danger,
        focusedTrailingIconColor = colors.dialog_input_icon,
        unfocusedTrailingIconColor = colors.dialog_input_icon_hint,
        disabledTrailingIconColor = colors.dialog_input_icon_hint,
        errorTrailingIconColor = colors.danger,
        focusedSupportingTextColor = colors.dialog_hint,
        unfocusedSupportingTextColor = colors.dialog_hint,
        disabledSupportingTextColor = colors.dialog_hint,
        errorSupportingTextColor = colors.danger
    )
}
