package com.gostudio.appui.designer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.appui.designer_colors
import kotlinx.coroutines.launch

internal val DESIGN_COLOR_PRESETS = listOf(
    "#1A1A1A", "#4A4A4A", "#8A8A8A", "#C4C4C4", "#F5F6F8", "#FFFFFF",
    "#E53935", "#D81B60", "#8E24AA", "#3949AB", "#1E88E5", "#00ACC1",
    "#2E7D32", "#7CB342", "#C0CA33", "#FDD835", "#FB8C00", "#5D4037"
)

internal fun dimension_step(attr: String): Float =
    if (attr.startsWith("layout_margin") || attr.startsWith("padding")) 4f else 1f

internal fun stepped_number(current: String, spec: property_spec, delta: Float): String {
    val number = filter_numeric_input(if (spec.kind == property_kind.DIMENSION) dimension_number(current) else current)
        .toFloatOrNull() ?: spec.fallback ?: 0f

    val low = if (spec.kind == property_kind.DIMENSION) spec.min.coerceAtLeast(0f) else spec.min
    return format_number((number + delta).coerceIn(low, spec.max))
}

internal fun property_value_text(tag: String, attr: String, raw: String?): String =
    if (raw.isNullOrBlank()) effective_default(tag, attr) else property_display(attr, raw)

internal fun panel_tabs_for(groups: List<property_group>, is_root: Boolean): List<String> =
    groups.map { it.title } + if (is_root) emptyList() else listOf(EVENTS_TAB)

internal const val EVENTS_TAB = "事件"

@Composable
internal fun designer_property_panel(
    node: d_node,
    is_root: Boolean,
    id_taken: (String) -> Boolean,
    on_attr_change: (attr: String, value: String) -> Unit,
    on_open_event: (component_id: String, event_type: String) -> Unit,
    on_edit_attribute: (attr: String) -> Unit,
    on_open_example: () -> Unit,
    on_dismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initial_tab: String? = null,
    on_swipe_closed: (() -> Unit)? = null
) {
    val colors = designer_colors()

    var slide by remember { mutableFloatStateOf(0f) }
    val slide_scope = rememberCoroutineScope()
    val close_threshold = with(LocalDensity.current) { 64.dp.toPx() }

    val defined_attrs = attrs_for(node.tag, node.parent?.tag)
    val all_attrs = defined_attrs + node.attrs.keys.filter { it !in defined_attrs && it != "id" }
    val groups = property_groups_for(all_attrs)
    val tabs = panel_tabs_for(groups, is_root)
    var picked by remember(node.uid) { mutableStateOf(initial_tab) }
    val tab = picked?.takeIf { it in tabs } ?: tabs.first()
    val list_state = rememberLazyListState()

    LaunchedEffect(node.uid, tab) { list_state.scrollToItem(0) }

    Surface(
        modifier = modifier
            .graphicsLayer { translationX = slide.coerceAtLeast(0f) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (slide > close_threshold) {
                            on_swipe_closed?.invoke()
                        } else {
                            slide_scope.launch { slide = 0f }
                        }
                    },
                    onDragCancel = { slide_scope.launch { slide = 0f } },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        slide = (slide + amount).coerceAtLeast(0f)
                    }
                )
            },
        shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
        color = colors.dialog_bg,
        shadowElevation = 12.dp
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tag_cn(node.tag),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.dialog_text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = node.tag,
                    fontSize = 10.sp,
                    color = colors.dialog_hint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                header_icon_button(icon = designer_icon("School"), description = "查看这个组件的示例", tint = colors.dialog_icon, on_click = on_open_example)
                header_icon_button(icon = designer_icon("Close"), description = "收起属性面板", tint = colors.dialog_hint, on_click = on_dismiss)
            }

            panel_tabs(tabs, tab, on_select = { picked = it })

            var query by remember(node.uid) { mutableStateOf("") }
            panel_search(query, on_query_change = { query = it })
            val searching = query.isNotBlank()

            LazyColumn(state = list_state, modifier = Modifier.fillMaxWidth().weight(1f)) {
                item(key = "attr:id") {
                    val id = node.id
                    val duplicated = id.isNotBlank() && id_taken(id)
                    Column {
                        property_value_row(
                            label = "ID",
                            value = id.ifBlank { "（未命名）" },
                            customized = id.isNotBlank(),
                            warning = duplicated,
                            on_click = { on_edit_attribute("id") }
                        )
                        if (duplicated) {
                            Text(
                                text = "这个 ID 已经被别的组件用了，生成控件声明会报错",
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                color = colors.danger,
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 4.dp)
                            )
                        }
                    }
                }
                if (searching) {
                    val matches = all_attrs.filter { attribute_matches(it, query) }
                    if (matches.isEmpty()) {
                        item(key = "no-match") {
                            Text(
                                text = "没有找到「$query」\n可以搜属性的中文名（比如「圆角」），也可以搜属性名（corner）",
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = colors.dialog_hint,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }
                    }
                    items(matches, key = { "attr:$it" }) { attr -> attribute_row(node, attr, on_edit_attribute) }
                } else if (tab == EVENTS_TAB) {
                    item(key = "events") { event_section(node, on_open_event) }
                } else {
                    val attrs = groups.firstOrNull { it.title == tab }?.attrs.orEmpty()
                    items(attrs, key = { "attr:$it" }) { attr -> attribute_row(node, attr, on_edit_attribute) }
                }
                item(key = "footer") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun attribute_row(node: d_node, attr: String, on_edit_attribute: (String) -> Unit) {
    val raw = node.attrs[attr]
    property_value_row(
        label = ATTR_CN[attr] ?: attr,
        value = property_value_text(node.tag, attr, raw),
        customized = !raw.isNullOrBlank(),
        on_click = { on_edit_attribute(attr) }
    )
}

@Composable
private fun header_icon_button(icon: ImageVector, description: String, tint: Color, on_click: () -> Unit) {
    val colors = designer_colors()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed) colors.dialog_icon.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = on_click),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = description, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun panel_tabs(tabs: List<String>, selected: String, on_select: (String) -> Unit) {
    val colors = designer_colors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, start = 8.dp, end = 8.dp)
            .horizontalScroll(rememberScrollState())
    ) {
        tabs.forEach { title ->
            val active = title == selected
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            Column(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .widthIn(min = 44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (pressed) colors.dialog_icon.copy(alpha = 0.1f) else Color.Transparent)
                    .clickable(interactionSource = interaction, indication = null) { on_select(title) }
                    .padding(start = 8.dp, end = 8.dp, top = 7.dp, bottom = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) colors.dialog_text else colors.dialog_hint,
                    maxLines = 1
                )
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .width(16.dp)
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(if (active) colors.dialog_icon else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun property_value_row(label: String, value: String, customized: Boolean, warning: Boolean = false, on_click: () -> Unit) {
    val colors = designer_colors()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .background(if (pressed) colors.dialog_icon.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = on_click)
            .padding(start = 14.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 13.sp, color = colors.dialog_text, maxLines = 1)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            color = when {
                warning -> colors.danger
                customized -> colors.dialog_icon
                else -> colors.dialog_hint
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun panel_search(query: String, on_query_change: (String) -> Unit) {
    val colors = designer_colors()
    val focus_manager = LocalFocusManager.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 2.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.dialog_input_bg)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = designer_icon("Search"),
            contentDescription = "搜索属性",
            tint = if (query.isEmpty()) colors.dialog_hint else colors.dialog_text,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        BasicTextField(
            value = query,
            onValueChange = on_query_change,
            singleLine = true,
            textStyle = TextStyle(fontSize = 13.sp, color = colors.dialog_text),
            cursorBrush = SolidColor(colors.dialog_icon),
            keyboardActions = KeyboardActions(onDone = { focus_manager.clearFocus() }),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(text = "搜索属性：中文名或属性名", fontSize = 12.sp, color = colors.dialog_hint)
                    }
                    inner()
                }
            }
        )

        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = query.isNotEmpty(), onClick = { on_query_change("") }),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = designer_icon("Close"),
                contentDescription = "清空搜索",
                tint = if (query.isEmpty()) Color.Transparent else colors.dialog_hint,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun event_section(node: d_node, on_open_event: (String, String) -> Unit) {
    val colors = designer_colors()
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        if (node.id.isBlank()) {
            Text(
                text = "先在其它页签里给它起一个 ID，才能把事件和代码对上",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = colors.dialog_hint
            )
            return@Column
        }
        Text(
            text = "点一个事件：保存布局并回到编辑器，跳到对应的处理代码（没有就生成）",
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = colors.dialog_hint
        )
        FlowRow(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            component_events(node.tag).forEach { (event_type, event_name) ->
                Surface(
                    onClick = { on_open_event(node.id, event_type) },
                    shape = RoundedCornerShape(8.dp),
                    color = colors.dialog_icon.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = event_name,
                        fontSize = 13.sp,
                        color = colors.dialog_icon,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
