package com.gostudio.appui

import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

val local_appui_icons = compositionLocalOf<(String) -> ImageVector?> { { null } }

@Composable
internal fun appui_icon(name: String): ImageVector? = local_appui_icons.current(name)

internal class designer_colors(
    val editor_bg: Color,
    val editor_text: Color,
    val editor_hint: Color,
    val editor_icon: Color,
    val editor_toolbar_icon: Color,
    val editor_button_bg: Color,
    val editor_divider: Color,
    val editor_sidebar_selected_bg: Color,
    val editor_tab_selected_bg: Color,
    val editor_tab_selected_icon: Color,
    val editor_tab_selected_text: Color,
    val editor_tab_unselected_content: Color,
    val title_highlight: Color,
    val card_bg: Color,
    val dialog_bg: Color,
    val dialog_text: Color,
    val dialog_hint: Color,
    val dialog_icon: Color,
    val dialog_card_bg: Color,
    val dialog_clone_text: Color,
    val dialog_input_bg: Color,
    val dialog_input_border: Color,
    val danger: Color
)

@Composable
internal fun designer_colors(): designer_colors {
    val scheme = MaterialTheme.colorScheme
    return designer_colors(
        editor_bg = scheme.background,
        editor_text = scheme.onBackground,
        editor_hint = scheme.onSurfaceVariant,
        editor_icon = scheme.primary,
        editor_toolbar_icon = scheme.onSurfaceVariant,
        editor_button_bg = scheme.surfaceVariant,
        editor_divider = scheme.outlineVariant,
        editor_sidebar_selected_bg = scheme.onSurfaceVariant.copy(alpha = 0.16f),
        editor_tab_selected_bg = scheme.onSurfaceVariant.copy(alpha = 0.10f),
        editor_tab_selected_icon = scheme.primary,
        editor_tab_selected_text = scheme.onSurface,
        editor_tab_unselected_content = scheme.onSurfaceVariant,
        title_highlight = scheme.primary,
        card_bg = scheme.surfaceContainerLow,
        dialog_bg = scheme.surfaceContainerHigh,
        dialog_text = scheme.onSurface,
        dialog_hint = scheme.onSurfaceVariant,
        dialog_icon = scheme.primary,
        dialog_card_bg = scheme.surfaceContainer,
        dialog_clone_text = scheme.onPrimary,
        dialog_input_bg = scheme.surfaceContainerHighest,
        dialog_input_border = scheme.outlineVariant,
        danger = scheme.error
    )
}

@Composable
internal fun runtime_background_color(): Color {
    val context = LocalContext.current
    val values = context.obtainStyledAttributes(intArrayOf(android.R.attr.colorBackground))
    return try {
        Color(values.getColor(0, android.graphics.Color.TRANSPARENT))
    } finally {
        values.recycle()
    }
}
