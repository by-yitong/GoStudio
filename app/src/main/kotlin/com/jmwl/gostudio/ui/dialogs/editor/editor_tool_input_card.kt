package com.jmwl.gostudio.ui.dialogs.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.theme.jetbrains_mono

internal const val TOOL_INPUT_PLACEHOLDER = "在此粘贴或输入…"

private val tool_input_shape = RoundedCornerShape(12.dp)

private val tool_input_keyboard = KeyboardOptions(
    capitalization = KeyboardCapitalization.None,
    autoCorrectEnabled = false
)

private val tool_input_code_style = TextStyle(fontFamily = jetbrains_mono, fontSize = 13.sp, lineHeight = 18.sp)

private val tool_input_area_style = TextStyle(fontFamily = jetbrains_mono, fontSize = 12.sp, lineHeight = 18.sp)

internal fun tool_input_stats(value: String): String = "${value.lines().size} 行 · ${value.length} 字符"

@Composable
private fun tool_input_clear_button(on_click: () -> Unit) {
    val colors = app_theme_provider.colors
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(onClick = on_click)
            .padding(8.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "清空",
            tint = colors.dialog_input_hint,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
internal fun tool_input_card(
    title: String,
    value: String,
    on_value_change: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    single_line: Boolean = false,
    is_error: Boolean = false,
    min_height: Dp = Dp.Unspecified,
    max_height: Dp = Dp.Unspecified
) {
    val colors = app_theme_provider.colors
    val transformation = remember(colors) { tool_input_visual_transformation(colors) }
    val code_style = if (single_line) tool_input_code_style else tool_input_area_style
    Column(
        modifier = modifier
            .clip(tool_input_shape)
            .background(colors.dialog_card_bg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (is_error) colors.danger else colors.dialog_input_border
            )
            Spacer(Modifier.weight(1f))
            if (!single_line && value.isNotEmpty()) {
                Text(
                    text = tool_input_stats(value),
                    fontSize = 11.sp,
                    color = colors.dialog_input_hint
                )
            }
            if (value.isNotEmpty()) {
                tool_input_clear_button { on_value_change("") }
            }
        }
        BasicTextField(
            value = value,
            onValueChange = on_value_change,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = min_height, max = max_height),
            singleLine = single_line,
            textStyle = code_style.copy(color = colors.dialog_input_text),
            cursorBrush = SolidColor(colors.dialog_input_border),
            keyboardOptions = tool_input_keyboard,
            visualTransformation = transformation,
            decorationBox = { inner_text_field ->
                Box(
                    modifier = Modifier.padding(
                        start = 12.dp,
                        end = 12.dp,
                        top = if (single_line) 4.dp else 6.dp,
                        bottom = if (single_line) 10.dp else 12.dp
                    ),
                    propagateMinConstraints = true
                ) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            style = code_style.copy(color = colors.dialog_input_hint)
                        )
                    }
                    inner_text_field()
                }
            }
        )
    }
}
