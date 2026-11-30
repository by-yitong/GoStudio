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
    "NestedScrollView", "GridLayout", "TableLayout", "TableRow", "RadioGroup", "ViewFlipper",
    "CardView", "ChipGroup", "TextInputLayout", "Toolbar", "DrawerLayout"
)
internal val WIDGET_TAGS = listOf(
    "TextView", "EditText", "AutoCompleteTextView", "Button", "ImageView", "ImageButton",
    "CheckBox", "RadioButton", "Switch", "ToggleButton", "Chip", "ProgressBar", "SeekBar",
    "RatingBar", "Spinner", "ListView", "GridView", "DatePicker", "TimePicker",
    "CalendarView", "NumberPicker", "Chronometer", "TextClock", "VideoView",
    "WebView", "FloatingActionButton", "MaterialDivider", "View", "Space"
)
internal val LAYOUT_TAGS = listOf(
    "LinearLayout", "FrameLayout", "RelativeLayout", "GridLayout", "TableLayout",
    "TableRow", "RadioGroup", "ScrollView", "HorizontalScrollView",
    "NestedScrollView", "ViewFlipper", "CardView", "ChipGroup", "TextInputLayout",
    "Toolbar", "DrawerLayout"
)
private val TAG_CN = mapOf(
    "LinearLayout" to "线性布局", "FrameLayout" to "帧布局", "RelativeLayout" to "相对布局",
    "GridLayout" to "网格布局", "TableLayout" to "表格布局", "TableRow" to "表格行",
    "RadioGroup" to "单选组", "ScrollView" to "滚动视图", "HorizontalScrollView" to "横向滚动",
    "NestedScrollView" to "嵌套滚动", "ViewFlipper" to "翻页布局",
    "CardView" to "卡片", "ChipGroup" to "标签组", "TextInputLayout" to "输入框容器",
    "Toolbar" to "工具栏", "DrawerLayout" to "侧滑抽屉",
    "TextView" to "文本", "EditText" to "输入框", "AutoCompleteTextView" to "自动补全",
    "Button" to "按钮", "ImageView" to "图片", "ImageButton" to "图片按钮",
    "CheckBox" to "复选框", "RadioButton" to "单选框", "Switch" to "开关",
    "ToggleButton" to "开关按钮", "Chip" to "标签片", "ProgressBar" to "进度条", "SeekBar" to "拖动条",
    "RatingBar" to "评分条", "Spinner" to "下拉框", "ListView" to "列表",
    "GridView" to "网格列表", "DatePicker" to "日期选择器", "TimePicker" to "时间选择器",
    "CalendarView" to "日历", "NumberPicker" to "数字选择器", "Chronometer" to "计时器",
    "TextClock" to "文本时钟", "VideoView" to "视频", "WebView" to "网页",
    "FloatingActionButton" to "悬浮按钮", "MaterialDivider" to "分隔线",
    "View" to "占位视图", "Space" to "空白占位"
)
/**
 * 所有组件都有的属性，常用的在前。拆成两截：宽高之后的空当留给所在容器特有的位置属性（见 [attrs_for]）。
 */
private val COMMON_HEAD = listOf("id", "layout_width", "layout_height")
private val COMMON_TAIL = listOf(
    "layout_margin", "layout_marginTop", "layout_marginBottom", "layout_marginLeft", "layout_marginRight",
    "background", "visibility", "enabled", "padding"
)

/**
 * 所有组件都有、不那么常用的属性。排在各组件自己的属性后面，面板里照样按分段各归各位。
 * 圆角和描边是运行时给所有组件合成的（有底色就合成一张圆角图，没底色就按圆角裁剪内容）。
 */
private val COMMON_EXTRA_ATTRS = listOf(
    "cornerRadius", "strokeWidth", "strokeColor",
    "paddingTop", "paddingBottom", "paddingLeft", "paddingRight",
    "alpha", "elevation", "contentDescription"
)

/** 显示文字的组件（都是 TextView 一族）：文本属性对它们都有用。 */
private val TEXT_TAGS = setOf(
    "TextView", "EditText", "AutoCompleteTextView", "Button", "CheckBox", "RadioButton", "Switch", "ToggleButton",
    "Chip", "Chronometer", "TextClock"
)
private val TEXT_ATTRS = listOf(
    "text", "hint", "textSize", "textColor", "textColorHint", "textStyle", "gravity", "singleLine", "maxLines", "ellipsize"
)

/** 文本类组件不那么常用的属性。 */
private val TEXT_EXTRA_ATTRS = listOf(
    "allCaps", "letterSpacing", "lineHeight", "includeFontPadding",
    "textIsSelectable", "justificationMode", "maxLength", "autoLink", "linkTextColor",
    "drawableStart", "drawableEnd", "drawableTop", "drawableBottom", "drawablePadding",
    "minWidth", "maxWidth", "minHeight", "maxHeight"
)

/** 图片类的属性：maxWidth / maxHeight 配合保持比例，是把大图缩小的常用写法。 */
private val IMAGE_ATTRS = listOf("src", "scaleType", "adjustViewBounds", "colorFilter", "maxWidth", "maxHeight")
private val SCROLL_ATTRS = listOf("fillViewport")
/** 滚动到边缘的回弹、滚动条显不显示。 */
private val SCROLL_VERTICAL = listOf("overScrollMode", "verticalScrollBarEnabled")
private val SCROLL_HORIZONTAL = listOf("overScrollMode", "horizontalScrollBarEnabled")
private val CHECKABLE_TEXT_ATTRS = listOf("checked", "textOn", "textOff")
private val CHECK_COLOR_ATTRS = listOf("progressTint", "progressBackgroundTint")

/**
 * 各组件自己才有的属性。
 *
 * 清单是对着每个控件类上「加载器落实得了的方法」（单个参数的 setXxx，加上 runtime_layout_loader 专门处理的那些）
 * 逐个核对出来的：面板里出现的每一项改了都看得到效果，运行时落实不了的（要 ColorStateList 的、
 * 要资源 id 的、没有对应方法的）不列，免得设了没反应。
 */
private val TAG_ATTRS = mapOf(
    "ImageView" to IMAGE_ATTRS,
    "ImageButton" to IMAGE_ATTRS,
    "CheckBox" to listOf("checked", "buttonTint"),
    "RadioButton" to listOf("checked", "buttonTint"),
    "Switch" to CHECKABLE_TEXT_ATTRS +
        listOf("showText", "splitTrack", "switchMinWidth", "switchPadding", "thumbTextPadding", "thumbTint", "trackTint"),
    "ToggleButton" to CHECKABLE_TEXT_ATTRS + listOf("buttonTint"),
    "Chip" to listOf(
        "checkable", "closeIconVisible", "chipBackgroundColor", "chipStrokeColor", "chipStrokeWidth", "chipCornerRadius"
    ),
    "ProgressBar" to listOf(
        "style", "max", "progress", "indeterminate", "indicatorColor", "indicatorSize", "indicatorInset",
        "trackThickness", "trackColor", "trackCornerRadius"
    ),
    "SeekBar" to listOf("max", "min", "progress", "thumbTint") + CHECK_COLOR_ATTRS,
    "RatingBar" to listOf("numStars", "rating", "stepSize", "isIndicator") + CHECK_COLOR_ATTRS,
    "Spinner" to listOf("prompt", "gravity"),
    "ListView" to listOf(
        "dividerColor", "dividerHeight", "choiceMode", "fastScrollEnabled", "stackFromBottom",
        "overScrollMode", "verticalScrollBarEnabled"
    ),
    "GridView" to listOf(
        "numColumns", "gravity", "columnWidth", "horizontalSpacing", "verticalSpacing", "stretchMode",
        "choiceMode", "fastScrollEnabled", "stackFromBottom", "overScrollMode", "verticalScrollBarEnabled"
    ),
    "ScrollView" to SCROLL_ATTRS + SCROLL_VERTICAL,
    "HorizontalScrollView" to SCROLL_ATTRS + SCROLL_HORIZONTAL,
    "NestedScrollView" to SCROLL_ATTRS + SCROLL_VERTICAL,
    "DatePicker" to listOf("spinnersShown", "calendarViewShown", "firstDayOfWeek"),
    "TimePicker" to listOf("hour", "minute", "is24Hour"),
    "CalendarView" to listOf(
        "firstDayOfWeek", "shownWeekCount", "showWeekNumber",
        "selectedWeekBackgroundColor", "focusedMonthDateColor", "unfocusedMonthDateColor"
    ),
    "NumberPicker" to listOf("minValue", "maxValue", "value", "wrapSelectorWheel", "textColor", "textSize"),
    "Chronometer" to listOf("countDown", "autoStart", "format"),
    "TextClock" to listOf("format12Hour", "format24Hour", "timeZone"),
    "ViewFlipper" to listOf("autoStart", "flipInterval", "displayChild", "animateFirstView"),
    "AutoCompleteTextView" to listOf("threshold"),
    "Button" to listOf(
        "icon", "iconGravity", "iconSize", "iconPadding", "iconTint", "insetTop", "insetBottom", "checkable", "checked"
    ),
    "WebView" to listOf("url", "javaScriptEnabled") + SCROLL_VERTICAL,
    "FloatingActionButton" to listOf("src", "maxImageSize", "customSize", "useCompatPadding"),
    "MaterialDivider" to listOf("dividerColor", "dividerThickness", "dividerInsetStart", "dividerInsetEnd"),
    "CardView" to listOf("cardMaxElevation", "preventCornerOverlap", "useCompatPadding"),
    "Toolbar" to listOf(
        "title", "subtitle", "titleTextColor", "subtitleTextColor", "contentInsetStart", "contentInsetEnd"
    ),
    "TextInputLayout" to listOf(
        "hint", "boxBackgroundMode", "boxBackgroundColor", "boxStrokeColor", "boxStrokeWidth", "boxStrokeWidthFocused",
        "helperText", "placeholderText", "prefixText", "suffixText",
        "expandedHintEnabled", "counterEnabled", "counterMaxLength", "passwordVisibilityToggleEnabled"
    ),
    "DrawerLayout" to listOf("scrimColor", "drawerElevation")
)

/** 容器自己的属性：只列对这个容器有意义的那几项（线性布局没有行列数可言）。 */
private val CONTAINER_EXTRA_ATTRS = mapOf(
    "LinearLayout" to listOf(
        "orientation", "gravity", "baselineAligned", "weightSum", "measureWithLargestChildEnabled",
        "dividerColor", "showDividers"
    ),
    "RadioGroup" to listOf("orientation", "gravity"),
    "TableRow" to listOf("gravity", "baselineAligned", "weightSum"),
    "GridLayout" to listOf(
        "orientation", "columnCount", "rowCount", "alignmentMode", "useDefaultMargins",
        "columnOrderPreserved", "rowOrderPreserved"
    ),
    "RelativeLayout" to listOf("gravity"),
    "TableLayout" to listOf("stretchAllColumns", "shrinkAllColumns"),
    "ChipGroup" to listOf("singleSelection", "selectionRequired", "chipSpacingHorizontal", "chipSpacingVertical")
)
private val PARENT_ATTRS = mapOf(
    "LinearLayout" to listOf("layout_weight", "layout_gravity"),
    "RadioGroup" to listOf("layout_weight", "layout_gravity"),
    "TableLayout" to listOf("layout_weight", "layout_gravity"),
    "TableRow" to listOf("layout_weight", "layout_gravity"),
    "FrameLayout" to listOf("layout_gravity"),
    "CardView" to listOf("layout_gravity"),
    "Toolbar" to listOf("layout_gravity"),
    "DrawerLayout" to listOf("layout_gravity"),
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

/**
 * 通用属性里在某几种组件上不该出现的：要么它自己另有一套（标签片的底色、描边、圆角是 chip 开头的属性），
 * 要么设了会把它弄坏（标签片和输入框容器的内边距、分隔线的圆角）。
 */
private val HIDDEN_ATTRS = mapOf(
    // 按钮的图标走 icon 这一串属性，位置、大小、着色都能调
    "Button" to setOf("drawableStart", "drawableEnd", "drawableTop", "drawableBottom", "drawablePadding"),
    "Chip" to setOf(
        "background", "cornerRadius", "strokeWidth", "strokeColor",
        "padding", "paddingTop", "paddingBottom", "paddingLeft", "paddingRight"
    ),
    "FloatingActionButton" to setOf("strokeWidth", "strokeColor"),
    "MaterialDivider" to setOf("cornerRadius", "strokeWidth", "strokeColor"),
    "TextInputLayout" to setOf("cornerRadius", "strokeWidth", "strokeColor"),
    "CardView" to setOf("strokeWidth", "strokeColor")
)
internal val ATTR_CN = mapOf(
    "id" to "ID", "text" to "文本", "hint" to "提示", "textSize" to "字号",
    "textColor" to "文字颜色", "textColorHint" to "提示颜色", "background" to "背景",
    "layout_width" to "宽度", "layout_height" to "高度", "layout_margin" to "外边距",
    "layout_marginTop" to "上边距", "layout_marginBottom" to "下边距",
    "layout_marginLeft" to "左边距", "layout_marginRight" to "右边距",
    "padding" to "内边距", "paddingTop" to "上内边距", "paddingBottom" to "下内边距",
    "paddingLeft" to "左内边距", "paddingRight" to "右内边距",
    "layout_gravity" to "位置", "gravity" to "内容对齐", "orientation" to "方向",
    "visibility" to "可见性", "enabled" to "可用",
    "singleLine" to "单行", "maxLines" to "最大行数", "lines" to "行数", "minLines" to "最少行数",
    "textStyle" to "字型", "ellipsize" to "省略号",
    "allCaps" to "全大写", "letterSpacing" to "字间距", "lineHeight" to "行高", "includeFontPadding" to "文字留白",
    "textIsSelectable" to "可选中", "justificationMode" to "两端对齐", "maxLength" to "最大字数",
    "autoLink" to "自动链接", "linkTextColor" to "链接颜色",
    "drawableStart" to "左侧图标", "drawableEnd" to "右侧图标", "drawableTop" to "上方图标",
    "drawableBottom" to "下方图标", "drawablePadding" to "图标间距",
    "src" to "图片", "scaleType" to "缩放方式", "adjustViewBounds" to "保持比例", "colorFilter" to "着色",
    "minWidth" to "最小宽度", "maxWidth" to "最大宽度", "minHeight" to "最小高度", "maxHeight" to "最大高度",
    "cornerRadius" to "圆角", "strokeWidth" to "描边宽度", "strokeColor" to "描边颜色",
    "alpha" to "不透明度", "elevation" to "投影高度", "contentDescription" to "朗读文本",
    "checked" to "选中", "checkable" to "可勾选", "textOn" to "开启文本", "textOff" to "关闭文本",
    "showText" to "显示文字", "splitTrack" to "轨道留缝",
    "switchMinWidth" to "开关宽度", "switchPadding" to "文字间距", "thumbTextPadding" to "滑块留白",
    "icon" to "图标", "iconGravity" to "图标位置", "iconSize" to "图标大小", "iconPadding" to "图标间距",
    "iconTint" to "图标着色", "insetTop" to "顶部内缩", "insetBottom" to "底部内缩",
    "closeIconVisible" to "关闭按钮",
    "chipBackgroundColor" to "标签底色", "chipStrokeColor" to "标签描边", "chipStrokeWidth" to "描边宽度",
    "chipCornerRadius" to "标签圆角",
    "singleSelection" to "单选", "selectionRequired" to "必选一项",
    "chipSpacingHorizontal" to "水平间距", "chipSpacingVertical" to "垂直间距",
    "style" to "样式",
    "max" to "最大值", "min" to "最小值", "progress" to "当前值", "indeterminate" to "转圈",
    "indicatorColor" to "进度颜色", "indicatorSize" to "圆环大小", "indicatorInset" to "圆环留白",
    "trackThickness" to "轨道粗细", "trackColor" to "轨道颜色", "trackCornerRadius" to "轨道圆角",
    "thumbTint" to "滑块颜色", "trackTint" to "轨道颜色", "buttonTint" to "按钮着色",
    "progressTint" to "进度颜色", "progressBackgroundTint" to "进度底色",
    "numStars" to "星星数", "rating" to "评分", "stepSize" to "步长", "isIndicator" to "仅展示",
    "prompt" to "提示语",
    "dividerColor" to "分隔线色", "dividerHeight" to "分隔线高", "showDividers" to "分隔线",
    "choiceMode" to "选择模式", "fastScrollEnabled" to "快速滚动", "stackFromBottom" to "贴底排列",
    "overScrollMode" to "边缘回弹", "verticalScrollBarEnabled" to "竖滚动条", "horizontalScrollBarEnabled" to "横滚动条",
    "columnWidth" to "列宽", "horizontalSpacing" to "列间距", "verticalSpacing" to "行间距",
    "stretchMode" to "拉伸方式",
    "fillViewport" to "填满视口",
    "hour" to "小时", "minute" to "分钟", "is24Hour" to "24时制",
    "firstDayOfWeek" to "每周首日", "shownWeekCount" to "显示周数", "showWeekNumber" to "显示周数",
    "selectedWeekBackgroundColor" to "选中周色", "focusedMonthDateColor" to "本月颜色",
    "unfocusedMonthDateColor" to "他月颜色",
    "wrapSelectorWheel" to "循环滚动",
    "format" to "计时格式", "timeZone" to "时区", "displayChild" to "起始页码", "animateFirstView" to "首帧动画",
    "threshold" to "提示字数", "selectAllOnFocus" to "点按全选", "url" to "网址", "javaScriptEnabled" to "网页脚本",
    "maxImageSize" to "图标上限", "customSize" to "自定尺寸", "useCompatPadding" to "兼容边距",
    "dividerThickness" to "线条粗细", "dividerInsetStart" to "起始缩进", "dividerInsetEnd" to "末尾缩进",
    "cardMaxElevation" to "最大投影", "preventCornerOverlap" to "防止压角",
    "title" to "标题", "subtitle" to "副标题", "titleTextColor" to "标题颜色", "subtitleTextColor" to "副标题颜色",
    "contentInsetStart" to "起始留白", "contentInsetEnd" to "末尾留白",
    "boxBackgroundMode" to "底框样式", "boxBackgroundColor" to "底框底色", "boxStrokeColor" to "底框描边",
    "boxStrokeWidth" to "底框线宽", "boxStrokeWidthFocused" to "聚焦线宽",
    "helperText" to "帮助文字", "placeholderText" to "占位文字", "prefixText" to "前缀文字", "suffixText" to "后缀文字",
    "expandedHintEnabled" to "标签浮动", "counterEnabled" to "字数统计", "counterMaxLength" to "字数上限",
    "passwordVisibilityToggleEnabled" to "密码切换",
    "scrimColor" to "遮罩颜色", "drawerElevation" to "抽屉投影",
    "columnCount" to "列数", "rowCount" to "行数", "layout_weight" to "权重",
    "baselineAligned" to "基线对齐", "weightSum" to "权重总和", "measureWithLargestChildEnabled" to "等高测量",
    "alignmentMode" to "对齐方式", "useDefaultMargins" to "默认边距",
    "columnOrderPreserved" to "列序固定", "rowOrderPreserved" to "行序固定",
    "stretchAllColumns" to "列全拉伸", "shrinkAllColumns" to "列全压缩",
    "layout_row" to "所在行", "layout_column" to "所在列", "layout_rowSpan" to "跨行数",
    "layout_columnSpan" to "跨列数", "layout_centerInParent" to "整体居中",
    "layout_centerHorizontal" to "水平居中", "layout_centerVertical" to "垂直居中",
    "layout_alignParentTop" to "贴住顶部", "layout_alignParentBottom" to "贴住底部",
    "layout_alignParentLeft" to "贴住左侧", "layout_alignParentRight" to "贴住右侧",
    "spinnersShown" to "显示滚轮", "calendarViewShown" to "显示日历",
    "minValue" to "最小值", "maxValue" to "最大值", "value" to "当前值", "countDown" to "倒计时",
    "autoStart" to "自动开始", "format12Hour" to "12时格式", "format24Hour" to "24时格式",
    "flipInterval" to "切换间隔", "inputType" to "输入类型", "numColumns" to "列数"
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

/** 属性编辑方式：枚举用单选/多选，数值用步进，尺寸/颜色/文本分别适配。 */
internal fun property_spec_for(attr: String): property_spec = when (attr) {
    "orientation" -> property_spec(property_kind.SINGLE_CHOICE, listOf("vertical", "horizontal"))
    "layout_width", "layout_height" -> property_spec(property_kind.SIZE, SIZE_OPTIONS)
    "gravity", "layout_gravity" -> property_spec(property_kind.MULTI_CHOICE, GRAVITY_OPTIONS)
    "textStyle" -> property_spec(property_kind.SINGLE_CHOICE, listOf("normal", "bold", "italic", "bold|italic"))
    "ellipsize" -> property_spec(property_kind.SINGLE_CHOICE, listOf("none", "start", "middle", "end", "marquee"))
    "inputType" -> property_spec(property_kind.SINGLE_CHOICE, INPUT_TYPE_OPTIONS)
    "visibility" -> property_spec(property_kind.SINGLE_CHOICE, listOf("visible", "invisible", "gone"))
    // 进度条的样式决定它是圆环还是横条（运行时看着它挑控件类）
    "style" -> property_spec(property_kind.SINGLE_CHOICE, listOf("circular", "horizontal"))
    "boxBackgroundMode" -> property_spec(property_kind.SINGLE_CHOICE, listOf("filled", "outline"))
    "iconGravity" -> property_spec(property_kind.SINGLE_CHOICE, listOf("textStart", "textEnd", "start", "end", "top"))
    "choiceMode" -> property_spec(property_kind.SINGLE_CHOICE, listOf("none", "single", "multiple"))
    "overScrollMode" -> property_spec(property_kind.SINGLE_CHOICE, listOf("ifContentScrolls", "never", "always"))
    "alignmentMode" -> property_spec(property_kind.SINGLE_CHOICE, listOf("alignMargins", "alignBounds"))
    "stretchMode" -> property_spec(property_kind.SINGLE_CHOICE, listOf("columnWidth", "spacingWidth", "spacingWidthUniform", "none"))
    "autoLink" -> property_spec(property_kind.MULTI_CHOICE, listOf("web", "phone", "email", "map"))
    "showDividers" -> property_spec(property_kind.MULTI_CHOICE, listOf("beginning", "middle", "end"))
    "enabled", "singleLine", "checked", "spinnersShown", "calendarViewShown", "countDown",
    "autoStart", "layout_centerInParent", "layout_centerHorizontal", "layout_centerVertical",
    "layout_alignParentTop", "layout_alignParentBottom", "layout_alignParentLeft", "layout_alignParentRight",
    "allCaps", "includeFontPadding", "adjustViewBounds", "indeterminate", "isIndicator", "showText", "splitTrack",
    "fillViewport", "wrapSelectorWheel", "selectAllOnFocus", "is24Hour", "baselineAligned",
    "stretchAllColumns", "shrinkAllColumns", "fastScrollEnabled", "stackFromBottom",
    "checkable", "closeIconVisible", "preventCornerOverlap", "useCompatPadding",
    "singleSelection", "selectionRequired", "expandedHintEnabled", "counterEnabled", "passwordVisibilityToggleEnabled",
    "javaScriptEnabled", "textIsSelectable", "animateFirstView", "justificationMode", "showWeekNumber",
    "verticalScrollBarEnabled", "horizontalScrollBarEnabled",
    "useDefaultMargins", "columnOrderPreserved", "rowOrderPreserved", "measureWithLargestChildEnabled"
        -> property_spec(property_kind.BOOLEAN, listOf("false", "true"))
    "maxLines", "lines", "minLines" -> property_spec(property_kind.NUMBER, min = 1f, max = 30f, step = 1f)
    "numStars" -> property_spec(property_kind.NUMBER, min = 1f, max = 10f, step = 1f)
    "columnCount", "rowCount", "layout_row", "layout_column", "layout_rowSpan", "layout_columnSpan",
    "shownWeekCount", "displayChild"
        -> property_spec(property_kind.NUMBER, min = 0f, max = 12f, step = 1f)
    "threshold" -> property_spec(property_kind.NUMBER, min = 1f, max = 10f, step = 1f)
    "counterMaxLength" -> property_spec(property_kind.NUMBER, min = 1f, max = 1000f, step = 1f)
    "maxLength" -> property_spec(property_kind.NUMBER, min = 1f, max = 5000f, step = 1f)
    "hour" -> property_spec(property_kind.NUMBER, min = 0f, max = 23f, step = 1f)
    "minute" -> property_spec(property_kind.NUMBER, min = 0f, max = 59f, step = 1f)
    "firstDayOfWeek" -> property_spec(property_kind.NUMBER, min = 1f, max = 7f, step = 1f)
    "numColumns" -> property_spec(property_kind.NUMBER, min = 1f, max = 12f, step = 1f)
    "flipInterval" -> property_spec(property_kind.NUMBER, min = 100f, max = 10000f, step = 100f)
    "max", "min", "progress", "minValue", "maxValue", "value" -> property_spec(property_kind.NUMBER, min = 0f, max = 1000f, step = 1f)
    "rating" -> property_spec(property_kind.NUMBER, min = 0f, max = 5f, step = 0.5f)
    "stepSize" -> property_spec(property_kind.NUMBER, min = 0.1f, max = 1f, step = 0.1f)
    "layout_weight", "weightSum" -> property_spec(property_kind.NUMBER, min = 0f, max = 10f, step = 0.5f)
    "alpha" -> property_spec(property_kind.NUMBER, min = 0f, max = 1f, step = 0.1f)
    "letterSpacing" -> property_spec(property_kind.NUMBER, min = 0f, max = 1f, step = 0.05f)
    "padding", "paddingTop", "paddingBottom", "paddingLeft", "paddingRight",
    "columnWidth", "horizontalSpacing", "verticalSpacing",
    "switchMinWidth", "switchPadding", "thumbTextPadding",
    "iconSize", "iconPadding", "insetTop", "insetBottom", "drawablePadding",
    "chipSpacingHorizontal", "chipSpacingVertical", "contentInsetStart", "contentInsetEnd",
    "chipStrokeWidth", "boxStrokeWidth", "boxStrokeWidthFocused",
    "dividerThickness", "dividerInsetStart", "dividerInsetEnd",
    "maxImageSize", "customSize"
        -> property_spec(property_kind.DIMENSION, max = 128f)
    // 边距和最小 / 最大尺寸的上限放到一屏那么大：帧 / 相对布局里拖出来的位置动辄离边两三百 dp，
    // 按一下「+」不能把它拽回 128
    "layout_margin", "layout_marginTop", "layout_marginBottom", "layout_marginLeft", "layout_marginRight",
    "minWidth", "maxWidth", "minHeight", "maxHeight" -> property_spec(property_kind.DIMENSION, max = 1000f)
    "cornerRadius", "chipCornerRadius", "trackThickness", "dividerHeight", "indicatorSize", "indicatorInset",
    "trackCornerRadius" -> property_spec(property_kind.DIMENSION, max = 64f)
    "strokeWidth" -> property_spec(property_kind.DIMENSION, max = 32f)
    "elevation", "cardMaxElevation", "drawerElevation" -> property_spec(property_kind.DIMENSION, max = 32f)
    "lineHeight" -> property_spec(property_kind.DIMENSION, min = 0f, max = 200f)
    "textSize" -> property_spec(property_kind.DIMENSION, min = 8f, max = 72f, unit = "sp", fallback = 16f)
    "background", "textColor", "textColorHint", "trackColor", "strokeColor", "linkTextColor", "colorFilter",
    "indicatorColor", "thumbTint", "trackTint", "buttonTint", "progressTint", "progressBackgroundTint", "iconTint",
    "chipBackgroundColor", "chipStrokeColor", "boxBackgroundColor", "boxStrokeColor",
    "titleTextColor", "subtitleTextColor", "dividerColor", "scrimColor",
    "selectedWeekBackgroundColor", "focusedMonthDateColor", "unfocusedMonthDateColor"
        -> property_spec(property_kind.COLOR)
    "text", "hint", "textOn", "textOff", "helperText" -> property_spec(property_kind.MULTILINE_TEXT)
    "src", "icon", "drawableStart", "drawableEnd", "drawableTop", "drawableBottom" -> property_spec(property_kind.IMAGE)
    "scaleType" -> property_spec(property_kind.SINGLE_CHOICE, SCALE_TYPE_OPTIONS)
    "format12Hour", "format24Hour", "format", "timeZone", "url",
    "title", "subtitle", "placeholderText", "prefixText", "suffixText" -> property_spec(property_kind.TEXT)
    else -> property_spec(property_kind.TEXT)
}

/** 对齐方式的取值（gravity / layout_gravity），可以组合。start / end 是跟着文字方向走的那两头。 */
internal val GRAVITY_OPTIONS = listOf(
    "top", "bottom", "left", "right", "start", "end", "center", "center_vertical", "center_horizontal",
    "fill_horizontal", "fill_vertical"
)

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
    "textStyle" -> when (value) {
        "normal" -> "正常"; "bold" -> "加粗"; "italic" -> "斜体"; "bold|italic" -> "粗斜体"
        else -> value
    }
    "ellipsize" -> when (value) {
        "none" -> "不省略"; "start" -> "省略开头"; "middle" -> "省略中间"
        "end" -> "省略末尾"; "marquee" -> "跑马灯"
        else -> value
    }
    "style" -> when (value) {
        "circular" -> "圆环"; "horizontal" -> "横条"
        else -> value
    }
    "boxBackgroundMode" -> when (value) {
        "filled" -> "填充"; "outline" -> "描边"
        else -> value
    }
    "iconGravity" -> when (value) {
        "textStart" -> "文字左侧"; "textEnd" -> "文字右侧"
        "start" -> "贴左"; "end" -> "贴右"; "top" -> "上方"
        else -> value
    }
    "choiceMode" -> when (value) {
        "none" -> "不可选"; "single" -> "单选"; "multiple" -> "多选"
        else -> value
    }
    "overScrollMode" -> when (value) {
        "always" -> "总是"; "ifContentScrolls" -> "可滚动时"; "never" -> "从不"
        else -> value
    }
    "alignmentMode" -> when (value) {
        "alignMargins" -> "按边距"; "alignBounds" -> "按边界"
        else -> value
    }
    "stretchMode" -> when (value) {
        "columnWidth" -> "等宽列"; "spacingWidth" -> "拉开间距"; "spacingWidthUniform" -> "均匀间距"; "none" -> "不拉伸"
        else -> value
    }
    "autoLink" -> when (value) {
        "web" -> "网址"; "phone" -> "电话"; "email" -> "邮箱"; "map" -> "地址"
        else -> value
    }
    "showDividers" -> when (value) {
        "beginning" -> "开头"; "middle" -> "之间"; "end" -> "末尾"
        else -> value
    }
    "gravity", "layout_gravity" -> when (value) {
        "top" -> "顶部"; "bottom" -> "底部"; "left" -> "左侧"; "right" -> "右侧"
        "start" -> "起始边"; "end" -> "末尾边"
        "center" -> "居中"; "center_vertical" -> "垂直居中"; "center_horizontal" -> "水平居中"
        "fill_horizontal" -> "水平填满"; "fill_vertical" -> "垂直填满"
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
    "内容" to setOf(
        "text", "hint", "textOn", "textOff", "src", "icon", "url",
        "drawableStart", "drawableEnd", "drawableTop", "drawableBottom",
        "format12Hour", "format24Hour", "timeZone", "format", "prompt",
        "title", "subtitle", "helperText", "placeholderText", "prefixText", "suffixText"
    ),
    "外观" to setOf(
        "textSize", "textColor", "textColorHint", "background", "gravity", "scaleType",
        "orientation", "columnCount", "rowCount", "numColumns",
        "allCaps", "letterSpacing", "lineHeight", "includeFontPadding", "alpha", "elevation",
        "cornerRadius", "strokeWidth", "strokeColor", "textStyle",
        "style", "indicatorColor", "indicatorSize", "indicatorInset", "trackThickness", "trackColor", "trackCornerRadius",
        "thumbTint", "trackTint", "buttonTint", "progressTint", "progressBackgroundTint", "colorFilter", "linkTextColor",
        "iconGravity", "iconSize", "iconPadding", "iconTint", "insetTop", "insetBottom", "drawablePadding",
        "showText", "splitTrack", "switchMinWidth", "switchPadding", "thumbTextPadding",
        "chipBackgroundColor", "chipStrokeColor", "chipStrokeWidth", "chipCornerRadius",
        "boxBackgroundColor", "boxStrokeColor", "boxStrokeWidth", "boxStrokeWidthFocused",
        "titleTextColor", "subtitleTextColor", "dividerColor", "showDividers", "boxBackgroundMode",
        "selectedWeekBackgroundColor", "focusedMonthDateColor", "unfocusedMonthDateColor",
        "scrimColor", "alignmentMode", "useDefaultMargins", "stretchMode"
    ),
    "尺寸与位置" to setOf(
        "layout_width", "layout_height", "layout_margin", "layout_marginTop", "layout_marginBottom",
        "layout_marginLeft", "layout_marginRight", "layout_gravity", "layout_weight", "padding",
        "layout_row", "layout_column", "layout_rowSpan", "layout_columnSpan",
        "layout_centerInParent", "layout_centerHorizontal", "layout_centerVertical",
        "layout_alignParentTop", "layout_alignParentBottom", "layout_alignParentLeft", "layout_alignParentRight",
        "paddingTop", "paddingBottom", "paddingLeft", "paddingRight",
        "minWidth", "maxWidth", "minHeight", "maxHeight", "adjustViewBounds",
        "maxImageSize", "customSize", "useCompatPadding", "preventCornerOverlap", "cardMaxElevation", "drawerElevation",
        "contentInsetStart", "contentInsetEnd",
        "dividerHeight", "dividerThickness", "dividerInsetStart", "dividerInsetEnd",
        "columnWidth", "horizontalSpacing", "verticalSpacing", "chipSpacingHorizontal", "chipSpacingVertical",
        "weightSum", "baselineAligned"
    ),
    "行为" to setOf(
        "visibility", "enabled", "singleLine", "maxLines", "lines", "minLines", "inputType", "checked", "ellipsize",
        "textIsSelectable", "justificationMode", "maxLength", "autoLink", "checkable", "closeIconVisible",
        "max", "min", "progress", "numStars", "rating", "stepSize", "minValue", "maxValue", "value",
        "autoStart", "flipInterval", "displayChild", "animateFirstView",
        "spinnersShown", "calendarViewShown", "countDown",
        "indeterminate", "isIndicator", "fillViewport", "wrapSelectorWheel", "selectAllOnFocus", "is24Hour",
        "hour", "minute", "firstDayOfWeek", "shownWeekCount", "showWeekNumber", "threshold",
        "fastScrollEnabled", "stackFromBottom", "choiceMode", "overScrollMode",
        "verticalScrollBarEnabled", "horizontalScrollBarEnabled",
        "singleSelection", "selectionRequired", "expandedHintEnabled", "counterEnabled", "counterMaxLength",
        "passwordVisibilityToggleEnabled", "javaScriptEnabled",
        "measureWithLargestChildEnabled", "columnOrderPreserved", "rowOrderPreserved",
        "stretchAllColumns", "shrinkAllColumns",
        "contentDescription"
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

/**
 * 在属性面板里搜属性：按中文名、属性名（忽略大小写和下划线）匹配。空串匹配一切。
 * 已经设在组件上的「其他属性」也参与搜，所以这里不限制在清单之内。
 */
internal fun attribute_matches(attr: String, query: String): Boolean {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return true
    return (ATTR_CN[attr] ?: attr).lowercase().contains(needle) ||
        attr.lowercase().replace("_", "").contains(needle.replace("_", ""))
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
    if (tag in TEXT_TAGS) events += "text_change" to "文本变化事件"
    if (tag in setOf("CheckBox", "RadioButton", "Switch", "ToggleButton", "Chip")) {
        events += "checked_change" to "选中变化事件"
    }
    if (tag == "SeekBar" || tag == "ProgressBar") events += "progress_change" to "进度变化事件"
    if (tag == "RatingBar") events += "rating_change" to "评分变化事件"
    if (tag == "DatePicker") events += "date_change" to "日期变化事件"
    if (tag == "TimePicker") events += "time_change" to "时间变化事件"
    return events
}

internal fun tag_cn(tag: String) = TAG_CN[tag] ?: tag

/**
 * 某种组件在属性面板里能改的属性，按常用的先后排。parent_tag 是它所在容器的类型：
 * 容器特有的位置属性（权重、对齐、贴边规则）只对放在这种容器里的组件显示。
 */
internal fun attrs_for(tag: String, parent_tag: String? = null): List<String> {
    val result = COMMON_HEAD.toMutableList()
    // 容器特有的位置属性紧跟在宽高后面：放在帧布局里，「位置」比边距还常改，不能埋在一长串尺寸的最后
    parent_tag?.let { result.addAll(PARENT_ATTRS[it] ?: emptyList()) }
    result.addAll(COMMON_TAIL)
    val is_text = tag in TEXT_TAGS
    if (is_text) result.addAll(TEXT_ATTRS)
    if (tag == "EditText" || tag == "AutoCompleteTextView") result.add("inputType")
    // 行数只给能多行输入 / 显示的文本框和文本：按钮、开关上设行数没有意义
    if (tag == "TextView" || tag == "EditText" || tag == "AutoCompleteTextView") result.addAll(listOf("lines", "minLines"))
    if (tag in CONTAINERS) result.addAll(CONTAINER_EXTRA_ATTRS[tag] ?: emptyList())
    TAG_ATTRS[tag]?.let { result.addAll(it) }
    if (is_text) result.addAll(TEXT_EXTRA_ATTRS)
    if (tag == "EditText" || tag == "AutoCompleteTextView") result.add("selectAllOnFocus")
    result.addAll(COMMON_EXTRA_ATTRS)
    val hidden = HIDDEN_ATTRS[tag].orEmpty()
    return result.distinct().filter { it !in hidden }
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
        "DrawerLayout" -> { m["layout_width"] = "match_parent"; m["layout_height"] = "match_parent" }
        "CardView" -> { m["layout_width"] = "match_parent"; m["cornerRadius"] = "12dp" }
        "ChipGroup", "TextInputLayout", "Toolbar", "MaterialDivider" -> m["layout_width"] = "match_parent"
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
        "Chip" -> m["text"] = "标签"
        "Toolbar" -> m["title"] = "标题"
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
        // 一位小数说得清的就写一位，不然保留两位（字间距 0.05、权重 0.25 这种不能被四舍五入掉）
        val one_decimal = (value * 10f).roundToInt() / 10f
        if (one_decimal == value) one_decimal.toString() else {
            val two_decimals = (value * 100f).roundToInt() / 100f
            two_decimals.toString()
        }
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
