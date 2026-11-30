package com.gostudio.appui.designer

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import kotlin.math.roundToInt
import com.gostudio.appui.designer_colors

@Composable
private fun sheet_title(text: String, onClose: (() -> Unit)? = null) {
    val colors = designer_colors()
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
                Icon(designer_icon("Close"), contentDescription = "关闭", tint = colors.dialog_hint)
            }
        }
    }
}

private fun count_nodes(node: d_node): Int = 1 + node.children.sumOf(::count_nodes)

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
    val colors = designer_colors()

    val collapsed = remember { mutableStateOf(setOf<String>()) }

    designer_scrim(visible = visible, on_dismiss = on_dismiss)
    designer_drawer(visible = visible, from_start = true, width = width) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
            color = colors.dialog_bg,

            shadowElevation = 12.dp
        ) {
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

                    if (root != null) {
                        IconButton(onClick = on_open_reorder, modifier = Modifier.size(40.dp)) {
                            Icon(designer_icon("Sort"), contentDescription = "拖拽排序", tint = colors.dialog_hint, modifier = Modifier.size(20.dp))
                        }
                    }
                    IconButton(onClick = on_dismiss, modifier = Modifier.size(40.dp)) {
                        Icon(designer_icon("Close"), contentDescription = "关闭组件树", tint = colors.dialog_hint)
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
    val colors = designer_colors()
    val is_sel = node === selected
    val is_root = depth == 0
    val node_path = "$path/${node.id.ifBlank { node.tag }}"
    val expanded = node_path !in collapsed.value
    var menu_open by remember { mutableStateOf(false) }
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
                        if (expanded) designer_icon("ExpandMore") else designer_icon("ChevronRight"),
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
                    onClick = { menu_open = false; on_delete(node) }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun designer_reorder_sheet(
    root: d_node?,
    initial_parent: d_node?,
    on_reorder: (parent: d_node, ordered: List<d_node>) -> Unit,
    on_dismiss: () -> Unit
) {
    val colors = designer_colors()
    val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val max_height = (LocalConfiguration.current.screenHeightDp * 0.62f).dp
    val row_height_px = with(LocalDensity.current) { 52.dp.toPx() }
    var current_parent by remember { mutableStateOf(initial_parent ?: root) }
    val live_parent = remember(root, current_parent) {
        val cur = current_parent
        if (root != null && cur != null) find_node(root, cur) ?: root else root
    }
    val children = live_parent?.children.orEmpty()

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
                                    designer_icon("DragHandle"),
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

                                if (item.is_container && item.children.isNotEmpty()) {
                                    Text("${item.children.size} 项", fontSize = 10.sp, color = colors.dialog_hint)
                                    IconButton(onClick = { current_parent = item }, modifier = Modifier.size(36.dp)) {
                                        Icon(
                                            designer_icon("ChevronRight"),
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
