package com.jmwl.gostudio.designer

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Undo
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
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.theme.motion
import java.io.File

/** 顶栏和预览底部操作栏的高度，和编辑器顶部的两行一致。 */
internal val DESIGNER_BAR_HEIGHT = 48.dp

/** 文件标签栏的高度，和编辑器的文件标签栏一致。 */
internal val DESIGNER_TABS_HEIGHT = 36.dp

/**
 * 设计器里的方形图标按钮（和编辑器顶栏同款）：按下时底色染上强调色的淡色，松开淡出。
 *
 * @param label 不为空时在图标下面加一行小字（操作栏里的按钮靠它说明用途）
 */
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
    val colors = app_theme_provider.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background by animateColorAsState(
        targetValue = if (pressed) colors.editor_sidebar_selected_bg else Color.Transparent,
        animationSpec = if (pressed) snap() else tween(motion.FAST, easing = motion.soft),
        label = "designer_icon_button_background"
    )

    Column(
        modifier = modifier
            .then(if (label == null) Modifier.size(36.dp) else Modifier.width(42.dp).height(44.dp))
            .clip(RoundedCornerShape(10.dp))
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

/**
 * 设计器顶栏：返回 · 页面名 · 运行 / 停止构建 · 撤销/重做 · 保存。
 * 当前是哪个文件显示在下面一行的文件标签栏里，这里不重复；组件树的入口在页面左下角的操作栏里。
 *
 * @param has_unsaved_changes 当前文件有没保存的修改：保存键反白提醒
 * @param building 正在构建：运行键变成停止
 */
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
    val colors = app_theme_provider.colors

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(DESIGNER_BAR_HEIGHT)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        designer_icon_button(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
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
                icon = Icons.Default.Stop,
                content_description = "停止构建",
                tint = colors.danger,
                on_click = on_stop_build
            )
        } else {
            designer_icon_button(
                icon = Icons.Default.PlayArrow,
                content_description = "运行",
                tint = colors.editor_icon,
                on_click = on_run
            )
        }

        designer_icon_button(
            icon = Icons.Default.Undo,
            content_description = "撤销",
            tint = colors.editor_toolbar_icon,
            enabled = can_undo,
            on_click = on_undo
        )
        designer_icon_button(
            icon = Icons.Default.Redo,
            content_description = "重做",
            tint = colors.editor_toolbar_icon,
            enabled = can_redo,
            on_click = on_redo
        )
        // 有没保存的修改时保存键反白（这一页唯一的主操作）；刚保存完回到普通的淡底
        val save_tint = if (has_unsaved_changes) colors.card_bg else colors.editor_icon
        Surface(
            onClick = on_save,
            shape = RoundedCornerShape(10.dp),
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
                    imageVector = Icons.Default.Check,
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

/**
 * 文件标签栏：项目里所有能可视化编辑的 xml 布局，点一下切过去。
 * 样式和编辑器的文件标签一致：选中的是一块带框的标签，其余只有文件名；有没保存的修改时跟一个圆点。
 */
@Composable
internal fun designer_file_tabs(
    files: List<File>,
    current: File,
    label: (File) -> String,
    is_modified: (File) -> Boolean,
    on_select: (File) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors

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

/**
 * 操作栏左头上的组件树入口：占在组件栏那一列的正下方（页面左下角），和右边的操作键同款。
 */
@Composable
internal fun designer_tree_button(on_click: () -> Unit, modifier: Modifier = Modifier) {
    val colors = app_theme_provider.colors
    designer_icon_button(
        icon = Icons.Default.AccountTree,
        content_description = "组件层级",
        tint = colors.editor_toolbar_icon,
        label = "层级",
        on_click = on_click,
        modifier = modifier.padding(start = 6.dp)
    )
}

/**
 * 预览底部的操作栏：属性 · 复制/粘贴 · 删除 · 上移 · 下移。
 * 没有选中组件时按钮都还在，只是变灰，栏的高度和按钮位置不跳。
 *
 * @param can_paste 剪贴板里有东西，并且选中的是可以往里贴的容器；此时复制键变成粘贴键
 * @param panel_open 属性面板开着：属性键反白，一眼看得出再点一下是收起
 */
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
    val colors = app_theme_provider.colors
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
            shape = RoundedCornerShape(10.dp),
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
                    imageVector = Icons.Default.Tune,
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
            icon = if (can_paste) Icons.Default.ContentPaste else Icons.Default.ContentCopy,
            content_description = if (can_paste) "粘贴到这里" else "复制",
            tint = icon_tint,
            enabled = has_selection,
            label = if (can_paste) "粘贴" else "复制",
            on_click = if (can_paste) on_paste else on_copy
        )
        designer_icon_button(
            icon = Icons.Default.Delete,
            content_description = "删除",
            tint = colors.danger,
            enabled = has_selection,
            label = "删除",
            on_click = on_delete
        )
        val can_move = has_selection && selection?.parent != null
        designer_icon_button(
            icon = Icons.Default.ArrowUpward,
            content_description = "上移",
            tint = icon_tint,
            enabled = can_move,
            label = "上移",
            on_click = { on_move(-1) }
        )
        designer_icon_button(
            icon = Icons.Default.ArrowDownward,
            content_description = "下移",
            tint = icon_tint,
            enabled = can_move,
            label = "下移",
            on_click = { on_move(1) }
        )
    }
}
