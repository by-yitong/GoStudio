package com.jmwl.gostudio.designer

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDropDownCircle
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Crop169
import androidx.compose.material.icons.filled.CropDin
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Input
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShortText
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
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.ViewStream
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
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 左侧组件栏的宽度：留足给预览，同时放得下图标加中文名。 */
internal val DESIGNER_PALETTE_WIDTH = 96.dp

/** 组件栏里的排列顺序：常用的在前。 */
internal val PALETTE_WIDGET_ORDER = listOf(
    "TextView", "EditText", "Button", "ImageView", "ImageButton", "CheckBox", "Switch", "RadioButton",
    "ToggleButton", "Chip", "FloatingActionButton", "AutoCompleteTextView", "SeekBar", "ProgressBar",
    "RatingBar", "Spinner", "ListView", "GridView", "NumberPicker", "DatePicker", "TimePicker",
    "CalendarView", "VideoView", "WebView", "Chronometer", "TextClock", "MaterialDivider", "View", "Space"
)
internal val PALETTE_LAYOUT_ORDER = listOf(
    "LinearLayout", "FrameLayout", "RelativeLayout", "CardView", "ScrollView", "GridLayout", "Toolbar",
    "DrawerLayout", "TextInputLayout", "ChipGroup", "HorizontalScrollView", "NestedScrollView",
    "RadioGroup", "TableLayout", "TableRow", "ViewFlipper"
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
    "ViewFlipper" to "逐页切换",
    "CardView" to "圆角卡片",
    "ChipGroup" to "一排标签",
    "TextInputLayout" to "浮动标签框",
    "Toolbar" to "标题栏",
    "DrawerLayout" to "侧滑抽屉"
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
    "Chip" -> Icons.Default.Label
    "FloatingActionButton" -> Icons.Default.AddCircle
    "MaterialDivider" -> Icons.Default.HorizontalRule
    "CardView" -> Icons.Default.CreditCard
    "ChipGroup" -> Icons.Default.Bookmarks
    "TextInputLayout" -> Icons.Default.ShortText
    "Toolbar" -> Icons.Default.Menu
    "DrawerLayout" -> Icons.Default.VerticalSplit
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

    /** 正拖着的东西多大、手指捏在它哪儿（虚拟屏幕像素）。帧 / 相对布局按落点定位要用；量不出来时为 null。 */
    var carried: carried_item? = null

    /** 松手后组件会占的那块地方（页面坐标）。不在帧 / 相对布局上、或者还没拖到能放的地方时为 null。 */
    var outline: RectF? = null

    /** 现在是不是吸在中线或边缘上。从没吸住变成吸住的那一下震一下，手指不用看也知道对齐了。 */
    var snapped: Boolean = false
}

/**
 * 左侧组件栏：上面「组件 / 布局」两个页签和一个搜索框，下面是清单。
 * 点一下 = 直接加到当前选中的容器里；长按拖动 = 拖到预览里指定位置再放。
 * 搜索框里有字的时候不分页签，组件和布局一起搜（类名、中文名、拼音都行），每一项顺带标出类名。
 * 拖动过程中组件栏只负责报告手指位置，落点由外层算。
 *
 * @param query 搜索框里的字。由外层存着：点一下组件、收起键盘之后搜索结果还在
 */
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
    val colors = app_theme_provider.colors
    val searching = query.isNotBlank()
    val shown = remember(tab, query) {
        if (!searching) {
            if (tab == 0) PALETTE_WIDGET_ORDER else PALETTE_LAYOUT_ORDER
        } else {
            (PALETTE_WIDGET_ORDER + PALETTE_LAYOUT_ORDER)
                .filter { palette_matches(it, query) }
                // 最对得上的排前面：搜 anniu 时按钮在第一个，而不是混在一堆拼音里带 an 的中间
                .sortedBy { palette_rank(it, query) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(DESIGNER_PALETTE_WIDTH)
    ) {
        // 页签：两个等宽的格，选中的一格浮起来。点页签同时清掉搜索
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
                        .clip(RoundedCornerShape(6.dp))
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

        // 用法提示紧挨着搜索框，清单一直排到底；搜索时这一行改成搜到几个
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
                // 搜索结果里每一项都带上类名：搜的是拼音或者类名时，一眼看得出对不对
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

/**
 * 组件栏顶上的搜索框。组件栏只有 96dp 宽，字只能小一号。
 * 拼音还没上屏的那几个字母也拿去搜（搜的是拼音表），不用先选字。
 */
@Composable
private fun palette_search(query: String, on_query_change: (String) -> Unit) {
    val colors = app_theme_provider.colors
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
            imageVector = Icons.Default.Search,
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
                    imageVector = Icons.Default.Close,
                    contentDescription = "清空搜索",
                    tint = colors.editor_hint,
                    modifier = Modifier.size(13.dp)
                )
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
    val host_view = LocalView.current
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

/**
 * 拖动时跟在手指旁边的浮牌：组件名，以及松手后会放到哪。从组件栏拖新组件、拖动已有的组件共用。
 * 画在页面最上层，不受组件栏和预览的裁剪影响；贴着手指放会被手指自己挡住，所以浮在手指上方。
 *
 * 默认在手指右上方。右边放不下（手指偏右，或者提示文字长）时换到左上方，牌子不会被屏幕右边切掉。
 * 帧 / 相对布局里组件落位的框已经画出来时（[drag_session.outline]），牌子整个提到那个框的上面，不压住它。
 *
 * @param page_width 整个页面有多宽：用来判断该浮在手指的哪一侧
 */
@Composable
internal fun designer_drag_ghost(
    drag: drag_session,
    hint: String?,
    page_width: Dp,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    val density = LocalDensity.current
    val shift = with(density) { 12.dp.roundToPx() }
    val lift = with(density) { 48.dp.roundToPx() }
    // 名字、提示两块牌子连同中间的空当一共这么高：提到落位的框上面时要让出这么多
    val above_outline = with(density) { 60.dp.roundToPx() }
    val page_px = with(density) { page_width.toPx() }
    // 牌子实际多宽。量过之后按「右边还放不放得下」决定浮在手指的哪一侧，没量之前先按左右各半算
    var chips_width by remember { mutableIntStateOf(0) }
    val flip = if (chips_width > 0) {
        drag.position.x + shift + chips_width > page_px
    } else {
        drag.position.x * 2f > page_px
    }

    // 外面这层只管把牌子对齐到页面的左边或右边，不接收触摸
    Box(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(if (flip) Alignment.TopEnd else Alignment.TopStart)
                .onSizeChanged { chips_width = it.width }
                .offset {
                    val position = drag.position
                    // 浮在左上方时右边贴着手指的左边；牌子比手指左边的空当还长就顶着页面左边放
                    val left = if (flip) max(position.x - shift - chips_width, 0f) else position.x + shift
                    // 牌子的底边让到落位的框上面；框快顶到页面上边了就让不开，照旧浮在手指上方
                    val outline = drag.outline
                    val top = if (outline != null && outline.top >= above_outline) {
                        min(position.y - lift, outline.top - above_outline)
                    } else {
                        position.y - lift
                    }
                    // 靠右对齐之后再往左挪：右边缘落在 left + 牌子宽度的地方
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
