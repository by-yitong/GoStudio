package com.gostudio.appui.designer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.appui.designer_colors
import kotlinx.coroutines.delay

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
