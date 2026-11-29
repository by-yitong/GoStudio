package com.jmwl.gostudio.designer

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.jmwl.gostudio.runtime.app_ui_builder
import com.jmwl.gostudio.runtime.runtime_host_activity
import com.jmwl.gostudio.runtime.strip_xml_comments
import com.jmwl.gostudio.ui.toast.app_toast
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AndLua 式布局设计器（独立页面）：左侧组件栏、右侧实时预览、预览底部操作栏，属性在浮层里就地编辑、
 * 即改即生效。属性类型和编辑方式见 property_spec_for；放置位置的推断、历史记录等纯逻辑见 layout_designer_editing.kt。
 *
 * 通过 Intent 传入项目目录，读取要编辑的布局文件（[EXTRA_LAYOUT_FILE]，默认 layout.xml）；
 * 顶部的文件标签栏可以在项目里的各个 xml 布局之间切换。保存只写盘、不离开设计器；
 * 返回时用结果告诉编辑器这次写过哪些文件（[EXTRA_SAVED_FILES]），要跳事件代码时再带上事件信息。
 * 顶栏的运行键在这里构建项目、打开运行界面，退出运行回到设计器。
 */
class layout_designer_activity : androidx.activity.ComponentActivity() {

    /** 这次进设计器以来写到盘上的文件：退出时告诉编辑器刷新它们。 */
    private val saved_paths = linkedSetOf<String>()
    private var build_job: Job? = null
    private val build_state = designer_build_state()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val project_dir = intent.getStringExtra(EXTRA_PROJECT_DIR) ?: run { finish(); return }
        val layout_file = intent.getStringExtra(EXTRA_LAYOUT_FILE)
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)
            ?: File(project_dir, "layout.xml")
        val initial = if (layout_file.isFile) layout_file.readText() else DEFAULT_LAYOUT
        // 布局有语法错误时进不去设计器：提示后返回编辑器修 XML，不崩溃也不误存空布局
        val initial_tree = try {
            parse_xml(initial)
        } catch (e: Exception) {
            app_toast.show(this, "布局 XML 语法错误：${e.message}", app_toast.LENGTH_LONG)
            finish()
            return
        }

        // 沉浸式系统栏：透明状态栏 + 由主题决定图标深浅（app_theme_provider 内统一处理）
        enableEdgeToEdge()
        val project = File(project_dir)
        setContent {
            app_theme_provider {
                designer_screen(
                    initial_file = layout_file,
                    initial_tree = initial_tree,
                    project_dir = project,
                    on_save = ::write_files,
                    on_open_event = { saved, component_id, event_type, component_tag ->
                        if (!write_files(listOf(saved))) return@designer_screen
                        setResult(
                            RESULT_OK,
                            saved_result()
                                .putExtra(EXTRA_EVENT_COMPONENT_ID, component_id)
                                .putExtra(EXTRA_EVENT_TYPE, event_type)
                                .putExtra(EXTRA_EVENT_COMPONENT_TAG, component_tag)
                        )
                        finish()
                    },
                    on_exit = {
                        if (saved_paths.isEmpty()) setResult(RESULT_CANCELED) else setResult(RESULT_OK, saved_result())
                        finish()
                    },
                    on_run = { run_project(project) },
                    on_stop_build = { build_job?.cancel() },
                    build = build_state
                )
            }
        }
    }

    override fun onDestroy() {
        build_job?.cancel()
        super.onDestroy()
    }

    /** 把保存下来的布局写到磁盘上；有一个写不了就停下来返回 false（后面的不再写）。 */
    private fun write_files(files: List<designer_file_save>): Boolean {
        files.forEach { saved ->
            val ok = runCatching { saved.file.writeText(saved.xml) }
                .onFailure { app_toast.show(this, "${saved.file.name} 写入失败：${it.message}", app_toast.LENGTH_LONG) }
                .isSuccess
            if (!ok) return false
            saved_paths += saved.file.absolutePath
        }
        return true
    }

    private fun saved_result(): Intent =
        Intent().putExtra(EXTRA_SAVED, true).putStringArrayListExtra(EXTRA_SAVED_FILES, ArrayList(saved_paths))

    /**
     * 运行项目。App 界面项目在这里构建（和编辑器的运行是同一套流程），构建好打开运行界面盖在设计器上，
     * 退出运行回到设计器接着改；别的项目交回编辑器按普通 Go 项目运行。
     */
    private fun run_project(project_dir: File) {
        if (!File(project_dir, "layout.xml").isFile) {
            setResult(RESULT_OK, saved_result().putExtra(EXTRA_RUN_PROJECT, true))
            finish()
            return
        }
        if (build_job?.isActive == true) return
        val missing = app_ui_builder.missing_environment(project_dir)
        if (missing.isNotEmpty()) {
            app_toast.show(this, missing.joinToString("；"), app_toast.LENGTH_LONG)
            return
        }
        build_job = lifecycleScope.launch {
            build_state.reset()
            build_state.running = true
            build_state.append("正在构建…")
            var stopped = false
            val success = try {
                // 旧项目的 App SDK 可能要升级：改动了哪些文件也告诉编辑器
                val upgraded = withContext(Dispatchers.IO) { app_ui_builder.upgrade_runtime_sdk_if_needed(project_dir) }
                saved_paths += upgraded
                app_ui_builder.build(project_dir) { line -> build_state.append(line) }
            } catch (_: CancellationException) {
                stopped = true
                build_state.append("构建已停止")
                false
            }
            // 自己按的停止不算失败：不标红，也不自动弹日志
            build_state.finish(if (stopped) true else success)
            if (success) {
                startActivity(
                    Intent(this@layout_designer_activity, runtime_host_activity::class.java)
                        .putExtra(runtime_host_activity.EXTRA_PROJECT_DIR, project_dir.absolutePath)
                )
            } else if (!stopped) {
                app_toast.show(this@layout_designer_activity, "构建失败", app_toast.LENGTH_LONG)
            }
        }
    }

    companion object {
        const val EXTRA_PROJECT_DIR = "project_dir"
        const val EXTRA_LAYOUT_FILE = "layout_file"
        const val EXTRA_SAVED = "saved"
        /** 这次写过盘的布局文件（绝对路径）。 */
        const val EXTRA_SAVED_FILES = "saved_files"
        /** 设计器里点了运行、但项目不是 App 界面项目：请编辑器按普通 Go 项目运行。 */
        const val EXTRA_RUN_PROJECT = "run_project"
        const val EXTRA_EVENT_COMPONENT_ID = "event_component_id"
        const val EXTRA_EVENT_TYPE = "event_type"
        const val EXTRA_EVENT_COMPONENT_TAG = "event_component_tag"
        const val DEFAULT_LAYOUT = """<LinearLayout orientation="vertical" gravity="center" padding="24dp">

    <TextView id="tv" text="你好" textSize="24sp"/>
    <Button id="btn" text="点我" layout_marginTop="16dp"/>

</LinearLayout>"""
    }
}

/* ---------- 组件树模型 ---------- */

private var node_uid_seed = 0
private fun next_node_uid(): Int = ++node_uid_seed

internal class d_node(
    val tag: String,
    val attrs: MutableMap<String, String> = mutableMapOf(),
    val children: MutableList<d_node> = mutableListOf(),
    var parent: d_node? = null,
    /**
     * 节点在本次编辑里的稳定编号。树每改一次都会被深拷贝一份再发布，对象引用全变，
     * 选中、撤销历史、预览里的视图映射都靠它认节点（不能按 id 认：id 可以没有，也可以重复）。
     */
    val uid: Int = next_node_uid()
) {
    val id get() = attrs["id"] ?: ""
    val is_container get() = tag in CONTAINERS

    /**
     * 深拷贝。默认保留 uid（发布新树、存历史快照）；粘贴时传 [fresh_uids]，否则副本和原件分不开。
     */
    fun deep_copy(fresh_uids: Boolean = false): d_node {
        val copy = d_node(
            tag,
            attrs.toMutableMap(),
            uid = if (fresh_uids) next_node_uid() else uid
        )
        children.forEach { copy.children.add(it.deep_copy(fresh_uids).also { c -> c.parent = copy }) }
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
    "TextView" to "文本", "EditText" to "输入框", "AutoCompleteTextView" to "自动补全",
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
    "GridView" to listOf("numColumns"),
    "NumberPicker" to listOf("minValue", "maxValue", "value"),
    "Chronometer" to listOf("countDown", "autoStart"),
    "TextClock" to listOf("format12Hour", "format24Hour"),
    "ViewFlipper" to listOf("autoStart", "flipInterval")
)
/** 容器自己的属性：只列对这个容器有意义的那几项（线性布局没有行列数可言）。 */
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
    "layout_columnSpan" to "跨列数", "layout_centerInParent" to "整体居中",
    "layout_centerHorizontal" to "水平居中", "layout_centerVertical" to "垂直居中",
    "layout_alignParentTop" to "贴住顶部", "layout_alignParentBottom" to "贴住底部",
    "layout_alignParentLeft" to "贴住左侧", "layout_alignParentRight" to "贴住右侧",
    "spinnersShown" to "显示滚轮", "calendarViewShown" to "显示日历",
    "minValue" to "最小值", "value" to "当前值", "countDown" to "倒计时",
    "autoStart" to "自动开始", "format12Hour" to "12小时格式", "format24Hour" to "24小时格式",
    "flipInterval" to "切换间隔", "inputType" to "输入类型", "lines" to "行数", "numColumns" to "列数"
)

internal enum class property_kind { TEXT, MULTILINE_TEXT, SINGLE_CHOICE, MULTI_CHOICE, BOOLEAN, NUMBER, DIMENSION, COLOR, SIZE, IMAGE }

internal data class property_spec(
    val kind: property_kind,
    val options: List<String> = emptyList(),
    val min: Float = 0f,
    val max: Float = 100f,
    val step: Float = 1f,
    val unit: String = "dp",
    /** 属性没设置时按这个数起算（控件实际的默认值）。不填就按 0 起。 */
    val fallback: Float? = null
)

internal val SIZE_OPTIONS = listOf("wrap_content", "match_parent")
private val INPUT_TYPE_OPTIONS = listOf("text", "textMultiLine", "textPassword", "number", "numberDecimal", "phone")

/** 属性编辑方式：枚举用单选/多选，数值用步进（带滑杆），尺寸/颜色/文本分别适配。 */
internal fun property_spec_for(attr: String): property_spec = when (attr) {
    "orientation" -> property_spec(property_kind.SINGLE_CHOICE, listOf("vertical", "horizontal"))
    "layout_width", "layout_height" -> property_spec(property_kind.SIZE, SIZE_OPTIONS)
    "gravity", "layout_gravity" -> property_spec(property_kind.MULTI_CHOICE, GRAVITY_OPTIONS)
    "inputType" -> property_spec(property_kind.SINGLE_CHOICE, INPUT_TYPE_OPTIONS)
    "visibility" -> property_spec(property_kind.SINGLE_CHOICE, listOf("visible", "invisible", "gone"))
    "enabled", "singleLine", "checked", "spinnersShown", "calendarViewShown", "countDown",
    "autoStart", "layout_centerInParent", "layout_centerHorizontal", "layout_centerVertical",
    "layout_alignParentTop", "layout_alignParentBottom", "layout_alignParentLeft", "layout_alignParentRight"
        -> property_spec(property_kind.BOOLEAN, listOf("false", "true"))
    "maxLines", "lines" -> property_spec(property_kind.NUMBER, min = 1f, max = 30f, step = 1f)
    "numStars" -> property_spec(property_kind.NUMBER, min = 1f, max = 10f, step = 1f)
    "columnCount", "rowCount", "layout_row", "layout_column", "layout_rowSpan", "layout_columnSpan"
        -> property_spec(property_kind.NUMBER, min = 0f, max = 12f, step = 1f)
    "numColumns" -> property_spec(property_kind.NUMBER, min = 1f, max = 12f, step = 1f)
    "flipInterval" -> property_spec(property_kind.NUMBER, min = 100f, max = 10000f, step = 100f)
    "max", "progress", "minValue", "maxValue", "value" -> property_spec(property_kind.NUMBER, min = 0f, max = 1000f, step = 1f)
    "rating" -> property_spec(property_kind.NUMBER, min = 0f, max = 5f, step = 0.5f)
    "stepSize" -> property_spec(property_kind.NUMBER, min = 0.1f, max = 1f, step = 0.1f)
    "layout_weight" -> property_spec(property_kind.NUMBER, min = 0f, max = 10f, step = 0.5f)
    "padding", "layout_margin", "layout_marginTop", "layout_marginBottom", "layout_marginLeft", "layout_marginRight"
        -> property_spec(property_kind.DIMENSION, max = 128f)
    "textSize" -> property_spec(property_kind.DIMENSION, min = 8f, max = 72f, unit = "sp", fallback = 16f)
    "background", "textColor", "textColorHint" -> property_spec(property_kind.COLOR)
    "text", "hint", "textOn", "textOff" -> property_spec(property_kind.MULTILINE_TEXT)
    "src" -> property_spec(property_kind.IMAGE)
    "scaleType" -> property_spec(property_kind.SINGLE_CHOICE, SCALE_TYPE_OPTIONS)
    "format12Hour", "format24Hour" -> property_spec(property_kind.TEXT)
    else -> property_spec(property_kind.TEXT)
}

/** 对齐方式的取值（gravity / layout_gravity），可以组合。 */
internal val GRAVITY_OPTIONS = listOf("top", "bottom", "left", "right", "center", "center_vertical", "center_horizontal")

/** 缩放方式的取值（scaleType）。 */
private val SCALE_TYPE_OPTIONS = listOf("fitCenter", "center", "centerCrop", "centerInside", "fitStart", "fitEnd", "fitXY")

/**
 * 枚举选项在属性面板里显示的中文名。同一个取值在不同属性里意思不同
 * （scaleType 的 center 是「原图居中」，gravity 的 center 是「居中」），所以按属性区分。
 */
internal fun option_label(attr: String, value: String): String = when (attr) {
    "scaleType" -> when (value) {
        "fitCenter" -> "完整居中"; "center" -> "原图居中"
        "centerCrop" -> "裁剪填满"; "centerInside" -> "完整显示"
        "fitStart" -> "靠上/左"; "fitEnd" -> "靠下/右"; "fitXY" -> "拉伸"
        else -> value
    }
    "gravity", "layout_gravity" -> when (value) {
        "top" -> "顶部"; "bottom" -> "底部"; "left" -> "左侧"; "right" -> "右侧"
        "center" -> "居中"; "center_vertical" -> "垂直居中"; "center_horizontal" -> "水平居中"
        else -> value
    }
    else -> choice_label(value)
}

/** 和属性无关的枚举值的中文名。 */
internal fun choice_label(value: String): String = when (value) {
    "vertical" -> "垂直"; "horizontal" -> "水平"
    "wrap_content" -> "自适应"; "match_parent" -> "填满"
    "visible" -> "可见"; "invisible" -> "隐藏"; "gone" -> "不占位"
    "text" -> "文本"; "textMultiLine" -> "多行"; "textPassword" -> "密码"
    "number" -> "整数"; "numberDecimal" -> "小数"; "phone" -> "电话"
    else -> value
}

internal fun property_display(attr: String, value: String): String {
    if (value.isBlank()) return "未设置"
    return when (property_spec_for(attr).kind) {
        property_kind.BOOLEAN -> if (value.equals("true", true) || value == "1") "是" else "否"
        property_kind.SINGLE_CHOICE, property_kind.SIZE -> option_label(attr, value)
        property_kind.IMAGE -> value.substringAfterLast('/')
        property_kind.MULTI_CHOICE ->
            value.split("|", ",", " ").filter { it.isNotBlank() }.joinToString(" / ") { option_label(attr, it) }
        else -> value
    }
}
internal data class property_group(val title: String, val attrs: List<String>)

/** 属性面板里各段的标题；[property_groups_for] 按这个顺序把属性归到第一段命中的分组里。 */
internal val PROPERTY_GROUP_ORDER = listOf("内容", "外观", "尺寸与位置", "行为", "其他属性")

private val PROPERTY_GROUP_MEMBERS: List<Pair<String, Set<String>>> = listOf(
    "内容" to setOf("text", "hint", "textOn", "textOff", "src", "format12Hour", "format24Hour"),
    "外观" to setOf(
        "textSize", "textColor", "textColorHint", "background", "gravity", "scaleType",
        "orientation", "columnCount", "rowCount", "numColumns"
    ),
    "尺寸与位置" to setOf(
        "layout_width", "layout_height", "layout_margin", "layout_marginTop", "layout_marginBottom",
        "layout_marginLeft", "layout_marginRight", "layout_gravity", "layout_weight", "padding",
        "layout_row", "layout_column", "layout_rowSpan", "layout_columnSpan",
        "layout_centerInParent", "layout_centerHorizontal", "layout_centerVertical",
        "layout_alignParentTop", "layout_alignParentBottom", "layout_alignParentLeft", "layout_alignParentRight"
    ),
    "行为" to setOf(
        "visibility", "enabled", "singleLine", "maxLines", "lines", "inputType", "checked",
        "max", "progress", "numStars", "rating", "stepSize", "minValue", "maxValue", "value",
        "autoStart", "flipInterval", "spinnersShown", "calendarViewShown", "countDown"
    )
)

/**
 * 把一个组件的属性分成几段，段的先后固定（最常改的「内容」在最上面），空段不出。
 * 不在 [attrs] 里的 id 不参与：它在面板头部单独占一行。认不出来的属性都落到「其他属性」。
 */
internal fun property_groups_for(attrs: List<String>): List<property_group> {
    val rest = attrs.filter { it != "id" }.toMutableList()
    return PROPERTY_GROUP_ORDER.map { title ->
        // 最后一段没有固定名单：前面几段都没认领的属性全归它
        val values = if (title == PROPERTY_GROUP_ORDER.last()) rest.toList() else rest.filter { it in member_set_of(title) }
        rest.removeAll(values.toSet())
        property_group(title, values)
    }.filter { it.attrs.isNotEmpty() }
}

private fun member_set_of(title: String): Set<String> =
    PROPERTY_GROUP_MEMBERS.firstOrNull { it.first == title }?.second ?: emptySet()

private val ADAPTER_TAGS = setOf("Spinner", "ListView", "GridView")

internal fun component_events(tag: String): List<Pair<String, String>> {
    val events = mutableListOf(
        // AdapterView 类组件无法触发普通 click，运行时改发 item_click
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

/** 按控件类型和父容器返回属性字段，避免给普通按钮显示无意义的日期/列表属性。 */
internal fun attrs_for(tag: String, parent_tag: String? = null): List<String> {
    val result = COMMON_ATTRS.toMutableList()
    if (tag == "TextView" || tag == "EditText" || tag == "AutoCompleteTextView" ||
        tag in setOf("Button", "CheckBox", "RadioButton", "Switch", "ToggleButton", "Chronometer", "TextClock")
    ) result.addAll(TEXT_ATTRS)
    if (tag == "EditText" || tag == "AutoCompleteTextView") result.addAll(listOf("inputType", "lines"))
    if (tag == "TextView") result.add("lines")
    if (tag in CONTAINERS) result.addAll(CONTAINER_EXTRA_ATTRS[tag] ?: emptyList())
    parent_tag?.let { result.addAll(PARENT_ATTRS[it] ?: emptyList()) }
    TAG_ATTRS[tag]?.let { result.addAll(it) }
    return result.distinct()
}

internal fun parse_xml(xml: String): d_node? {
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
    // 空文档返回 null：设计器进入无根状态，添加的第一个组件将成为新根
    return root
}

/**
 * 属性值写进 XML 时的转义。XML 解析器读回来是原文：& < > " 必须转义，换行和制表符不转义会被解析器压成空格。
 * 只转义引号的话，用户在文本里输入一个 & 保存出来就是坏 XML，运行时直接解析失败。
 */
internal fun escape_xml_attr(value: String): String = buildString(value.length + 8) {
    for (ch in value) {
        when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\n' -> append("&#10;")
            '\r' -> append("&#13;")
            '\t' -> append("&#9;")
            else -> append(ch)
        }
    }
}

internal fun serialize(node: d_node): String {
    val sb = StringBuilder()
    fun write(n: d_node, indent: Int) {
        sb.append("  ".repeat(indent)).append('<').append(n.tag)
        n.attrs.forEach { (k, v) -> sb.append(' ').append(k).append("=\"").append(escape_xml_attr(v)).append('"') }
        if (n.children.isEmpty()) { sb.append("/>\n"); return }
        sb.append(">\n")
        n.children.forEach { write(it, indent + 1) }
        sb.append("  ".repeat(indent)).append("</").append(n.tag).append(">\n")
    }
    write(node, 0)
    return sb.toString()
}

/**
 * 给新组件起一个没被占用的 id：textview1、textview2……
 * 按「同类组件数 + 1」编号的话，删掉一个再加一个就会和现有的重名，生成控件声明时会直接报错。
 */
private fun next_id(root: d_node, tag: String): String = unused_id(used_ids(root), tag)

private fun used_ids(root: d_node?): MutableSet<String> {
    val used = mutableSetOf<String>()
    fun walk(n: d_node) { n.attrs["id"]?.let(used::add); n.children.forEach(::walk) }
    root?.let(::walk)
    return used
}

private fun unused_id(used: Set<String>, tag: String): String {
    val base = tag.lowercase()
    var number = 1
    while ("$base$number" in used) number++
    return "$base$number"
}

/**
 * 粘贴、复制一组组件后给它们换一套不重名的 id（子组件一起换，否则复制一个容器进去，里面全是重名）；
 * 原来没有 id 的保持没有。[root] 是要贴进去的那棵树，副本贴进去之前或之后调用都可以。
 */
internal fun reassign_ids(node: d_node, root: d_node) {
    val used = used_ids(root)
    fun walk(n: d_node) {
        if (n.attrs.containsKey("id")) {
            val fresh = unused_id(used, n.tag)
            used += fresh
            n.attrs["id"] = fresh
        }
        n.children.forEach(::walk)
    }
    walk(node)
}

/** 新建某种类型的组件时自带的属性。root 为空占位节点时 id 从 1 开始编号。 */
internal fun default_attrs(tag: String, root: d_node): MutableMap<String, String> {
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

/** 树被深拷贝后按 uid 找回同一个节点；designer_reorder_sheet 切换层级时也靠它。 */
internal fun find_node(root: d_node, target: d_node): d_node? = find_by_uid(root, target.uid)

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

/** 解析用户布局里的颜色值（解析失败回退主题色，由调用方传入） */
internal fun parse_preview_color(value: String, fallback: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color =
    runCatching { androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(value)) }
        .getOrDefault(fallback)
