package com.jmwl.gostudio.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

@Composable
fun app_tonal_button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(8.dp),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content_color: Color = Color.Unspecified,
    content: @Composable RowScope.() -> Unit
) {
    val colors = app_theme_provider.colors
    val container = app_input_container_color(colors.editor_button_bg, colors.dialog_bg)
    val text = if (content_color == Color.Unspecified) colors.title_highlight else content_color
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = text,
            disabledContainerColor = container.copy(alpha = 0.5f),
            disabledContentColor = text.copy(alpha = 0.38f)
        ),
        contentPadding = contentPadding,
        content = content
    )
}
