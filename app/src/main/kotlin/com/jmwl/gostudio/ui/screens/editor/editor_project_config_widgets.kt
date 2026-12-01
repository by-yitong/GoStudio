package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_theme_provider

@Composable
internal fun config_top_bar(
    title: String,
    on_back: (() -> Unit)?,
    on_close: (() -> Unit)?
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (on_back != null) {
            IconButton(onClick = on_back) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = colors.editor_toolbar_icon
                )
            }
        }
        Text(
            text = title,
            color = colors.editor_text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .weight(1f)
                .padding(start = if (on_back != null) 0.dp else 18.dp)
        )
        if (on_close != null) {
            IconButton(onClick = on_close) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "关闭",
                    tint = colors.editor_toolbar_icon
                )
            }
        }
    }
}

@Composable
internal fun config_section(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        config_section_label(title)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(app_theme_provider.colors.card_bg),
            content = content
        )
    }
}

@Composable
internal fun config_section_label(title: String) {
    Text(
        text = title,
        fontSize = 12.sp,
        color = app_theme_provider.colors.editor_hint,
        modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
    )
}

@Composable
internal fun config_row(
    title: String,
    on_click: (() -> Unit)?,
    vertical_padding: Dp = 8.dp,
    value: @Composable () -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (on_click != null) Modifier.clickable(onClick = on_click) else Modifier)
            .padding(start = 16.dp, top = vertical_padding, end = 12.dp, bottom = vertical_padding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, fontSize = 14.sp, color = colors.card_text_title)
        Spacer(modifier = Modifier.width(16.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterEnd
        ) {
            value()
        }
        if (on_click != null) {
            Spacer(modifier = Modifier.width(2.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.card_chevron,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
internal fun config_value_text(text: String, blank_text: String = "未设置") {
    val colors = app_theme_provider.colors
    Text(
        text = text.ifBlank { blank_text },
        fontSize = 13.sp,
        color = if (text.isBlank()) colors.card_chevron else colors.card_text_subtitle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.End
    )
}

@Composable
internal fun config_info_row(title: String, value: String) {
    config_row(title = title, on_click = null) { config_value_text(value, blank_text = "未选择") }
}

@Composable
internal fun config_value_row(
    title: String,
    value: String,
    blank_text: String = "未设置",
    on_click: () -> Unit
) {
    config_row(title = title, on_click = on_click) { config_value_text(value, blank_text) }
}

@Composable
internal fun config_card_button(text: String, enabled: Boolean, on_click: () -> Unit) {
    Button(
        onClick = on_click,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = app_theme_provider.colors.card_bg,
            contentColor = app_theme_provider.colors.card_text_title,
            disabledContainerColor = app_theme_provider.colors.card_bg,
            disabledContentColor = app_theme_provider.colors.card_text_subtitle
        )
    ) {
        Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun config_accent_button(
    text: String,
    enabled: Boolean,
    fill: Boolean,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    Button(
        onClick = on_click,
        enabled = enabled,
        modifier = Modifier
            .then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .height(44.dp),
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.dialog_clone_bg,
            contentColor = colors.dialog_clone_text,
            disabledContainerColor = colors.dialog_hint.copy(alpha = 0.3f),
            disabledContentColor = colors.dialog_clone_text
        ),
        contentPadding = PaddingValues(horizontal = if (fill) 24.dp else 20.dp, vertical = 8.dp)
    ) {
        Text(text = text, fontSize = 14.sp)
    }
}

@Composable
internal fun config_field(
    label: String,
    value: String,
    on_value_change: (String) -> Unit,
    placeholder: String = "",
    password: Boolean = false,
    numeric: Boolean = false,
    on_done: (() -> Unit)? = null,
    supporting_text: String? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = on_value_change,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label, fontSize = 13.sp) },
        placeholder = { Text(placeholder, fontSize = 14.sp) },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        isError = supporting_text != null,
        supportingText = if (supporting_text != null) {
            { Text(supporting_text, fontSize = 12.sp) }
        } else null,
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                numeric -> KeyboardType.Number
                password -> KeyboardType.Password
                else -> KeyboardType.Text
            },
            imeAction = if (on_done != null) ImeAction.Done else ImeAction.Default
        ),
        keyboardActions = if (on_done != null) KeyboardActions(onDone = { on_done() }) else KeyboardActions.Default,
        shape = RoundedCornerShape(8.dp),
        colors = config_input_colors()
    )
}

@Composable
internal fun config_input_colors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = app_theme_provider.colors.dialog_input_border,
    unfocusedBorderColor = app_theme_provider.colors.dialog_input_hint.copy(alpha = 0.5f),
    errorBorderColor = app_theme_provider.colors.danger,
    focusedTextColor = app_theme_provider.colors.dialog_input_text,
    unfocusedTextColor = app_theme_provider.colors.dialog_input_text,
    errorTextColor = app_theme_provider.colors.dialog_input_text,
    cursorColor = app_theme_provider.colors.dialog_input_border,
    focusedLabelColor = app_theme_provider.colors.dialog_input_border,
    unfocusedLabelColor = app_theme_provider.colors.dialog_input_hint,
    errorLabelColor = app_theme_provider.colors.danger,
    focusedContainerColor = app_theme_provider.colors.dialog_input_bg,
    unfocusedContainerColor = app_theme_provider.colors.dialog_input_bg,
    errorContainerColor = app_theme_provider.colors.dialog_input_bg,
    focusedPlaceholderColor = app_theme_provider.colors.dialog_input_hint,
    unfocusedPlaceholderColor = app_theme_provider.colors.dialog_input_hint,
    errorPlaceholderColor = app_theme_provider.colors.dialog_input_hint,
    errorSupportingTextColor = app_theme_provider.colors.danger
)
