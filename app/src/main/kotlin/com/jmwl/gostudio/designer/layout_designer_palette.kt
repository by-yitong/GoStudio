package com.jmwl.gostudio.designer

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDropDownCircle
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Crop169
import androidx.compose.material.icons.filled.CropDin
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Input
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.StarHalf
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlin.math.roundToInt

/** 左侧组件栏的宽度：留足给预览，同时放得下图标加中文名。 */
internal val DESIGNER_PALETTE_WIDTH = 96.dp

/** 组件栏里的排列顺序：常用的在前。 */
internal val PALETTE_WIDGET_ORDER = listOf(
    "TextView", "EditText", "Button", "ImageView", "CheckBox", "Switch", "RadioButton", "ToggleButton",
    "ImageButton", "AutoCompleteTextView", "SeekBar", "ProgressBar", "RatingBar", "Spinner", "ListView",
    "GridView", "NumberPicker", "DatePicker", "TimePicker", "CalendarView", "VideoView", "WebView",
    "Chronometer", "TextClock", "View", "Space"
)
internal val PALETTE_LAYOUT_ORDER = listOf(
    "LinearLayout", "FrameLayout", "RelativeLayout", "GridLayout", "ScrollView", "HorizontalScrollView",
    "NestedScrollView", "RadioGroup", "TableLayout", "TableRow", "ViewFlipper"
)

/**
 * 「布局」页签里每种布局的一句话说明。布局只有十来种，光列名字排不满一列、底下空出一大块；
 * 每项带上说明正好补上，也顺便告诉用户该拿哪种布局做什么。组件栏只有 96dp 宽，说明控制在五个字以内。
 */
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
    "ViewFlipper" to "逐页切换"
)

/** 每种组件在组件栏里的图标。 */
internal fun designer_tag_icon(tag: String): ImageVector = when (tag) {
    "TextView" -> Icons.Default.Notes
    "EditText" -> Icons.Default.TextFields
    "AutoCompleteTextView" -> Icons.Default.Input
    "Button" -> Icons.Default.Crop169
    "ImageView" -> Icons.Default.Image
    "ImageButton" -> Icons.Default.ImageSearch
    "CheckBox" -> Icons.Default.CheckBox
    "RadioButton" -> Icons.Default.RadioButtonChecked
    "Switch" -> Icons.Default.ToggleOn
    "ToggleButton" -> Icons.Default.Adjust
    "ProgressBar" -> Icons.Default.DonutLarge
    "SeekBar" -> Icons.Default.LinearScale
    "RatingBar" -> Icons.Default.StarHalf
    "Spinner" -> Icons.Default.ArrowDropDownCircle
    "ListView" -> Icons.Default.ViewList
    "GridView" -> Icons.Default.GridView
    "NumberPicker" -> Icons.Default.Exposure
    "DatePicker" -> Icons.Default.Event
    "TimePicker" -> Icons.Default.Schedule
    "CalendarView" -> Icons.Default.CalendarToday
    "Chronometer" -> Icons.Default.Timer
    "TextClock" -> Icons.Default.AccessTime
    "VideoView" -> Icons.Default.Movie
    "WebView" -> Icons.Default.Public
    "View" -> Icons.Default.CropSquare
    "Space" -> Icons.Default.SpaceBar
    "LinearLayout" -> Icons.Default.ViewAgenda
    "FrameLayout" -> Icons.Default.CropDin
    "RelativeLayout" -> Icons.Default.AspectRatio
    "GridLayout" -> Icons.Default.Apps
    "ScrollView" -> Icons.Default.SwapVert
    "HorizontalScrollView" -> Icons.Default.SwapHoriz
    "NestedScrollView" -> Icons.Default.UnfoldMore
    "RadioGroup" -> Icons.Default.ViewStream
    "TableLayout" -> Icons.Default.TableChart
    "TableRow" -> Icons.Default.TableRows
    "ViewFlipper" -> Icons.Default.FlipToFront
    else -> Icons.Default.CropSquare
}

/**
 * 一次正在进行的拖动：从组件栏拖一个新组件，或者把预览里已有的组件（[moving_uid]）拖到别处。
 *
 * [title] 是浮牌上显示的名字，[tag] 是要添加的新组件的类型（拖已有组件时为 null），
 * [position] 是手指在整个页面里的坐标（px），
 * [plan] 是手指下面那个位置对应的放置点。两者都是快照状态，拖动浮牌和预览里的提示跟着它们走。
 *
 * @property ignored 拖动已有组件时不参与命中的节点（它自己和它里面的全部节点）
 * @property entered_preview 手指进过预览区。一直在预览外面就松手不算放失败，不用提示。
 */
internal class drag_session(
    val title: String,
    val tag: String? = null,
    val moving_uid: Int? = null,
    val ignored: Set<Int> = emptySet()
) {
    var position by mutableStateOf(Offset.Zero)
    var plan by mutableStateOf<drop_plan?>(null)
    var entered_preview = false
}

/**
 * 左侧组件栏：上面「组件 / 布局」两个页签，下面是该类的清单，最底下是一个小开关。
 * 点一下 = 直接加到当前选中的容器里；长按拖动 = 拖到预览里指定位置再放。
 * 拖动过程中组件栏只负责报告手指位置，落点由外层算。
 */
@Composable
internal fun designer_palette(
    tab: Int,
    on_tab_change: (Int) -> Unit,
    on_tap: (String) -> Unit,
    on_drag_start: (String, Offset) -> Unit,
    on_drag_move: (Offset) -> Unit,
    on_drag_end: (cancelled: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    val tags = if (tab == 0) PALETTE_WIDGET_ORDER else PALETTE_LAYOUT_ORDER

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(DESIGNER_PALETTE_WIDTH)
    ) {
        // 页签：两个等宽的格，选中的一格浮起来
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
                val selected = index == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(2.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (selected) colors.card_bg else Color.Transparent)
                        .clickable { on_tab_change(index) },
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

        // 用法提示紧挨着页签，清单一直排到底
        Text(
            text = "点按添加\n长按拖动放置",
            fontSize = 9.sp,
            lineHeight = 12.sp,
            color = colors.editor_hint,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(tags, key = { it }) { tag ->
                palette_item(tag, if (tab == 0) null else LAYOUT_HINTS[tag], on_tap, on_drag_start, on_drag_move, on_drag_end)
            }
        }

    }
}

/**
 * 组件栏里的一项。[hint] 不为空时是两行（名字加一句说明），更高一些；否则只有一行名字。
 */
@Composable
private fun palette_item(
    tag: String,
    hint: String?,
    on_tap: (String) -> Unit,
    on_drag_start: (String, Offset) -> Unit,
    on_drag_move: (Offset) -> Unit,
    on_drag_end: (cancelled: Boolean) -> Unit
) {
    val colors = app_theme_provider.colors
    val haptic = LocalHapticFeedback.current
    // 手势回调给的是这一项内部的坐标，加上它在页面里的位置才是页面坐标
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
                // onDragStart / onDragEnd / onDragCancel / onDrag
                detectDragGesturesAfterLongPress(
                    { offset ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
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

/**
 * 拖动时跟在手指右上方的浮牌：组件名，以及松手后会放到哪。从组件栏拖新组件、拖动已有的组件共用。
 * 画在页面最上层，不受组件栏和预览的裁剪影响；贴着手指放会被手指自己挡住。
 */
@Composable
internal fun designer_drag_ghost(drag: drag_session, hint: String?, modifier: Modifier = Modifier) {
    val colors = app_theme_provider.colors
    val shift = with(LocalDensity.current) { 12.dp.roundToPx() }
    val lift = with(LocalDensity.current) { 48.dp.roundToPx() }

    Column(
        modifier = modifier.offset {
            IntOffset(
                (drag.position.x + shift).roundToInt(),
                (drag.position.y - lift).roundToInt()
            )
        },
        horizontalAlignment = Alignment.Start,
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
