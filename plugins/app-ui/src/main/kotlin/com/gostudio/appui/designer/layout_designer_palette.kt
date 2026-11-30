package com.gostudio.appui.designer

import android.graphics.RectF
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.gostudio.appui.designer_colors

internal val DESIGNER_PALETTE_WIDTH = 96.dp

internal val PALETTE_WIDGET_ORDER = listOf(
    "TextView", "EditText", "Button", "ImageView", "ImageButton", "CheckBox", "Switch", "RadioButton",
    "ToggleButton", "Chip", "FloatingActionButton", "AutoCompleteTextView", "SeekBar", "ProgressBar",
    "RatingBar", "Spinner", "ListView", "GridView", "NumberPicker", "DatePicker", "TimePicker",
    "CalendarView", "VideoView", "WebView", "Chronometer", "TextClock", "MaterialDivider", "View", "Space",
    "StatusBarSpacer", "NavigationBarSpacer"
)
internal val PALETTE_LAYOUT_ORDER = listOf(
    "LinearLayout", "FrameLayout", "RelativeLayout", "CardView", "ScrollView", "GridLayout", "Toolbar",
    "DrawerLayout", "TextInputLayout", "ChipGroup", "HorizontalScrollView", "NestedScrollView",
    "RadioGroup", "TableLayout", "TableRow", "ViewFlipper"
)

internal val LAYOUT_HINTS = mapOf(
    "LinearLayout" to "竖排或横排",
    "FrameLayout" to "叠放定位",
    "RelativeLayout" to "贴边定位",
    "GridLayout" to "行列网格",
    "ScrollView" to "上下滚动",
    "HorizontalScrollView" to "左右滚动",
    "NestedScrollView" to "嵌套滚动",
    "RadioGroup" to "一组单选",
    "TableLayout" to "按行排列",
    "TableRow" to "表格一行",
    "ViewFlipper" to "逐页切换",
    "CardView" to "圆角卡片",
    "ChipGroup" to "一排标签",
    "TextInputLayout" to "浮动标签框",
    "Toolbar" to "标题栏",
    "DrawerLayout" to "侧滑抽屉"
)

internal fun designer_tag_icon_name(tag: String): String = when (tag) {
    "TextView" -> "Notes"
    "EditText" -> "TextFields"
    "AutoCompleteTextView" -> "Input"
    "Button" -> "Crop169"
    "ImageView" -> "Image"
    "ImageButton" -> "ImageSearch"
    "CheckBox" -> "CheckBox"
    "RadioButton" -> "RadioButtonChecked"
    "Switch" -> "ToggleOn"
    "ToggleButton" -> "Adjust"
    "ProgressBar" -> "DonutLarge"
    "SeekBar" -> "LinearScale"
    "RatingBar" -> "StarHalf"
    "Spinner" -> "ArrowDropDownCircle"
    "ListView" -> "ViewList"
    "GridView" -> "GridView"
    "NumberPicker" -> "Exposure"
    "DatePicker" -> "Event"
    "TimePicker" -> "Schedule"
    "CalendarView" -> "CalendarToday"
    "Chronometer" -> "Timer"
    "TextClock" -> "AccessTime"
    "VideoView" -> "Movie"
    "WebView" -> "Public"
    "View" -> "CropSquare"
    "Space" -> "SpaceBar"
    "StatusBarSpacer" -> "VerticalAlignTop"
    "NavigationBarSpacer" -> "VerticalAlignBottom"
    "LinearLayout" -> "ViewAgenda"
    "FrameLayout" -> "CropDin"
    "RelativeLayout" -> "AspectRatio"
    "GridLayout" -> "Apps"
    "ScrollView" -> "SwapVert"
    "HorizontalScrollView" -> "SwapHoriz"
    "NestedScrollView" -> "UnfoldMore"
    "RadioGroup" -> "ViewStream"
    "TableLayout" -> "TableChart"
    "TableRow" -> "TableRows"
    "ViewFlipper" -> "FlipToFront"
    "Chip" -> "Label"
    "FloatingActionButton" -> "AddCircle"
    "MaterialDivider" -> "HorizontalRule"
    "CardView" -> "CreditCard"
    "ChipGroup" -> "Bookmarks"
    "TextInputLayout" -> "ShortText"
    "Toolbar" -> "Menu"
    "DrawerLayout" -> "VerticalSplit"
    else -> "CropSquare"
}

@Composable
internal fun designer_tag_icon(tag: String): ImageVector = designer_icon(designer_tag_icon_name(tag))

internal class drag_session(
    val title: String,
    val tag: String? = null,
    val moving_uid: Int? = null,
    val ignored: Set<Int> = emptySet()
) {
    var position by mutableStateOf(Offset.Zero)
    var plan by mutableStateOf<drop_plan?>(null)
    var entered_preview = false

    var carried: carried_item? = null

    var outline: RectF? = null

    var snapped: Boolean = false
}

@Composable
internal fun designer_palette(
    tab: Int,
    query: String,
    on_query_change: (String) -> Unit,
    on_tab_change: (Int) -> Unit,
    on_tap: (String) -> Unit,
    on_drag_start: (String, Offset) -> Unit,
    on_drag_move: (Offset) -> Unit,
    on_drag_end: (cancelled: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = designer_colors()
    val searching = query.isNotBlank()
    val shown = remember(tab, query) {
        if (!searching) {
            if (tab == 0) PALETTE_WIDGET_ORDER else PALETTE_LAYOUT_ORDER
        } else {
            (PALETTE_WIDGET_ORDER + PALETTE_LAYOUT_ORDER)
                .filter { palette_matches(it, query) }

                .sortedBy { palette_rank(it, query) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(DESIGNER_PALETTE_WIDTH)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.editor_button_bg),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("组件", "布局").forEachIndexed { index, label ->
                val selected = index == tab && !searching
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) colors.card_bg else Color.Transparent)
                        .clickable {
                            on_query_change("")
                            on_tab_change(index)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) colors.editor_text else colors.editor_hint
                    )
                }
            }
        }

        palette_search(query, on_query_change)

        Text(
            text = if (searching) "搜到 ${shown.size} 个" else "点按添加 · 长按拖动",
            fontSize = 9.sp,
            lineHeight = 12.sp,
            color = colors.editor_hint,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )

        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (shown.isEmpty()) {
                item(key = "nothing") {
                    Text(
                        text = "没有这样的组件\n换个说法试试",
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        color = colors.editor_hint,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }
            }
            items(shown, key = { it }) { tag ->

                val hint = when {
                    searching -> tag
                    tab == 0 -> null
                    else -> LAYOUT_HINTS[tag]
                }
                palette_item(tag, hint, on_tap, on_drag_start, on_drag_move, on_drag_end)
            }
        }
    }
}

@Composable
private fun palette_search(query: String, on_query_change: (String) -> Unit) {
    val colors = designer_colors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.editor_button_bg)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = designer_icon("Search"),
            contentDescription = "搜索组件",
            tint = colors.editor_hint,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(4.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(text = "搜索", fontSize = 10.sp, color = colors.editor_hint)
            }
            BasicTextField(
                value = query,
                onValueChange = on_query_change,
                singleLine = true,
                textStyle = TextStyle(fontSize = 11.sp, color = colors.editor_text),
                cursorBrush = SolidColor(colors.editor_icon),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .clickable { on_query_change("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = designer_icon("Close"),
                    contentDescription = "清空搜索",
                    tint = colors.editor_hint,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
private fun palette_item(
    tag: String,
    hint: String?,
    on_tap: (String) -> Unit,
    on_drag_start: (String, Offset) -> Unit,
    on_drag_move: (Offset) -> Unit,
    on_drag_end: (cancelled: Boolean) -> Unit
) {
    val colors = designer_colors()
    val host_view = LocalView.current

    var origin by remember { mutableStateOf(Offset.Zero) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (hint == null) 38.dp else 50.dp)
            .onGloballyPositioned { origin = it.positionInRoot() }
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed) colors.editor_sidebar_selected_bg else Color.Transparent)
            .pointerInput(tag) {
                detectDragGesturesAfterLongPress(
                    { offset ->
                        host_view.designer_haptic(HapticFeedbackConstants.LONG_PRESS)
                        on_drag_start(tag, origin + offset)
                    },
                    { on_drag_end(false) },
                    { on_drag_end(true) },
                    { change, _ ->
                        change.consume()
                        on_drag_move(origin + change.position)
                    }
                )
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = { on_tap(tag) }
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = designer_tag_icon(tag),
            contentDescription = null,
            tint = colors.editor_toolbar_icon,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = tag_cn(tag),
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = colors.editor_text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (hint != null) {
                Text(
                    text = hint,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    color = colors.editor_hint,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun designer_drag_ghost(
    drag: drag_session,
    hint: String?,
    page_width: Dp,
    modifier: Modifier = Modifier
) {
    val colors = designer_colors()
    val density = LocalDensity.current
    val shift = with(density) { 12.dp.roundToPx() }
    val lift = with(density) { 48.dp.roundToPx() }

    val above_outline = with(density) { 60.dp.roundToPx() }
    val page_px = with(density) { page_width.toPx() }

    var chips_width by remember { mutableIntStateOf(0) }
    val flip = if (chips_width > 0) {
        drag.position.x + shift + chips_width > page_px
    } else {
        drag.position.x * 2f > page_px
    }

    Box(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(if (flip) Alignment.TopEnd else Alignment.TopStart)
                .onSizeChanged { chips_width = it.width }
                .offset {
                    val position = drag.position

                    val left = if (flip) max(position.x - shift - chips_width, 0f) else position.x + shift

                    val outline = drag.outline
                    val top = if (outline != null && outline.top >= above_outline) {
                        min(position.y - lift, outline.top - above_outline)
                    } else {
                        position.y - lift
                    }

                    val shift_x = if (flip) left + chips_width - page_px else left
                    IntOffset(shift_x.roundToInt(), top.roundToInt())
                },
            horizontalAlignment = if (flip) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = drag.title,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.card_bg,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.editor_icon)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
            if (hint != null) {
                Text(
                    text = hint,
                    fontSize = 11.sp,
                    color = colors.card_bg,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.editor_text.copy(alpha = 0.88f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
