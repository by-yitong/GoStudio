package com.jmwl.gostudio.designer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.io.File

/** 颜色属性的预设色板：中性灰阶 + 常用色相，够覆盖大多数界面。 */
internal val DESIGN_COLOR_PRESETS = listOf(
    "#1A1A1A", "#4A4A4A", "#8A8A8A", "#C4C4C4", "#F5F6F8", "#FFFFFF",
    "#E53935", "#D81B60", "#8E24AA", "#3949AB", "#1E88E5", "#00ACC1",
    "#2E7D32", "#7CB342", "#C0CA33", "#FDD835", "#FB8C00", "#5D4037"
)

/** 步进键一步走多少：边距、内边距按 4dp 走（界面的间距都是 4 的倍数），尺寸和字号按 1 走。 */
internal fun dimension_step(attr: String): Float =
    if (attr.startsWith("layout_margin") || attr.startsWith("padding")) 4f else 1f

/**
 * 按一下步进键之后的属性值。
 * 当前值读不出来（没设置，或者刚敲了一半）就从控件默认的数起（[property_spec.fallback]，没写就按 0）；
 * 结果夹在 [property_spec] 的范围里。返回的是纯数字（不带单位），调用方按需要拼单位。
 *
 * 没有默认值可参考时按 0 起是对的（边距没设就是 0）；字号这种不设也有实际大小的，从 0 起按一下「+」会变成 1sp。
 */
internal fun stepped_number(current: String, spec: property_spec, delta: Float): String {
    val number = filter_numeric_input(if (spec.kind == property_kind.DIMENSION) dimension_number(current) else current)
        .toFloatOrNull() ?: spec.fallback ?: 0f
    // 尺寸类不认负数（边距填负的没意义），但各属性自己的下限照样管用：字号最低 8sp
    val low = if (spec.kind == property_kind.DIMENSION) spec.min.coerceAtLeast(0f) else spec.min
    return format_number((number + delta).coerceIn(low, spec.max))
}

/**
 * 属性面板：从右边滑进来的抽屉，高度占满整个屏幕，所有属性就地编辑，改一下预览立刻跟着变。
 * 大小和位置由调用方通过 [modifier] 给。它盖在预览上面——手机上这一列没有多宽，面板要够高才放得下更多属性行，
 * 所以是「换一列」：看预览的时候收起它，改属性的时候打开它。
 *
 * 最上面固定一行 ID——写 Go 代码时要靠它找到控件，所以不跟着列表滚。
 * 下面按「内容 / 外观 / 尺寸与位置 / 行为 / 其他属性」分段，标题吸顶；非根组件最后是事件。
 * 每一行右边有一个清除键，把这个属性恢复成「没设置」。在面板上往右滑一段也能把它收起来。
 *
 * @param viewport_key 面板可见范围变了（键盘弹出来把它挤矮）时跟着变的值：变了就把有焦点的输入框重新滚到可见范围里
 * @param on_swipe_closed 用户在面板上往右滑把它划走了
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun designer_property_panel(
    node: d_node,
    is_root: Boolean,
    project_dir: File,
    id_taken: (String) -> Boolean,
    on_attr_change: (attr: String, value: String) -> Unit,
    on_open_event: (component_id: String, event_type: String) -> Unit,
    on_dismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewport_key: Any? = null,
    on_swipe_closed: (() -> Unit)? = null
) {
    val colors = app_theme_provider.colors
    val focused = remember { focused_field_tracker() }
    // 往右滑：跟手；松手时滑过一段就收起，没滑够就回到原位
    var slide by remember { mutableFloatStateOf(0f) }
    val slide_scope = rememberCoroutineScope()
    val close_threshold = with(LocalDensity.current) { 64.dp.toPx() }
    // 面板变矮（键盘弹出）或者焦点换了输入框：稍等布局稳定，把有焦点的那个滚出来。
    // 键盘动画期间这个值会连着变，每次都重新计时，停下来之后才滚
    LaunchedEffect(viewport_key, focused.requester) {
        val requester = focused.requester ?: return@LaunchedEffect
        delay(160)
        runCatching { requester.bringIntoView() }
    }
    val defined_attrs = attrs_for(node.tag, node.parent?.tag)
    val all_attrs = defined_attrs + node.attrs.keys.filter { it !in defined_attrs }
    val groups = property_groups_for(all_attrs)
    val list_state = rememberLazyListState()
    // 换了组件就回到最上面；就地改属性不会触发（uid 没变），滚动位置不动
    LaunchedEffect(node.uid) { list_state.scrollToItem(0) }

    Surface(
        modifier = modifier
            .graphicsLayer { translationX = slide.coerceAtLeast(0f) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (slide > close_threshold) {
                            // 位移不归零：接下来滑出屏幕的动画从手指松开的地方接着滑，不会先跳回去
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
        // 左边一层投影：让它看起来是盖在预览上面的一块，而不是和组件栏连成一整列
        shadowElevation = 12.dp
    ) {
        // 抽屉占满整屏：底色一直铺到状态栏、导航栏底下，内容躲开它们；键盘弹出来时内容再往上让
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // 头部：组件名 · 类型 · 收起
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp),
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
                val close_interaction = remember { MutableInteractionSource() }
                val close_pressed by close_interaction.collectIsPressedAsState()
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (close_pressed) colors.dialog_icon.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable(interactionSource = close_interaction, indication = null, onClick = on_dismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "收起属性面板",
                        tint = colors.dialog_hint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            id_row(node, id_taken, on_attr_change, focused)

            // 搜索：按中文名或者属性名筛，一段里一项都不剩的整段不出；没有字的时候照常全列
            var query by remember(node.uid) { mutableStateOf("") }
            panel_search(query, on_query_change = { query = it })
            val searching = query.isNotBlank()
            val shown_groups = if (!searching) groups else groups
                .map { group -> group.copy(attrs = group.attrs.filter { attr -> attribute_matches(attr, query) }) }
                .filter { it.attrs.isNotEmpty() }

            LazyColumn(state = list_state, modifier = Modifier.fillMaxWidth().weight(1f)) {
                if (searching && shown_groups.isEmpty()) {
                    item(key = "no-match") {
                        Text(
                            text = "没有找到「$query」\n可以搜属性的中文名（比如「圆角」），也可以搜属性名（corner）",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = colors.dialog_hint,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                        )
                    }
                }
                shown_groups.forEach { group ->
                    stickyHeader(key = "header:${group.title}") { panel_group_header(group.title) }
                    items(group.attrs, key = { "attr:$it" }) { attr ->
                        attr_row(attr, node, project_dir, on_attr_change, focused)
                    }
                }
                // 正在找属性的时候不给事件占地方
                if (!is_root && !searching) {
                    stickyHeader(key = "header:事件") { panel_group_header("事件") }
                    item(key = "events") { event_section(node, on_open_event) }
                }
                item(key = "footer") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

/* ---------- ID ---------- */

/**
 * 属性面板的搜索框，固定在 ID 下面。属性多了一屏翻不完，想改哪一项直接打名字或者属性名就筛出来了。
 */
@Composable
private fun panel_search(query: String, on_query_change: (String) -> Unit) {
    val colors = app_theme_provider.colors
    val focus_manager = LocalFocusManager.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 4.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.dialog_input_bg)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Search,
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
        // 清空键一直占着位置：框的宽度不跳
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(enabled = query.isNotEmpty(), onClick = { on_query_change("") }),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "清空搜索",
                tint = if (query.isEmpty()) Color.Transparent else colors.dialog_hint,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun id_row(node: d_node, id_taken: (String) -> Boolean, on_attr_change: (String, String) -> Unit, focused: focused_field_tracker) {
    val colors = app_theme_provider.colors
    val id = node.id
    val duplicated = id.isNotBlank() && id_taken(id)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "ID",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.dialog_text,
                modifier = Modifier.width(52.dp)
            )
            Spacer(Modifier.width(6.dp))
            compact_field(
                value = id,
                on_value_change = { on_attr_change("id", filter_id_input(it)) },
                hint = "代码里用它找到这个控件",
                mono = true,
                modifier = Modifier.weight(1f),
                tracker = focused
            )
        }
        if (duplicated) {
            Text(
                text = "这个 ID 已经被别的组件用了，生成控件声明会报错",
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = colors.danger,
                modifier = Modifier.padding(start = 68.dp, top = 2.dp)
            )
        }
    }
}

/* ---------- 各类属性行 ---------- */

@Composable
private fun attr_row(
    attr: String,
    node: d_node,
    project_dir: File,
    on_attr_change: (String, String) -> Unit,
    focused: focused_field_tracker
) {
    val value = node.attrs[attr].orEmpty()
    val spec = property_spec_for(attr)
    when (spec.kind) {
        property_kind.BOOLEAN -> switch_row(attr, value, on_attr_change)
        property_kind.SINGLE_CHOICE -> choice_row(attr, spec.options, value, on_attr_change)
        property_kind.MULTI_CHOICE -> multi_choice_row(attr, spec.options, value, on_attr_change)
        property_kind.NUMBER, property_kind.DIMENSION -> number_row(node.uid, attr, value, spec, on_attr_change, focused)
        property_kind.SIZE -> size_row(node.uid, attr, value, on_attr_change, focused)
        property_kind.COLOR -> color_row(node.uid, attr, value, on_attr_change, focused)
        property_kind.IMAGE -> image_row(attr, value, project_dir, on_attr_change, focused)
        property_kind.MULTILINE_TEXT -> text_row(attr, value, max_lines = 3, on_attr_change, focused)
        property_kind.TEXT -> text_row(attr, value, max_lines = 1, on_attr_change, focused)
    }
}

@Composable
private fun text_row(
    attr: String,
    value: String,
    max_lines: Int,
    on_attr_change: (String, String) -> Unit,
    focused: focused_field_tracker
) {
    panel_row(label = ATTR_CN[attr] ?: attr, value = value, on_clear = { on_attr_change(attr, "") }) {
        compact_field(
            value = value,
            on_value_change = { on_attr_change(attr, it) },
            hint = "未设置",
            max_lines = max_lines,
            modifier = Modifier.weight(1f),
            tracker = focused
        )
    }
}

@Composable
private fun switch_row(attr: String, value: String, on_attr_change: (String, String) -> Unit) {
    val checked = value.equals("true", ignoreCase = true) || value == "1"
    panel_row(label = ATTR_CN[attr] ?: attr, value = value, on_clear = { on_attr_change(attr, "") }) {
        Spacer(Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = { on_attr_change(attr, it.toString()) },
            modifier = Modifier.padding(end = 2.dp)
        )
    }
}

/** 单选：点选项选中，再点一次选中的选项 = 恢复成没设置。 */
@Composable
private fun choice_row(attr: String, options: List<String>, value: String, on_attr_change: (String, String) -> Unit) {
    panel_row(label = ATTR_CN[attr] ?: attr, value = value, on_clear = { on_attr_change(attr, "") }) {
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { option ->
                choice_chip(
                    text = option_label(attr, option),
                    selected = value == option,
                    on_click = { on_attr_change(attr, if (value == option) "" else option) }
                )
            }
        }
    }
}

/** 多选（对齐方式之类）：可以组合，用竖线拼起来存。 */
@Composable
private fun multi_choice_row(attr: String, options: List<String>, value: String, on_attr_change: (String, String) -> Unit) {
    val picked = value.split("|", ",", " ").filter { it.isNotBlank() }
    panel_row(label = ATTR_CN[attr] ?: attr, value = value, on_clear = { on_attr_change(attr, "") }) {
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { option ->
                choice_chip(
                    text = option_label(attr, option),
                    selected = option in picked,
                    on_click = {
                        val next = if (option in picked) picked - option else picked + option
                        on_attr_change(attr, options.filter { it in next }.joinToString("|"))
                    }
                )
            }
        }
    }
}

/**
 * 数值 / 尺寸：步进键加一个可以直接打字的数字框。尺寸只显示和输入数字，单位自动带上。
 * 不放滑杆：每条属性多占一倍高度，面板里一屏只能看三四项。
 *
 * 输入框里是用户正在敲的原文，模型里只存合法值：敲到「16.」的时候模型里是 16dp，
 * 但输入框仍然显示「16.」，这样才能接着敲出 16.5。焦点离开后输入框回到模型里的值。
 */
@Composable
private fun number_row(
    node_uid: Int,
    attr: String,
    value: String,
    spec: property_spec,
    on_attr_change: (String, String) -> Unit,
    focused: focused_field_tracker
) {
    val colors = app_theme_provider.colors
    val is_dimension = spec.kind == property_kind.DIMENSION
    val shown = if (is_dimension) dimension_number(value) else filter_numeric_input(value)
    val unit = if (is_dimension) spec.unit else ""
    val text_state = remember_numeric_input(node_uid, attr, shown)

    // 连发时上一步刚写进去的值可能还没送回来（重组没跟上），先记在这儿当起点，免得连点两下只走一步
    var pending_number by remember(node_uid, attr) { mutableStateOf<String?>(null) }
    LaunchedEffect(value) { pending_number = null }
    val step_size = if (is_dimension) dimension_step(attr) else spec.step

    Column(Modifier.fillMaxWidth()) {
        panel_row(label = ATTR_CN[attr] ?: attr, value = value, on_clear = { on_attr_change(attr, "") }) {
            step_button(Icons.Default.Remove, "减小", enabled = true, on_step = {
                val next = stepped_number(pending_number ?: value, spec, -step_size)
                pending_number = next
                on_attr_change(attr, next + unit)
            })
            compact_field(
                value = text_state.value,
                on_value_change = { raw ->
                    val number = filter_numeric_input(raw)
                    text_state.value = number
                    val parsed = number.toFloatOrNull()
                    when {
                        // 全删了 = 清掉这个属性（恢复默认）；不是一个数字的输入（只有一个点）不写回
                        number.isEmpty() -> on_attr_change(attr, "")
                        parsed != null -> on_attr_change(attr, format_number(parsed) + unit)
                    }
                },
                on_focus_changed = { text_state.focused = it },
                tracker = focused,
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp),
                text_align = TextAlign.Center,
                keyboard_type = KeyboardType.Decimal,
                hint = if (is_dimension) "默认" else "0"
            )
            if (is_dimension) {
                Text(text = unit, fontSize = 10.sp, color = colors.dialog_hint, modifier = Modifier.padding(end = 2.dp))
            }
            step_button(Icons.Default.Add, "增大", enabled = true, on_step = {
                val next = stepped_number(pending_number ?: value, spec, step_size)
                pending_number = next
                on_attr_change(attr, next + unit)
            })
        }
    }
}

/** 数字输入框的状态：输入框里的原文，以及它现在有没有焦点。 */
private class numeric_input_state(initial: String) {
    var value by mutableStateOf(initial)
    var focused by mutableStateOf(false)
}

@Composable
private fun remember_numeric_input(key_a: Any?, key_b: Any?, shown: String): numeric_input_state {
    val state = remember(key_a, key_b) { numeric_input_state(shown) }
    // 焦点不在这个框上时，输入框跟着模型走：撤销、滑杆、步进键改的值、刚敲完的数都要显示出来
    LaunchedEffect(shown, state.focused) { if (!state.focused) state.value = shown }
    return state
}

/** 宽度 / 高度：自适应、填满两个常用值一键选，也可以直接填具体尺寸。 */
@Composable
private fun size_row(node_uid: Int, attr: String, value: String, on_attr_change: (String, String) -> Unit, focused: focused_field_tracker) {
    val is_preset = value in SIZE_OPTIONS
    val text_state = remember_numeric_input(node_uid, attr, if (is_preset) "" else dimension_number(value))

    panel_row(label = ATTR_CN[attr] ?: attr, value = value, on_clear = { on_attr_change(attr, "") }) {
        SIZE_OPTIONS.forEach { option ->
            choice_chip(
                text = option_label(attr, option),
                selected = value == option,
                on_click = { on_attr_change(attr, option) }
            )
        }
        compact_field(
            value = text_state.value,
            on_value_change = { raw ->
                val number = filter_numeric_input(raw)
                text_state.value = number
                val parsed = number.toFloatOrNull()
                when {
                    // 把自定义尺寸删空 = 回到自适应，不留一个空的宽度
                    number.isEmpty() -> on_attr_change(attr, "wrap_content")
                    parsed != null -> on_attr_change(attr, format_number(parsed) + "dp")
                }
            },
            on_focus_changed = { text_state.focused = it },
            tracker = focused,
            hint = "尺寸",
            text_align = TextAlign.Center,
            keyboard_type = KeyboardType.Decimal,
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
        )
    }
}

@Composable
private fun color_row(node_uid: Int, attr: String, value: String, on_attr_change: (String, String) -> Unit, focused: focused_field_tracker) {
    val colors = app_theme_provider.colors
    var presets_open by remember(node_uid, attr) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        panel_row(label = ATTR_CN[attr] ?: attr, value = value, on_clear = { on_attr_change(attr, "") }) {
            // 色块：点一下展开 / 收起色板
            val swatch_interaction = remember { MutableInteractionSource() }
            val swatch_pressed by swatch_interaction.collectIsPressedAsState()
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        when {
                            value.isNotBlank() -> parse_preview_color(value, colors.danger)
                            swatch_pressed -> colors.dialog_icon.copy(alpha = 0.2f)
                            else -> colors.dialog_input_bg
                        }
                    )
                    .border(1.dp, if (presets_open) colors.dialog_icon else colors.editor_divider, RoundedCornerShape(6.dp))
                    .clickable(interactionSource = swatch_interaction, indication = null) { presets_open = !presets_open },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = if (presets_open) "收起色板" else "展开色板",
                    tint = if (value.isBlank() || swatch_pressed) colors.dialog_hint else Color.Transparent,
                    modifier = Modifier.size(16.dp)
                )
            }
            compact_field(
                value = value,
                on_value_change = { on_attr_change(attr, it.trim()) },
                hint = "未设置",
                mono = true,
                modifier = Modifier.weight(1f),
                tracker = focused
            )
        }
        if (presets_open) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 68.dp, end = 34.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DESIGN_COLOR_PRESETS.forEach { preset ->
                    val selected = value.equals(preset, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(parse_preview_color(preset, colors.dialog_icon))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) colors.dialog_icon else colors.dialog_input_border,
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                on_attr_change(attr, preset)
                                presets_open = false
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun image_row(attr: String, value: String, project_dir: File, on_attr_change: (String, String) -> Unit, focused: focused_field_tracker) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            copy_selected_image(context, uri, project_dir)?.let { on_attr_change(attr, it) }
        }
    }
    panel_row(label = ATTR_CN[attr] ?: attr, value = value, on_clear = { on_attr_change(attr, "") }) {
        compact_field(
            value = value,
            on_value_change = { on_attr_change(attr, it.trim()) },
            hint = "images/xxx.png",
            mono = true,
            modifier = Modifier.weight(1f),
            tracker = focused
        )
        choice_chip(text = "选图", selected = false, on_click = { launcher.launch("image/*") })
    }
}

/* ---------- 事件 ---------- */

@Composable
private fun event_section(node: d_node, on_open_event: (String, String) -> Unit) {
    val colors = app_theme_provider.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (node.id.isBlank()) {
            Text(
                text = "先在上面给它起一个 ID，才能把事件和代码对上",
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
                        fontSize = 12.sp,
                        color = colors.dialog_icon,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }
}
