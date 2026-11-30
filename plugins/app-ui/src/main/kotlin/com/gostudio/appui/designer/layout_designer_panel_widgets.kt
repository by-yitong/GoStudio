package com.gostudio.appui.designer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import com.gostudio.appui.designer_colors

private val LABEL_WIDTH = 52.dp

internal class focused_field_tracker {
    var requester by mutableStateOf<BringIntoViewRequester?>(null)
}

@Composable
internal fun panel_row(
    label: String,
    value: String,
    on_clear: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val colors = designer_colors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = colors.dialog_text,
            maxLines = 1,
            modifier = Modifier.width(LABEL_WIDTH)
        )
        Spacer(Modifier.width(6.dp))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = content
        )
        panel_clear_button(visible = value.isNotBlank(), on_click = on_clear)
    }
}

@Composable
private fun panel_clear_button(visible: Boolean, on_click: () -> Unit) {
    val colors = designer_colors()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed && visible) colors.dialog_icon.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, enabled = visible, onClick = on_click),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = designer_icon("Close"),
            contentDescription = "清除",
            tint = if (visible) colors.dialog_hint else Color.Transparent,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
internal fun compact_field(
    value: String,
    on_value_change: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "",
    max_lines: Int = 1,
    mono: Boolean = false,
    text_align: TextAlign = TextAlign.Start,
    keyboard_type: KeyboardType? = null,
    on_focus_changed: ((Boolean) -> Unit)? = null,
    tracker: focused_field_tracker? = null
) {
    val colors = designer_colors()
    val focus_manager = LocalFocusManager.current
    val bring_into_view = remember { BringIntoViewRequester() }
    BasicTextField(
        value = value,
        onValueChange = on_value_change,
        modifier = modifier
            .bringIntoViewRequester(bring_into_view)
            .onFocusChanged { state ->
                when {
                    state.isFocused -> tracker?.requester = bring_into_view

                    tracker?.requester === bring_into_view -> tracker?.requester = null
                }
                on_focus_changed?.invoke(state.isFocused)
            },
        textStyle = TextStyle(
            fontSize = 13.sp,
            color = colors.dialog_text,
            fontFamily = if (mono) FontFamily.Monospace else null,
            textAlign = text_align
        ),
        singleLine = max_lines == 1,
        maxLines = max_lines,
        keyboardOptions = if (keyboard_type != null) KeyboardOptions(keyboardType = keyboard_type) else KeyboardOptions.Default,
        keyboardActions = KeyboardActions(onDone = { focus_manager.clearFocus() }),
        cursorBrush = SolidColor(colors.dialog_icon),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .heightIn(min = 34.dp)
                    .background(colors.dialog_input_bg, RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                contentAlignment = if (max_lines == 1) Alignment.CenterStart else Alignment.TopStart
            ) {
                if (value.isEmpty() && hint.isNotEmpty()) {
                    Text(text = hint, fontSize = 12.sp, color = colors.dialog_hint, maxLines = max_lines)
                }
                inner()
            }
        }
    )
}

@Composable
internal fun choice_chip(text: String, selected: Boolean, on_click: () -> Unit) {
    val colors = designer_colors()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    selected -> colors.dialog_icon
                    pressed -> colors.dialog_icon.copy(alpha = 0.18f)
                    else -> colors.dialog_input_bg
                }
            )
            .border(
                1.dp,
                if (selected) colors.dialog_icon else colors.dialog_input_border.copy(alpha = 0.55f),
                RoundedCornerShape(8.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = on_click)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.dialog_clone_text else colors.dialog_text,
            maxLines = 1
        )
    }
}

@Composable
internal fun step_button(
    icon: ImageVector,
    content_description: String,
    enabled: Boolean,
    on_step: () -> Unit
) {
    val colors = designer_colors()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    var repeated by remember { mutableStateOf(false) }

    LaunchedEffect(pressed) {
        if (!pressed) {
            delay(200)
            repeated = false
            return@LaunchedEffect
        }
        delay(420)
        repeated = true
        while (true) {
            on_step()
            delay(55)
        }
    }

    Box(
        modifier = Modifier
            .size(32.dp, 32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed) colors.dialog_icon.copy(alpha = 0.16f) else colors.dialog_input_bg)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = { if (!repeated) on_step() }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = content_description,
            tint = if (enabled) colors.dialog_text else colors.dialog_hint.copy(alpha = 0.4f),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
internal fun panel_group_header(title: String) {
    val colors = designer_colors()
    Text(
        text = title,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = colors.dialog_hint,
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.dialog_bg)
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp)
    )
}
