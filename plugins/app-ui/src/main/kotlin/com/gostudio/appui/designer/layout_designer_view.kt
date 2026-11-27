package com.gostudio.appui.designer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.FrameLayout
import com.gostudio.appui.appui_icon
import com.gostudio.appui.designer_colors
import com.gostudio.appui.runtime.runtime_layout_loader
import com.gostudio.appui.runtime.strip_xml_comments
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import java.io.File
import kotlin.math.roundToInt

data class designer_result(
    val layout_file: String,
    val component_id: String? = null,
    val event_type: String? = null,
    val component_tag: String? = null
)

const val DEFAULT_LAYOUT = """<LinearLayout orientation="vertical" gravity="center" padding="24dp">

    <TextView id="tv" text="你好" textSize="24sp"/>
    <Button id="btn" text="点我" layout_marginTop="16dp"/>

</LinearLayout>"""

internal class d_node(
    val tag: String,
    val attrs: MutableMap<String, String> = mutableMapOf(),
    val children: MutableList<d_node> = mutableListOf(),
    var parent: d_node? = null
) {
    val id get() = attrs["id"] ?: ""
    val is_container get() = tag in CONTAINERS
    fun deep_copy(): d_node {
        val copy = d_node(tag, attrs.toMutableMap())
        children.forEach { copy.children.add(it.deep_copy().also { c -> c.parent = copy }) }
        return copy
    }
}

private val CONTAINERS = setOf(
    "LinearLayout", "FrameLayout", "RelativeLayout", "ScrollView", "HorizontalScrollView",
    "NestedScrollView", "GridLayout", "TableLayout", "TableRow", "RadioGroup", "ViewFlipper"
)
internal val WIDGET_TAGS = listOf(
    "TextView", "EditText", "AutoCompleteTextView", "Button", "ImageView", "ImageButton",
    "CheckBox", "RadioButton", "Switch", "ToggleButton", "ProgressBar", "SeekBar",
    "RatingBar", "Spinner", "ListView", "GridView", "DatePicker", "TimePicker",
    "CalendarView", "NumberPicker", "Chronometer", "TextClock", "VideoView",
    "WebView", "View", "Space"
)
internal val LAYOUT_TAGS = listOf(
    "LinearLayout", "FrameLayout", "RelativeLayout", "GridLayout", "TableLayout",
    "TableRow", "RadioGroup", "ScrollView", "HorizontalScrollView",
    "NestedScrollView", "ViewFlipper"
)
private val TAG_CN = mapOf(
    "LinearLayout" to "线性布局", "FrameLayout" to "帧布局", "RelativeLayout" to "相对布局",
    "GridLayout" to "网格布局", "TableLayout" to "表格布局", "TableRow" to "表格行",
    "RadioGroup" to "单选组", "ScrollView" to "滚动视图", "HorizontalScrollView" to "横向滚动",
    "NestedScrollView" to "嵌套滚动", "ViewFlipper" to "翻页布局",
    "TextView" to "文本", "EditText" to "输入框", "AutoCompleteTextView" to "自动补全输入框",
    "Button" to "按钮", "ImageView" to "图片", "ImageButton" to "图片按钮",
    "CheckBox" to "复选框", "RadioButton" to "单选框", "Switch" to "开关",
    "ToggleButton" to "开关按钮", "ProgressBar" to "进度条", "SeekBar" to "拖动条",
    "RatingBar" to "评分条", "Spinner" to "下拉框", "ListView" to "列表",
    "GridView" to "网格列表", "DatePicker" to "日期选择器", "TimePicker" to "时间选择器",
    "CalendarView" to "日历", "NumberPicker" to "数字选择器", "Chronometer" to "计时器",
    "TextClock" to "文本时钟", "VideoView" to "视频", "WebView" to "网页",
    "View" to "占位视图", "Space" to "空白占位"
)
private val COMMON_ATTRS = listOf(
    "id", "layout_width", "layout_height", "layout_margin", "layout_marginTop", "layout_marginBottom",
    "layout_marginLeft", "layout_marginRight",
    "background", "visibility", "enabled", "padding"
)
private val TEXT_ATTRS = listOf("text", "hint", "textSize", "textColor", "textColorHint", "gravity", "singleLine", "maxLines")
private val LAYOUT_ONLY_ATTRS = listOf("orientation", "gravity", "columnCount", "rowCount")
private val TAG_ATTRS = mapOf(
    "ImageView" to listOf("src", "scaleType"),
    "ImageButton" to listOf("src", "scaleType"),
    "CheckBox" to listOf("checked", "text"),
    "RadioButton" to listOf("checked", "text"),
    "Switch" to listOf("checked", "text"),
    "ToggleButton" to listOf("textOn", "textOff"),
    "ProgressBar" to listOf("max", "progress"),
    "SeekBar" to listOf("max", "progress"),
    "RatingBar" to listOf("numStars", "rating", "stepSize"),
    "DatePicker" to listOf("spinnersShown", "calendarViewShown"),
    "NumberPicker" to listOf("minValue", "maxValue", "value"),
    "Chronometer" to listOf("countDown", "autoStart"),
    "TextClock" to listOf("format12Hour", "format24Hour"),
    "ViewFlipper" to listOf("autoStart", "flipInterval")
)
private val CONTAINER_EXTRA_ATTRS = mapOf(
    "LinearLayout" to listOf("orientation", "gravity"),
    "RadioGroup" to listOf("orientation", "gravity"),
    "GridLayout" to listOf("orientation", "columnCount", "rowCount")
)
private val PARENT_ATTRS = mapOf(
    "LinearLayout" to listOf("layout_weight", "layout_gravity"),
    "RadioGroup" to listOf("layout_weight", "layout_gravity"),
    "TableLayout" to listOf("layout_weight", "layout_gravity"),
    "TableRow" to listOf("layout_weight", "layout_gravity"),
    "FrameLayout" to listOf("layout_gravity"),
    "ScrollView" to listOf("layout_gravity"),
    "HorizontalScrollView" to listOf("layout_gravity"),
    "NestedScrollView" to listOf("layout_gravity"),
    "ViewFlipper" to listOf("layout_gravity"),
    "RelativeLayout" to listOf(
        "layout_centerInParent", "layout_centerHorizontal", "layout_centerVertical",
        "layout_alignParentTop", "layout_alignParentBottom", "layout_alignParentLeft", "layout_alignParentRight"
    ),
    "GridLayout" to listOf("layout_row", "layout_column", "layout_rowSpan", "layout_columnSpan")
)
internal val ATTR_CN = mapOf(
    "id" to "ID", "text" to "文本", "hint" to "提示", "textSize" to "字号",
    "textColor" to "文字颜色", "textColorHint" to "提示颜色", "background" to "背景",
    "layout_width" to "宽度", "layout_height" to "高度", "layout_margin" to "外边距",
    "layout_marginTop" to "上边距", "layout_marginBottom" to "下边距",
    "layout_marginLeft" to "左边距", "layout_marginRight" to "右边距",
    "layout_gravity" to "位置", "gravity" to "内容对齐", "orientation" to "方向",
    "padding" to "内边距", "visibility" to "可见性", "enabled" to "可用",
    "singleLine" to "单行", "maxLines" to "最大行数", "src" to "图片", "scaleType" to "缩放方式",
    "checked" to "选中", "textOn" to "开启文本", "textOff" to "关闭文本",
    "max" to "最大值", "progress" to "当前值", "numStars" to "星星数",
    "rating" to "评分", "stepSize" to "步长", "columnCount" to "列数",
    "rowCount" to "行数", "layout_weight" to "权重", "checkedButton" to "选中项",
    "layout_row" to "所在行", "layout_column" to "所在列", "layout_rowSpan" to "跨行数",
    "layout_columnSpan" to "跨列数", "layout_centerInParent" to "父容器居中",
    "layout_centerHorizontal" to "水平居中", "layout_centerVertical" to "垂直居中",
    "layout_alignParentTop" to "贴住顶部", "layout_alignParentBottom" to "贴住底部",
    "layout_alignParentLeft" to "贴住左侧", "layout_alignParentRight" to "贴住右侧",
    "spinnersShown" to "显示滚轮", "calendarViewShown" to "显示日历",
    "minValue" to "最小值", "value" to "当前值", "countDown" to "倒计时",
    "autoStart" to "自动开始", "format12Hour" to "12小时格式", "format24Hour" to "24小时格式",
    "flipInterval" to "切换间隔"
)

internal enum class property_kind { TEXT, MULTILINE_TEXT, SINGLE_CHOICE, MULTI_CHOICE, BOOLEAN, NUMBER, DIMENSION, COLOR, SIZE, IMAGE }

internal data class property_spec(
    val kind: property_kind,
    val options: List<String> = emptyList(),
    val min: Float = 0f,
    val max: Float = 100f,
    val step: Float = 1f,
    val unit: String = "dp"
)

internal val SIZE_OPTIONS = listOf("wrap_content", "match_parent")
private val GRAVITY_OPTIONS = listOf("top", "bottom", "left", "right", "center", "center_vertical", "center_horizontal")

internal fun property_spec_for(attr: String): property_spec = when (attr) {
    "orientation" -> property_spec(property_kind.SINGLE_CHOICE, listOf("vertical", "horizontal"))
    "layout_width", "layout_height" -> property_spec(property_kind.SIZE, SIZE_OPTIONS)
    "gravity", "layout_gravity" -> property_spec(property_kind.MULTI_CHOICE, GRAVITY_OPTIONS)
    "visibility" -> property_spec(property_kind.SINGLE_CHOICE, listOf("visible", "invisible", "gone"))
    "enabled", "singleLine", "checked", "spinnersShown", "calendarViewShown", "countDown",
    "autoStart", "layout_centerInParent", "layout_centerHorizontal", "layout_centerVertical",
    "layout_alignParentTop", "layout_alignParentBottom", "layout_alignParentLeft", "layout_alignParentRight"
        -> property_spec(property_kind.BOOLEAN, listOf("false", "true"))
    "maxLines" -> property_spec(property_kind.NUMBER, min = 1f, max = 30f, step = 1f)
    "numStars" -> property_spec(property_kind.NUMBER, min = 1f, max = 10f, step = 1f)
    "columnCount", "rowCount", "layout_row", "layout_column", "layout_rowSpan", "layout_columnSpan"
        -> property_spec(property_kind.NUMBER, min = 0f, max = 12f, step = 1f)
    "flipInterval" -> property_spec(property_kind.NUMBER, min = 100f, max = 10000f, step = 100f)
    "max", "progress", "minValue", "maxValue", "value" -> property_spec(property_kind.NUMBER, min = 0f, max = 1000f, step = 1f)
    "rating" -> property_spec(property_kind.NUMBER, min = 0f, max = 5f, step = 0.5f)
    "stepSize" -> property_spec(property_kind.NUMBER, min = 0.1f, max = 1f, step = 0.1f)
    "layout_weight" -> property_spec(property_kind.NUMBER, min = 0f, max = 10f, step = 0.5f)
    "padding", "layout_margin", "layout_marginTop", "layout_marginBottom", "layout_marginLeft", "layout_marginRight"
        -> property_spec(property_kind.DIMENSION, max = 128f)
    "textSize" -> property_spec(property_kind.DIMENSION, min = 8f, max = 72f, unit = "sp")
    "background", "textColor", "textColorHint" -> property_spec(property_kind.COLOR)
    "text", "hint", "textOn", "textOff" -> property_spec(property_kind.MULTILINE_TEXT)
    "src" -> property_spec(property_kind.IMAGE)
    "scaleType" -> property_spec(
        property_kind.SINGLE_CHOICE,
        listOf("fitCenter", "center", "centerCrop", "centerInside", "fitStart", "fitEnd", "fitXY")
    )
    "format12Hour", "format24Hour" -> property_spec(property_kind.TEXT)
    else -> property_spec(property_kind.TEXT)
}

internal fun property_display(attr: String, value: String): String {
    if (value.isBlank()) return "未设置"
    return when (property_spec_for(attr).kind) {
        property_kind.BOOLEAN -> if (value.equals("true", true) || value == "1") "是" else "否"
        property_kind.SINGLE_CHOICE -> when (value) {
            "vertical" -> "垂直"; "horizontal" -> "水平"
            "fitCenter" -> "完整显示居中"; "center" -> "原图居中"
            "centerCrop" -> "裁剪填满"; "centerInside" -> "完整显示"
            "fitStart" -> "靠上/左适配"; "fitEnd" -> "靠下/右适配"; "fitXY" -> "拉伸填满"
            "wrap_content" -> "自适应内容"; "match_parent" -> "填满父容器"
            "visible" -> "可见"; "invisible" -> "不可见"; "gone" -> "移除占位"
            else -> value
        }
        property_kind.IMAGE -> value.substringAfterLast('/')
        property_kind.MULTI_CHOICE -> value.split("|", ",", " ").filter { it.isNotBlank() }.joinToString(" / ") {
            when (it) { "top" -> "顶部"; "bottom" -> "底部"; "left" -> "左侧"; "right" -> "右侧";
                "center" -> "居中"; "center_vertical" -> "垂直居中"; "center_horizontal" -> "水平居中"; else -> it }
        }
        else -> value
    }
}
internal data class property_group(val title: String, val attrs: List<String>)

internal fun property_groups_for(attrs: List<String>): List<property_group> {
    val consumed = mutableSetOf<String>()
    fun take(predicate: (String) -> Boolean): List<String> {
        val values = attrs.filter { it !in consumed && predicate(it) }
        consumed += values
        return values
    }
    val basic = take {
        it in setOf("id", "layout_width", "layout_height", "visibility", "enabled", "background", "padding")
    }
    val layout = take {
        it.startsWith("layout_") || it in setOf(
            "orientation", "gravity", "columnCount", "rowCount"
        )
    }
    val text = take {
        it in setOf(
            "text", "hint", "textSize", "textColor", "textColorHint",
            "singleLine", "maxLines"
        )
    }
    val component = attrs.filter { it !in consumed }
    return listOf(
        "基础属性" to basic,
        "布局属性" to layout,
        "文本属性" to text,
        "组件属性" to component
    ).mapNotNull { (title, values) ->
        if (values.isEmpty()) null else property_group(title, values)
    }
}

private val ADAPTER_TAGS = setOf("Spinner", "ListView", "GridView")

internal fun component_events(tag: String): List<Pair<String, String>> {
    val events = mutableListOf(
        if (tag in ADAPTER_TAGS) "item_click" to "条目点击事件" else "click" to "点击事件",
        "long_click" to "长按事件"
    )
    if (tag in setOf(
            "TextView", "EditText", "AutoCompleteTextView", "Button", "CheckBox",
            "RadioButton", "Switch", "ToggleButton", "Chronometer", "TextClock"
        )
    ) events += "text_change" to "文本变化事件"
    if (tag in setOf("CheckBox", "RadioButton", "Switch", "ToggleButton")) {
        events += "checked_change" to "选中变化事件"
    }
    if (tag == "SeekBar" || tag == "ProgressBar") events += "progress_change" to "进度变化事件"
    if (tag == "RatingBar") events += "rating_change" to "评分变化事件"
    if (tag == "DatePicker") events += "date_change" to "日期变化事件"
    if (tag == "TimePicker") events += "time_change" to "时间变化事件"
    return events
}

internal fun tag_cn(tag: String) = TAG_CN[tag] ?: tag

internal fun attrs_for(tag: String, parent_tag: String? = null): List<String> {
    val result = COMMON_ATTRS.toMutableList()
    if (tag == "TextView" || tag == "EditText" || tag == "AutoCompleteTextView" ||
        tag in setOf("Button", "CheckBox", "RadioButton", "Switch", "ToggleButton", "Chronometer", "TextClock")
    ) result.addAll(TEXT_ATTRS)
    if (tag in CONTAINERS) result.addAll(LAYOUT_ONLY_ATTRS + (CONTAINER_EXTRA_ATTRS[tag] ?: emptyList()))
    parent_tag?.let { result.addAll(PARENT_ATTRS[it] ?: emptyList()) }
    TAG_ATTRS[tag]?.let { result.addAll(it) }
    return result.distinct()
}

internal fun parse_xml_or_null(xml: String): d_node? {
    val parser = android.util.Xml.newPullParser()
    parser.setInput(strip_xml_comments(xml).reader())
    var event = parser.eventType
    var root: d_node? = null
    val stack = ArrayDeque<d_node>()
    while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
        when (event) {
            org.xmlpull.v1.XmlPullParser.START_TAG -> {
                val node = d_node(parser.name)
                for (i in 0 until parser.attributeCount) node.attrs[parser.getAttributeName(i)] = parser.getAttributeValue(i)
                if (root == null) root = node else { stack.last().children.add(node); node.parent = stack.last() }
                stack.addLast(node)
            }
            org.xmlpull.v1.XmlPullParser.END_TAG -> stack.removeLastOrNull()
        }
        event = parser.next()
    }
    return root
}

internal fun serialize(node: d_node): String {
    val sb = StringBuilder()
    fun write(n: d_node, indent: Int) {
        sb.append("  ".repeat(indent)).append('<').append(n.tag)
        n.attrs.forEach { (k, v) -> sb.append(' ').append(k).append("=\"").append(v.replace("\"", "&quot;")).append('"') }
        if (n.children.isEmpty()) { sb.append("/>\n"); return }
        sb.append(">\n")
        n.children.forEach { write(it, indent + 1) }
        sb.append("  ".repeat(indent)).append("</").append(n.tag).append(">\n")
    }
    write(node, 0)
    return sb.toString()
}

private fun next_id(root: d_node, tag: String): String {
    var count = 0
    fun walk(n: d_node) { if (n.tag == tag) count++; n.children.forEach(::walk) }
    walk(root)
    return "${tag.lowercase()}${count + 1}"
}

private fun default_attrs(tag: String, root: d_node): MutableMap<String, String> {
    val m = mutableMapOf(
        "layout_width" to "wrap_content",
        "layout_height" to "wrap_content",
        "layout_marginTop" to "8dp",
        "id" to next_id(root, tag)
    )
    when (tag) {
        "LinearLayout" -> m["orientation"] = "vertical"
        "RadioGroup" -> m["orientation"] = "vertical"
        "ScrollView", "NestedScrollView" -> m["layout_height"] = "match_parent"
        "HorizontalScrollView" -> m["layout_width"] = "match_parent"
        "GridLayout" -> { m["columnCount"] = "2"; m["layout_width"] = "match_parent" }
        "TableLayout" -> m["layout_width"] = "match_parent"
        "ViewFlipper" -> { m["layout_width"] = "match_parent"; m["layout_height"] = "match_parent" }
    }
    when (tag) {
        "TextView" -> m["text"] = "文本"
        "Button" -> m["text"] = "按钮"
        "EditText" -> m["hint"] = "输入"
        "AutoCompleteTextView" -> m["hint"] = "自动补全"
        "CheckBox" -> m["text"] = "复选框"
        "RadioButton" -> m["text"] = "单选框"
        "Switch" -> m["text"] = "开关"
        "ToggleButton" -> m["text"] = "开关按钮"
        "ImageView" -> { m["layout_width"] = "96dp"; m["layout_height"] = "96dp"; m["background"] = "#C8CACD" }
        "ImageButton" -> { m["layout_width"] = "48dp"; m["layout_height"] = "48dp"; m["background"] = "#C8CACD" }
        "SeekBar" -> { m["layout_width"] = "match_parent"; m["max"] = "100"; m["progress"] = "30" }
        "ProgressBar" -> { m["max"] = "100"; m["progress"] = "30" }
        "RatingBar" -> { m["numStars"] = "5"; m["rating"] = "4"; m["stepSize"] = "1" }
        "Spinner" -> m["layout_width"] = "match_parent"
        "ListView" -> { m["layout_width"] = "match_parent"; m["layout_height"] = "180dp" }
        "GridView" -> { m["layout_width"] = "match_parent"; m["layout_height"] = "180dp"; m["numColumns"] = "3" }
        "DatePicker" -> { m["layout_width"] = "wrap_content"; m["layout_height"] = "wrap_content" }
        "TimePicker" -> { m["layout_width"] = "wrap_content"; m["layout_height"] = "wrap_content" }
        "CalendarView" -> { m["layout_width"] = "match_parent"; m["layout_height"] = "240dp" }
        "NumberPicker" -> { m["layout_width"] = "90dp"; m["layout_height"] = "140dp"; m["minValue"] = "0"; m["maxValue"] = "100"; m["value"] = "30" }
        "Chronometer" -> m["textSize"] = "18sp"
        "TextClock" -> { m["format24Hour"] = "HH:mm:ss"; m["layout_width"] = "wrap_content"; m["layout_height"] = "wrap_content" }
        "VideoView" -> { m["layout_width"] = "240dp"; m["layout_height"] = "140dp"; m["background"] = "#111111" }
        "WebView" -> { m["layout_width"] = "match_parent"; m["layout_height"] = "180dp"; m["background"] = "#FFFFFF" }
        "View" -> { m["layout_width"] = "120dp"; m["layout_height"] = "48dp"; m["background"] = "#C8CACD" }
        "Space" -> { m["layout_width"] = "16dp"; m["layout_height"] = "16dp" }
    }
    return m
}

private fun remove_node(root: d_node, target: d_node): Boolean {
    fun walk(n: d_node): Boolean {
        if (n.children.remove(target)) return true
        return n.children.any(::walk)
    }
    return walk(root)
}

internal fun find_node(root: d_node, target: d_node): d_node? {
    if (root === target) return root
    fun match(n: d_node): d_node? {
        if (n.tag == target.tag && n.id == target.id && n.children.size == target.children.size) return n
        n.children.forEach { c -> match(c)?.let { return it } }
        return null
    }
    return match(root)
}

private fun find_by_id(root: d_node, id: String): d_node? {
    if (root.id == id) return root
    root.children.forEach { c -> find_by_id(c, id)?.let { return it } }
    return null
}

private sealed interface designer_load_state {
    object loading : designer_load_state
    data class ready(val xml: String, val tree: d_node?) : designer_load_state
    data class invalid(val reason: String) : designer_load_state
}

@Composable
internal fun designer_view(scope: UiScope, services: PluginContext) {
    val project_dir = (scope.input as? String)?.let { File(it).absoluteFile } ?: scope.project?.root?.absoluteFile
    if (project_dir == null) {
        BackHandler { scope.close(null) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有打开的项目", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val layout_file = (scope.input as? designer_input)?.layout_file?.takeIf { it.isNotBlank() }
        ?.let(::File) ?: File(project_dir, "layout.xml")
    val load_state = produceState<designer_load_state>(designer_load_state.loading, layout_file.path) {
        value = withContext(Dispatchers.IO) {
            val text = if (layout_file.isFile) {
                runCatching { layout_file.readText() }.getOrDefault(DEFAULT_LAYOUT)
            } else {
                DEFAULT_LAYOUT
            }
            try {
                designer_load_state.ready(text, parse_xml_or_null(text))
            } catch (e: Exception) {
                designer_load_state.invalid(e.message ?: "布局 XML 无法解析")
            }
        }
    }
    BackHandler { scope.close(null) }
    when (val state = load_state.value) {
        is designer_load_state.loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        is designer_load_state.invalid -> {
            LaunchedEffect(state.reason) { services.ui.toast("布局 XML 语法错误：${state.reason}") }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("布局 XML 语法错误,请回编辑器修复", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        is designer_load_state.ready -> {
            val io_scope = rememberCoroutineScope()
            designer_screen(
                scope = scope,
                initial_xml = state.xml,
                initial_tree = state.tree,
                project_dir = project_dir,
                on_save = { xml ->
                    io_scope.launch {
                        withContext(Dispatchers.IO) { layout_file.writeText(xml) }
                        scope.close(designer_result(layout_file = layout_file.absolutePath))
                    }
                },
                on_open_event = { xml, component_id, event_type, component_tag ->
                    io_scope.launch {
                        withContext(Dispatchers.IO) { layout_file.writeText(xml) }
                        scope.close(
                            designer_result(
                                layout_file = layout_file.absolutePath,
                                component_id = component_id,
                                event_type = event_type,
                                component_tag = component_tag
                            )
                        )
                    }
                }
            )
        }
    }
}

data class designer_input(val layout_file: String)

@Composable
private fun designer_screen(
    scope: UiScope,
    initial_xml: String,
    initial_tree: d_node?,
    project_dir: File,
    on_save: (String) -> Unit,
    on_open_event: (String, String, String, String) -> Unit
) {
    var xml by remember { mutableStateOf(initial_xml) }
    var tree by remember { mutableStateOf(initial_tree) }
    var selected by remember { mutableStateOf<d_node?>(null) }
    var preview_revision by remember { mutableIntStateOf(0) }
    var clipboard by remember { mutableStateOf<d_node?>(null) }
    var has_unsaved_changes by remember { mutableStateOf(false) }
    var show_exit_confirm by remember { mutableStateOf(false) }
    var show_property_sheet by remember { mutableStateOf(false) }
    var show_tree_sheet by remember { mutableStateOf(false) }
    var show_reorder_sheet by remember { mutableStateOf(false) }
    var catalog_section by remember { mutableStateOf<Int?>(null) }
    var scroll_token by remember { mutableIntStateOf(0) }
    val colors = designer_colors()

    fun current_xml(): String = tree?.let { serialize(it) } ?: ""

    fun rebuild_from_tree() {
        xml = current_xml()
        preview_revision++
        has_unsaved_changes = true
    }

    fun select(node: d_node?) {
        selected = node
    }

    fun add_component(tag: String, target: d_node?, select_new: Boolean = true) {
        val cur = tree
        val node: d_node
        if (cur == null) {
            node = d_node(tag, default_attrs(tag, d_node("")))
            tree = node
        } else {
            val t = target?.takeIf { it.is_container } ?: cur
            node = d_node(tag, default_attrs(tag, cur))
            node.parent = t
            t.children.add(node)
            tree = cur.deep_copy()
        }
        val copy = tree!!
        if (select_new) {
            select(find_node(copy, node))
        } else {
            selected?.let { keep -> selected = find_node(copy, keep) }
        }
        rebuild_from_tree()
    }

    fun delete_component(node: d_node) {
        val cur = tree ?: return
        if (node === cur) {
            tree = null
            select(null)
            show_property_sheet = false
        } else {
            remove_node(cur, node)
            tree = cur.deep_copy()
            if (selected === node) {
                select(null)
                show_property_sheet = false
            } else {
                selected?.let { keep -> selected = find_node(tree!!, keep) }
            }
        }
        rebuild_from_tree()
    }

    fun move_node(node: d_node, direction: Int) {
        val cur = tree ?: return
        val parent = node.parent ?: return
        val index = parent.children.indexOf(node)
        val new_index = index + direction
        if (new_index !in parent.children.indices) return
        parent.children.removeAt(index)
        parent.children.add(new_index, node)
        tree = cur.deep_copy()
        selected?.let { keep -> selected = find_node(tree!!, keep) }
        rebuild_from_tree()
    }

    fun reorder_children(parent: d_node, ordered: List<d_node>) {
        val cur = tree ?: return
        if (ordered.size != parent.children.size) return
        parent.children.clear()
        parent.children.addAll(ordered)
        ordered.forEach { it.parent = parent }
        tree = cur.deep_copy()
        selected?.let { keep -> selected = find_node(tree!!, keep) }
        rebuild_from_tree()
    }

    fun paste_into(container: d_node) {
        val clip = clipboard ?: return
        val cur = tree ?: return
        val copy = clip.deep_copy()
        if (copy.attrs.containsKey("id")) {
            copy.attrs["id"] = next_id(cur, copy.tag)
        }
        copy.parent = container
        container.children.add(copy)
        tree = cur.deep_copy()
        select(find_node(tree!!, copy))
        rebuild_from_tree()
    }

    BackHandler(enabled = has_unsaved_changes && !show_exit_confirm) {
        show_exit_confirm = true
    }
    val sheet_open = show_property_sheet || show_tree_sheet || show_reorder_sheet || catalog_section != null
    BackHandler(enabled = sheet_open) {
        when {
            catalog_section != null -> catalog_section = null
            show_property_sheet -> show_property_sheet = false
            show_reorder_sheet -> show_reorder_sheet = false
            show_tree_sheet -> show_tree_sheet = false
        }
    }

    if (show_exit_confirm) {
        AlertDialog(
            onDismissRequest = { show_exit_confirm = false },
            title = { Text("保存修改", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = { Text("布局尚未保存，要保存后退出吗？", fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    show_exit_confirm = false
                    on_save(current_xml())
                }) { Text("保存", color = colors.editor_icon) }
            },
            dismissButton = {
                TextButton(onClick = {
                    show_exit_confirm = false
                    has_unsaved_changes = false
                    scope.close(null)
                }) { Text("丢弃", color = colors.danger) }
            },
            containerColor = colors.editor_bg,
            titleContentColor = colors.editor_text,
            textContentColor = colors.editor_hint
        )
    }

    Column(Modifier.fillMaxSize().background(colors.editor_bg)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = { show_tree_sheet = true },
                shape = RoundedCornerShape(50),
                color = colors.editor_button_bg,
                modifier = Modifier.size(40.dp)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    appui_icon("AccountTree")?.let { tree_icon ->
                        Icon(
                            tree_icon,
                            contentDescription = "组件树",
                            tint = if (show_tree_sheet) colors.editor_icon else colors.editor_toolbar_icon,
                            modifier = Modifier.padding(10.dp).size(20.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            androidx.compose.animation.AnimatedVisibility(
                visible = tree == null
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    top_bar_add_button("添加组件") { catalog_section = 0 }
                    Spacer(Modifier.width(8.dp))
                    top_bar_add_button("添加布局") { catalog_section = 1 }
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = {
                    has_unsaved_changes = false
                    on_save(current_xml())
                },
                shape = RoundedCornerShape(50),
                color = colors.editor_button_bg,
                modifier = Modifier.size(40.dp)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    appui_icon("Save")?.let { save_icon ->
                        Icon(
                            save_icon,
                            contentDescription = "保存",
                            tint = colors.editor_toolbar_icon,
                            modifier = Modifier.padding(10.dp).size(20.dp)
                        )
                    }
                }
            }
        }

        Box(Modifier.fillMaxWidth().weight(1f).navigationBarsPadding()) {
            RealtimePreview(
                xml = xml,
                project_dir = project_dir,
                revision = preview_revision,
                selected_id = selected?.id,
                scroll_token = scroll_token,
                on_select = { id ->
                    tree?.let { t ->
                        val node = if (id.isBlank()) t else find_by_id(t, id)
                        node?.let {
                            select(it)
                            show_property_sheet = true
                        }
                    }
                },
                on_long_select = { id ->
                    tree?.let { t ->
                        val node = if (id.isBlank()) t else find_by_id(t, id)
                        val target = node?.parent ?: node
                        target?.let {
                            select(it)
                            show_property_sheet = true
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    if (show_tree_sheet) {
        designer_tree_sheet(
            root = tree,
            selected = selected,
            has_clipboard = clipboard != null,
            clipboard_tag = clipboard?.tag,
            on_select = { node ->
                select(node)
                scroll_token++
                show_property_sheet = true
            },
            on_copy = { node -> clipboard = node.deep_copy() },
            on_paste = { container -> paste_into(container) },
            on_delete = { node -> delete_component(node) },
            on_move = { node, direction -> move_node(node, direction) },
            on_open_reorder = { show_reorder_sheet = true },
            on_dismiss = { show_tree_sheet = false }
        )
    }

    if (show_property_sheet && selected != null) {
        val node = selected!!
        designer_property_sheet(
            node = node,
            is_root = node === tree,
            project_dir = project_dir,
            on_attr_change = { attr, value ->
                val cur = tree
                val live = selected
                if (cur != null && live != null) {
                    if (value.isBlank()) live.attrs.remove(attr) else live.attrs[attr] = value
                    tree = cur.deep_copy()
                    selected = find_node(tree!!, live)
                    rebuild_from_tree()
                }
            },
            on_delete = { selected?.let { delete_component(it) } },
            on_open_catalog = { section -> catalog_section = section },
            on_open_event = { component_id, event_type ->
                val cur = tree
                if (cur != null) {
                    on_open_event(serialize(cur), component_id, event_type, node.tag)
                }
            },
            on_dismiss = { show_property_sheet = false }
        )
    }

    catalog_section?.let { section ->
        designer_catalog_sheet(
            initial_section = section,
            has_root = tree != null,
            on_add = { tag ->
                catalog_section = null
                add_component(tag, target = selected?.takeIf { it.is_container })
                show_property_sheet = selected != null
            },
            on_dismiss = { catalog_section = null }
        )
    }

    if (show_reorder_sheet) {
        designer_reorder_sheet(
            root = tree,
            initial_parent = selected?.takeIf { it.is_container } ?: tree,
            on_reorder = ::reorder_children,
            on_dismiss = { show_reorder_sheet = false }
        )
    }
}

@Composable
private fun top_bar_add_button(text: String, on_click: () -> Unit) {
    val colors = designer_colors()
    Surface(
        onClick = on_click,
        shape = RoundedCornerShape(50),
        color = colors.editor_icon.copy(alpha = 0.14f),
        modifier = Modifier.heightIn(min = 40.dp)
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp).heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            appui_icon("Add")?.let { add_icon ->
                Icon(
                    add_icon,
                    contentDescription = null,
                    tint = colors.editor_icon,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(text, fontSize = 12.sp, color = colors.editor_icon)
        }
    }
}

@Composable
private fun RealtimePreview(
    xml: String,
    project_dir: File,
    revision: Int,
    selected_id: String?,
    scroll_token: Int,
    on_select: (String) -> Unit,
    on_long_select: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var result by remember { mutableStateOf<runtime_layout_loader.Result?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val colors = designer_colors()
    val canvas_bg = colors.editor_bg.toArgb()
    val stroke_color = colors.editor_icon.toArgb()
    val fill_color = colors.editor_icon.copy(alpha = 0.16f).toArgb()

    LaunchedEffect(xml, revision) {
        error = null
        result = null
        if (xml.isBlank()) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val tmp = File.createTempFile("design", ".xml", context.cacheDir)
                tmp.writeText(xml)
                val r = runtime_layout_loader(context).load(tmp, project_dir)
                tmp.delete()
                r
            }
        }.fold(onSuccess = { result = it }, onFailure = { error = it.message })
    }

    LaunchedEffect(scroll_token, selected_id) {
        if (scroll_token > 0 && !selected_id.isNullOrBlank()) {
            val view = result?.views?.get(selected_id) ?: return@LaunchedEffect
            view.post {
                view.requestRectangleOnScreen(android.graphics.Rect(0, 0, view.width, view.height))
            }
        }
    }

    Box(modifier.fillMaxSize().background(colors.editor_button_bg.copy(alpha = 0.3f))) {
        if (xml.isBlank()) {
            Text(
                "布局为空\n点顶部「添加组件 / 添加布局」创建根节点",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        error?.let {
            Text("解析错误: $it", color = MaterialTheme.colorScheme.error, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopCenter).padding(8.dp))
        }
        result?.let { r ->
            AndroidView(
                factory = { ctx ->
                    val frame = FrameLayout(ctx)
                    frame.setBackgroundColor(canvas_bg)
                    frame
                },
                update = { frame ->
                    frame.removeAllViews()
                    (r.root.parent as? android.view.ViewGroup)?.removeView(r.root)
                    frame.addView(r.root, FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
                    r.views.forEach { (id, view) ->
                        view.isFocusable = false
                        view.isFocusableInTouchMode = false
                        if (view is android.widget.EditText) {
                            view.isCursorVisible = false
                            view.setInputType(android.text.InputType.TYPE_NULL)
                            view.keyListener = null
                        }
                        view.setOnLongClickListener { on_long_select(id); true }
                        if (view is android.widget.AdapterView<*>) {
                            view.setOnTouchListener { _, e ->
                                if (e.actionMasked == android.view.MotionEvent.ACTION_UP) on_select(id)
                                false
                            }
                        } else {
                            view.setOnClickListener { on_select(id) }
                        }
                    }
                    if (r.root !is android.widget.AdapterView<*>) {
                        val root_key = r.views.entries.firstOrNull { it.value === r.root }?.key ?: ""
                        r.root.setOnClickListener { on_select(root_key) }
                        r.root.setOnLongClickListener { on_long_select(root_key); true }
                    }
                    r.views.values.forEach { it.overlay.clear() }
                    selected_id?.takeIf { it.isNotBlank() }?.let { id ->
                        r.views[id]?.let { v ->
                            v.overlay.add(
                                selection_highlight_drawable(
                                    stroke_color = stroke_color,
                                    fill_color = fill_color,
                                    density = v.resources.displayMetrics.density
                                )
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private class selection_highlight_drawable(
    private val stroke_color: Int,
    private val fill_color: Int,
    private val density: Float
) : android.graphics.drawable.Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: android.graphics.Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val radius = density * 4f
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = fill_color
        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, paint)
        val stroke = density * 2f
        val half = stroke / 2f
        paint.style = android.graphics.Paint.Style.STROKE
        paint.color = stroke_color
        paint.strokeWidth = stroke
        canvas.drawRoundRect(half, half, w - half, h - half, radius, radius, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(color_filter: android.graphics.ColorFilter?) {
        paint.colorFilter = color_filter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

internal fun format_number(value: Float): String =
    if (value % 1f == 0f) value.roundToInt().toString() else {
        val one_decimal = (value * 10f).roundToInt() / 10f
        one_decimal.toString()
    }

internal fun copy_selected_image(context: android.content.Context, uri: android.net.Uri, project_dir: File): String? {
    val dir = File(project_dir, "images").apply { mkdirs() }
    val extension = when (context.contentResolver.getType(uri)?.lowercase()) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> "jpg"
    }
    val target = File(dir, "image_${System.currentTimeMillis()}.$extension")
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        "images/${target.name}"
    }.getOrNull()
}

internal fun parse_preview_color(value: String, fallback: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color =
    runCatching { androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(value)) }
        .getOrDefault(fallback)
