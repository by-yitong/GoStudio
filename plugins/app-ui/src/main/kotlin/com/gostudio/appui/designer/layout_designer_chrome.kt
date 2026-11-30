package com.gostudio.appui.designer

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import com.gostudio.appui.designer_colors

internal val DESIGNER_BAR_HEIGHT = 48.dp

internal val DESIGNER_TABS_HEIGHT = 36.dp

@Composable
internal fun designer_icon_button(
    icon: ImageVector,
    content_description: String,
    tint: Color,
    on_click: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String? = null
) {
    val colors = designer_colors()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background by animateColorAsState(
        targetValue = if (pressed) colors.editor_sidebar_selected_bg else Color.Transparent,
        animationSpec = if (pressed) snap() else tween(MOTION_FAST, easing = soft_ease),
        label = "designer_icon_button_background"
    )

    Column(
        modifier = modifier
            .then(if (label == null) Modifier.size(36.dp) else Modifier.width(42.dp).height(44.dp))
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = on_click
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = content_description,
            tint = if (enabled) tint else tint.copy(alpha = 0.32f),
            modifier = Modifier.size(if (label == null) 20.dp else 18.dp)
        )
        if (label != null) {
            Text(
                text = label,
                fontSize = 9.sp,
                lineHeight = 11.sp,
                color = if (enabled) tint else tint.copy(alpha = 0.32f),
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun designer_top_bar(
    has_unsaved_changes: Boolean,
    building: Boolean,
    can_undo: Boolean,
    can_redo: Boolean,
    on_back: () -> Unit,
    on_run: () -> Unit,
    on_stop_build: () -> Unit,
    on_undo: () -> Unit,
    on_redo: () -> Unit,
    on_save: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = designer_colors()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(DESIGNER_BAR_HEIGHT)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        designer_icon_button(
            icon = designer_icon("ArrowBack"),
            content_description = "返回",
            tint = colors.editor_toolbar_icon,
            on_click = on_back
        )

        Text(
            text = "可视化编辑",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.editor_text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 6.dp, end = 4.dp)
        )

        if (building) {
            designer_icon_button(
                icon = designer_icon("Stop"),
                content_description = "停止构建",
                tint = colors.danger,
                on_click = on_stop_build
            )
        } else {
            designer_icon_button(
                icon = designer_icon("PlayArrow"),
                content_description = "运行",
                tint = colors.editor_icon,
                on_click = on_run
            )
        }

        designer_icon_button(
            icon = designer_icon("Undo"),
            content_description = "撤销",
            tint = colors.editor_toolbar_icon,
            enabled = can_undo,
            on_click = on_undo
        )
        designer_icon_button(
            icon = designer_icon("Redo"),
            content_description = "重做",
            tint = colors.editor_toolbar_icon,
            enabled = can_redo,
            on_click = on_redo
        )

        val save_tint = if (has_unsaved_changes) colors.card_bg else colors.editor_icon
        Surface(
            onClick = on_save,
            shape = RoundedCornerShape(8.dp),
            color = if (has_unsaved_changes) colors.editor_icon else colors.editor_sidebar_selected_bg,
            modifier = Modifier
                .padding(start = 2.dp, end = 4.dp)
                .height(34.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = designer_icon("Check"),
                    contentDescription = null,
                    tint = save_tint,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "保存",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = save_tint
                )
            }
        }
    }
}

@Composable
internal fun designer_file_tabs(
    files: List<File>,
    current: File,
    label: (File) -> String,
    is_modified: (File) -> Boolean,
    on_select: (File) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = designer_colors()

    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(DESIGNER_TABS_HEIGHT)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            files.forEach { file ->
                val selected = file.absolutePath == current.absolutePath
                val shape = RoundedCornerShape(8.dp)
                Row(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(shape)
                        .background(if (selected) colors.editor_tab_selected_bg else Color.Transparent)
                        .then(if (selected) Modifier.border(BorderStroke(1.dp, colors.title_highlight.copy(alpha = 0.48f)), shape) else Modifier)
                        .clickable { on_select(file) }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label(file),
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) colors.editor_tab_selected_text else colors.editor_tab_unselected_content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 150.dp)
                    )
                    if (is_modified(file)) {
                        Box(
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colors.editor_tab_selected_icon)
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        )
    }
}

@Composable
internal fun designer_tree_button(on_click: () -> Unit, modifier: Modifier = Modifier) {
    val colors = designer_colors()
    designer_icon_button(
        icon = designer_icon("AccountTree"),
        content_description = "组件层级",
        tint = colors.editor_toolbar_icon,
        label = "层级",
        on_click = on_click,
        modifier = modifier.padding(start = 6.dp)
    )
}

@Composable
internal fun designer_action_bar(
    selection: d_node?,
    can_paste: Boolean,
    panel_open: Boolean,
    on_properties: () -> Unit,
    on_copy: () -> Unit,
    on_paste: () -> Unit,
    on_delete: () -> Unit,
    on_move: (direction: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = designer_colors()
    val has_selection = selection != null
    val icon_tint = colors.editor_toolbar_icon

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(DESIGNER_BAR_HEIGHT)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        val properties_active = has_selection && panel_open
        Surface(
            onClick = on_properties,
            enabled = has_selection,
            shape = RoundedCornerShape(8.dp),
            color = when {
                properties_active -> colors.editor_icon
                has_selection -> colors.editor_sidebar_selected_bg
                else -> colors.editor_button_bg
            },
            modifier = Modifier.height(36.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val tint = when {
                    properties_active -> colors.card_bg
                    has_selection -> colors.editor_icon
                    else -> colors.editor_hint.copy(alpha = 0.5f)
                }
                Icon(
                    imageVector = designer_icon("Tune"),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "属性",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tint
                )
            }
        }

        designer_icon_button(
            icon = if (can_paste) designer_icon("ContentPaste") else designer_icon("ContentCopy"),
            content_description = if (can_paste) "粘贴到这里" else "复制",
            tint = icon_tint,
            enabled = has_selection,
            label = if (can_paste) "粘贴" else "复制",
            on_click = if (can_paste) on_paste else on_copy
        )
        designer_icon_button(
            icon = designer_icon("Delete"),
            content_description = "删除",
            tint = colors.danger,
            enabled = has_selection,
            label = "删除",
            on_click = on_delete
        )
        val can_move = has_selection && selection?.parent != null
        designer_icon_button(
            icon = designer_icon("ArrowUpward"),
            content_description = "上移",
            tint = icon_tint,
            enabled = can_move,
            label = "上移",
            on_click = { on_move(-1) }
        )
        designer_icon_button(
            icon = designer_icon("ArrowDownward"),
            content_description = "下移",
            tint = icon_tint,
            enabled = can_move,
            label = "下移",
            on_click = { on_move(1) }
        )
    }
}
