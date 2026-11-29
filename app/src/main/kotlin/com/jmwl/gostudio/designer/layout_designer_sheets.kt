package com.jmwl.gostudio.designer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlin.math.roundToInt

/**
 * 布局设计器的两个层：
 * - designer_tree_drawer：组件树，从左边滑出来的抽屉（层级缩进 / 展开折叠 / 点选 / 长按操作 / 排序入口）
 * - designer_reorder_sheet：拖拽排序，底部弹窗（面包屑切换层级，长按拖动整组落位）
 * 数据模型见 layout_designer_activity.kt，页面本身见 layout_designer_screen.kt。
 */

/* ---------- 通用小件 ---------- */

@Composable
private fun sheet_title(text: String, onClose: (() -> Unit)? = null) {
    val colors = app_theme_provider.colors
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = colors.dialog_text,
            modifier = Modifier.weight(1f)
        )
        if (onClose != null) {
            IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Close, contentDescription = "关闭", tint = colors.dialog_hint)
            }
        }
    }
}

/* ---------- 组件层级 ---------- */

private fun count_nodes(node: d_node): Int = 1 + node.children.sumOf(::count_nodes)

/**
 * 组件树：从左边滑出来的抽屉，高度占满整个屏幕。按层级缩进列出所有组件，可以折叠、点选、长按出操作菜单、进拖拽排序。
 * 抽屉外面蒙着一层底色，点一下关掉。要放在工作区的浮层容器里（BoxScope）。
 *
 * 点一个节点只是选中它并收起抽屉——选中之后预览里能看到虚线框，接着改属性（再点一下它或者点「属性」）
 * 还是往它里面拖组件都行。
 *
 * @param width 抽屉的宽度
 */
@Composable
internal fun BoxScope.designer_tree_drawer(
    visible: Boolean,
    width: androidx.compose.ui.unit.Dp,
    root: d_node?,
    selected: d_node?,
    has_clipboard: Boolean,
    clipboard_tag: String?,
    on_select: (d_node) -> Unit,
    on_copy: (d_node) -> Unit,
    on_paste: (d_node) -> Unit,
    on_delete: (d_node) -> Unit,
    on_move: (d_node, Int) -> Unit,
    on_open_reorder: () -> Unit,
    on_dismiss: () -> Unit
) {
    val colors = app_theme_provider.colors
    // 折叠集合按路径记录；抽屉关掉就重置（默认全展开）
    val collapsed = remember { mutableStateOf(setOf<String>()) }

    designer_scrim(visible = visible, on_dismiss = on_dismiss)
    designer_drawer(visible = visible, from_start = true, width = width) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
            color = colors.dialog_bg,
            // 右边一层投影：让它看起来是盖在组件栏和预览上面的一块
            shadowElevation = 12.dp
        ) {
            // 抽屉占满整屏：底色一直铺到状态栏、导航栏底下，内容躲开它们
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("组件树", fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = colors.dialog_text)
                        Text(
                            text = root?.let { "${count_nodes(it)} 个节点" } ?: "布局是空的",
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            color = colors.dialog_hint
                        )
                    }
                    // 排序入口：仅非空布局显示，进入拖拽排序弹窗
                    if (root != null) {
                        IconButton(onClick = on_open_reorder, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Sort, contentDescription = "拖拽排序", tint = colors.dialog_hint, modifier = Modifier.size(20.dp))
                        }
                    }
                    IconButton(onClick = on_dismiss, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "关闭组件树", tint = colors.dialog_hint)
                    }
                }
                if (root == null) {
                    Text(
                        "布局是空的\n关掉这个抽屉，从左边组件栏点一个布局加进来",
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                        color = colors.dialog_hint,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        tree_node_row(
                            node = root,
                            depth = 0,
                            path = "root",
                            selected = selected,
                            collapsed = collapsed,
                            has_clipboard = has_clipboard,
                            clipboard_tag = clipboard_tag,
                            on_select = on_select,
                            on_copy = on_copy,
                            on_paste = on_paste,
                            on_delete = on_delete,
                            on_move = on_move
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun tree_node_row(
    node: d_node,
    depth: Int,
    path: String,
    selected: d_node?,
    collapsed: MutableState<Set<String>>,
    has_clipboard: Boolean,
    clipboard_tag: String?,
    on_select: (d_node) -> Unit,
    on_copy: (d_node) -> Unit,
    on_paste: (d_node) -> Unit,
    on_delete: (d_node) -> Unit,
    on_move: (d_node, Int) -> Unit
) {
    val colors = app_theme_provider.colors
    val is_sel = node === selected
    val is_root = depth == 0
    val node_path = "$path/${node.id.ifBlank { node.tag }}"
    val expanded = node_path !in collapsed.value
    var menu_open by remember { mutableStateOf(false) }
    var confirm_delete_root by remember { mutableStateOf(false) }

    if (confirm_delete_root) {
        AlertDialog(
            onDismissRequest = { confirm_delete_root = false },
            title = { Text("删除根布局", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = { Text("将删除根布局及全部子组件，整个布局会被清空。确定吗？", fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirm_delete_root = false
                    on_delete(node)
                }) { Text("删除", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirm_delete_root = false }) { Text("取消") }
            },
            containerColor = colors.dialog_bg,
            titleContentColor = colors.dialog_text,
            textContentColor = colors.dialog_hint
        )
    }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .combinedClickable(
                    onClick = { on_select(node) },
                    onLongClick = { menu_open = true }
                )
                .background(if (is_sel) colors.dialog_icon.copy(alpha = 0.14f) else Color.Transparent)
                .padding(start = (4 + depth * 16).dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (node.is_container) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clickable {
                            collapsed.value = if (expanded) collapsed.value + node_path else collapsed.value - node_path
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                        contentDescription = if (expanded) "折叠" else "展开",
                        tint = if (is_sel) colors.dialog_icon else colors.dialog_hint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                Spacer(Modifier.size(36.dp))
            }
            Text(
                tag_cn(node.tag),
                fontSize = 13.sp,
                color = if (is_sel) colors.dialog_icon else colors.dialog_text,
                fontWeight = if (is_sel) FontWeight.Bold else FontWeight.Normal
            )
            node.id.takeIf { it.isNotBlank() }?.let {
                Text("  #$it", fontSize = 10.sp, color = colors.dialog_hint)
            }
            if (node.is_container && node.children.isNotEmpty()) {
                Spacer(Modifier.weight(1f))
                Text("${node.children.size} 项", fontSize = 10.sp, color = colors.dialog_hint)
            }
        }

        DropdownMenu(expanded = menu_open, onDismissRequest = { menu_open = false }) {
            DropdownMenuItem(
                text = { Text("复制", fontSize = 13.sp) },
                onClick = { on_copy(node); menu_open = false }
            )
            if (is_root) {
                DropdownMenuItem(
                    text = { Text("删除根布局", fontSize = 13.sp, color = colors.danger) },
                    onClick = { menu_open = false; confirm_delete_root = true }
                )
            } else {
                DropdownMenuItem(
                    text = { Text("删除", fontSize = 13.sp, color = colors.danger) },
                    onClick = { on_delete(node); menu_open = false }
                )
                DropdownMenuItem(
                    text = { Text("上移", fontSize = 13.sp) },
                    onClick = { on_move(node, -1); menu_open = false }
                )
                DropdownMenuItem(
                    text = { Text("下移", fontSize = 13.sp) },
                    onClick = { on_move(node, 1); menu_open = false }
                )
            }
            if (node.is_container && has_clipboard) {
                DropdownMenuItem(
                    text = { Text("粘贴${clipboard_tag?.let { " (${tag_cn(it)})" } ?: ""}", fontSize = 13.sp) },
                    onClick = { on_paste(node); menu_open = false }
                )
            }
        }
    }
    if (node.is_container && expanded) {
        node.children.forEachIndexed { index, child ->
            tree_node_row(
                node = child,
                depth = depth + 1,
                path = "$node_path/$index",
                selected = selected,
                collapsed = collapsed,
                has_clipboard = has_clipboard,
                clipboard_tag = clipboard_tag,
                on_select = on_select,
                on_copy = on_copy,
                on_paste = on_paste,
                on_delete = on_delete,
                on_move = on_move
            )
        }
    }
}

/* ---------- 拖拽排序底部面板 ---------- */

/**
 * 拖拽排序当前层级子组件：
 * - 面包屑沿 parent 链回到 root，点祖先胶囊切换排序层级
 * - 行长按启动拖拽，拖动中该行浮起，其余行按目标位置让位平移，松手整组落位
 * - 树每次重建后 root 是新对象，按内容重定位存活引用，层级失效则退回 root
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun designer_reorder_sheet(
    root: d_node?,
    initial_parent: d_node?,
    on_reorder: (parent: d_node, ordered: List<d_node>) -> Unit,
    on_dismiss: () -> Unit
) {
    val colors = app_theme_provider.colors
    val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val max_height = (LocalConfiguration.current.screenHeightDp * 0.62f).dp
    val row_height_px = with(LocalDensity.current) { 52.dp.toPx() }
    var current_parent by remember { mutableStateOf(initial_parent ?: root) }
    val live_parent = remember(root, current_parent) {
        // 委托属性不能智能转换，取局部值判空后再定位
        val cur = current_parent
        if (root != null && cur != null) find_node(root, cur) ?: root else root
    }
    val children = live_parent?.children.orEmpty()
    // 面包屑链：root → 当前层级
    val crumbs = remember(live_parent) {
        val chain = mutableListOf<d_node>()
        var walk: d_node? = live_parent
        while (walk != null) { chain.add(walk); walk = walk.parent }
        chain.asReversed()
    }
    var dragging_index by remember { mutableStateOf(-1) }
    var drag_offset by remember { mutableFloatStateOf(0f) }

    ModalBottomSheet(
        onDismissRequest = on_dismiss,
        sheetState = sheet_state,
        containerColor = colors.dialog_bg,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(max_height)
                .padding(horizontal = 16.dp)
        ) {
            sheet_title("拖拽排序", on_dismiss)
            // 面包屑：点祖先胶囊回到该层级，当前层级加粗
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                crumbs.forEachIndexed { i, crumb ->
                    if (i > 0) Text("  ›  ", fontSize = 11.sp, color = colors.dialog_hint)
                    val is_current = i == crumbs.lastIndex
                    Surface(
                        onClick = { if (!is_current) current_parent = crumb },
                        shape = RoundedCornerShape(50),
                        color = if (is_current) colors.dialog_icon.copy(alpha = 0.16f) else colors.dialog_card_bg,
                        border = BorderStroke(
                            width = if (is_current) 1.dp else 0.5.dp,
                            color = if (is_current) colors.dialog_icon else colors.editor_divider
                        )
                    ) {
                        Text(
                            tag_cn(crumb.tag),
                            fontSize = 11.sp,
                            fontWeight = if (is_current) FontWeight.Bold else FontWeight.Normal,
                            color = if (is_current) colors.dialog_text else colors.dialog_hint,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (children.size < 2) {
                Text(
                    "子组件不足 2 个，无需排序",
                    fontSize = 12.sp,
                    color = colors.dialog_hint,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    items(children.size) { index ->
                        val item = children[index]
                        val is_dragging = index == dragging_index
                        // 目标位置：拖拽距离换算行数后夹在列表范围内，其余行据此让位
                        val drag_target = if (dragging_index >= 0)
                            (dragging_index + (drag_offset / row_height_px).roundToInt()).coerceIn(0, children.lastIndex)
                        else -1
                        val translation = when {
                            is_dragging -> drag_offset
                            dragging_index >= 0 && index > dragging_index && index <= drag_target -> -row_height_px
                            dragging_index >= 0 && index < dragging_index && index >= drag_target -> row_height_px
                            else -> 0f
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .zIndex(if (is_dragging) 1f else 0f)
                                .graphicsLayer { translationY = translation }
                                .background(if (is_dragging) colors.dialog_icon.copy(alpha = 0.14f) else Color.Transparent)
                                .pointerInput(children) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            dragging_index = index
                                            drag_offset = 0f
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            drag_offset += amount.y
                                        },
                                        onDragEnd = {
                                            val from = dragging_index
                                            val to = (from + (drag_offset / row_height_px).roundToInt())
                                                .coerceIn(0, children.lastIndex)
                                            if (from in children.indices && from != to) {
                                                val moved = children.toMutableList()
                                                moved.add(to, moved.removeAt(from))
                                                live_parent?.let { on_reorder(it, moved) }
                                            }
                                            dragging_index = -1
                                            drag_offset = 0f
                                        },
                                        onDragCancel = {
                                            dragging_index = -1
                                            drag_offset = 0f
                                        }
                                    )
                                }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.DragHandle,
                                    contentDescription = "拖拽",
                                    tint = colors.dialog_hint,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(tag_cn(item.tag), fontSize = 13.sp, color = colors.dialog_text, maxLines = 1)
                                item.id.takeIf { it.isNotBlank() }?.let {
                                    Text("  #$it", fontSize = 10.sp, color = colors.dialog_hint, maxLines = 1)
                                }
                                Spacer(Modifier.weight(1f))
                                // 容器且有子组件：显示数量并允许进入该容器继续排序
                                if (item.is_container && item.children.isNotEmpty()) {
                                    Text("${item.children.size} 项", fontSize = 10.sp, color = colors.dialog_hint)
                                    IconButton(onClick = { current_parent = item }, modifier = Modifier.size(36.dp)) {
                                        Icon(
                                            Icons.Default.ChevronRight,
                                            contentDescription = "进入该容器排序",
                                            tint = colors.dialog_hint,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
