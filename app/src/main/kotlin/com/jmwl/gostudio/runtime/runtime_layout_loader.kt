package com.jmwl.gostudio.runtime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.TextUtils
import android.util.TypedValue
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.AbsListView
import android.widget.AbsSeekBar
import android.widget.Button
import android.widget.CompoundButton
import android.widget.CalendarView
import android.widget.Chronometer
import android.widget.DatePicker
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.GridLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.NumberPicker
import android.widget.RadioGroup
import android.widget.RatingBar
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Space
import android.widget.Spinner
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextClock
import android.widget.TextView
import android.widget.TimePicker
import android.widget.ToggleButton
import android.widget.ViewFlipper
import android.webkit.WebView
import androidx.appcompat.widget.SwitchCompat
import androidx.appcompat.widget.Toolbar
import androidx.cardview.widget.CardView
import androidx.core.widget.NestedScrollView
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.divider.MaterialDivider
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.BaseProgressIndicator
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textview.MaterialTextView
import java.io.File
import java.lang.reflect.Method

/**
 * 剔除 XML 注释。XML 规范禁止注释内出现 "--"，手写布局常违反并导致 KXmlParser 抛异常；
 * 注释不参与渲染，解析前整体移除；未闭合的注释按 XML 语义连同其后内容一并截断。
 */
fun strip_xml_comments(xml: String): String {
    val stripped = xml_comment_regex.replace(xml, "")
    val unclosed = stripped.indexOf("<!--")
    return if (unclosed >= 0) stripped.substring(0, unclosed) else stripped
}

private val xml_comment_regex = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))

/**
 * textStyle 的值换成 Typeface 的粗细：normal、bold、italic，可以用竖线组合（bold|italic）。
 * 不认识的写法一律按 normal 算。
 */
internal fun text_style_of(raw: String): Int {
    var style = Typeface.NORMAL
    raw.split("|", ",").forEach { part ->
        when (part.trim().lowercase()) {
            "bold" -> style = style or Typeface.BOLD
            "italic" -> style = style or Typeface.ITALIC
        }
    }
    return style
}

/** ellipsize 的值换成省略的位置；不写、写 none 或者不认识的写法都是不省略。 */
internal fun truncate_at_of(raw: String): TextUtils.TruncateAt? = when (raw.trim().lowercase()) {
    "start" -> TextUtils.TruncateAt.START
    "middle" -> TextUtils.TruncateAt.MIDDLE
    "end" -> TextUtils.TruncateAt.END
    "marquee" -> TextUtils.TruncateAt.MARQUEE
    else -> null
}

/** autoLink 的值换成链接掩码：web、email、phone、map 可以竖线组合，all 是全部。 */
internal fun link_mask_of(raw: String): Int {
    var mask = 0
    raw.split("|", ",").forEach { part ->
        when (part.trim().lowercase()) {
            "web" -> mask = mask or android.text.util.Linkify.WEB_URLS
            "email" -> mask = mask or android.text.util.Linkify.EMAIL_ADDRESSES
            "phone" -> mask = mask or android.text.util.Linkify.PHONE_NUMBERS
            "map" -> mask = mask or android.text.util.Linkify.MAP_ADDRESSES
            "all" -> mask = android.text.util.Linkify.ALL
        }
    }
    return mask
}

/** 列表的 choiceMode：none / single / multiple。 */
internal fun choice_mode_of(raw: String): Int = when (raw.trim().lowercase()) {
    "single" -> android.widget.AbsListView.CHOICE_MODE_SINGLE
    "multiple", "multi" -> android.widget.AbsListView.CHOICE_MODE_MULTIPLE
    else -> android.widget.AbsListView.CHOICE_MODE_NONE
}

/** 滚到边缘时的回弹：always / ifContentScrolls / never。 */
internal fun over_scroll_mode_of(raw: String): Int = when (raw.trim().lowercase()) {
    "always" -> View.OVER_SCROLL_ALWAYS
    "never" -> View.OVER_SCROLL_NEVER
    else -> View.OVER_SCROLL_IF_CONTENT_SCROLLS
}

/** 网格布局怎么对齐：alignBounds 按单元格边界，alignMargins（默认）扣掉边距之后对齐。 */
internal fun grid_alignment_mode_of(raw: String): Int =
    if (raw.trim().equals("alignBounds", ignoreCase = true)) GridLayout.ALIGN_BOUNDS else GridLayout.ALIGN_MARGINS

/** 网格的列怎么拉开填满宽度：columnWidth（默认）等宽列、spacingWidth 只拉开间距、spacingWidthUniform 列和间距一起拉、none 不拉。 */
internal fun grid_stretch_mode_of(raw: String): Int = when (raw.trim()) {
    "spacingWidth" -> android.widget.GridView.STRETCH_SPACING
    "spacingWidthUniform" -> android.widget.GridView.STRETCH_SPACING_UNIFORM
    "none" -> android.widget.GridView.NO_STRETCH
    else -> android.widget.GridView.STRETCH_COLUMN_WIDTH
}

/** 线性布局的分隔线画在哪几处：beginning、middle、end 可以竖线组合，不写或者 none 都不画。 */
internal fun show_dividers_of(raw: String): Int {
    var flags = 0
    raw.split("|", ",").forEach { part ->
        when (part.trim().lowercase()) {
            "beginning" -> flags = flags or android.widget.LinearLayout.SHOW_DIVIDER_BEGINNING
            "middle" -> flags = flags or android.widget.LinearLayout.SHOW_DIVIDER_MIDDLE
            "end" -> flags = flags or android.widget.LinearLayout.SHOW_DIVIDER_END
        }
    }
    return flags
}

/**
 * AndLua 风格布局加载器（移植自 AndroLua loadlayout.lua，MIT License，
 * Copyright (C) 2011 Michal Kottman / 2015-2016 Nirenr）。
 *
 * 语法与 AndLua 相同：元素名即控件类名，属性不带 android: 前缀，
 * id="tv" 会被注册到控件表，供 Go 侧直接操作。
 *
 *   <LinearLayout orientation="vertical" gravity="center" padding="24dp">
 *       <TextView id="tv" text="你好" textSize="22sp"/>
 *       <Button id="btn" text="点我"/>
 *   </LinearLayout>
 *
 * @param for_preview 给可视设计器的预览用。预览在后台线程上构建视图树，有的控件在那里
 *   建不出来（WebView、AutoCompleteTextView 构造时需要带 Looper 的线程），这时换成外观相同
 *   或相近的占位视图，见 [layout_preview_placeholder]。运行 App 时保持 false，用的都是真控件。
 */
class runtime_layout_loader(
    private val context: Context,
    private val for_preview: Boolean = false
) {

    /** 加载结果：根视图 + 按 id 索引的控件表。base_dir 用于解析 images/xxx 这类项目相对资源。 */
    private var base_dir: File? = null

    fun load(file: File, project_dir: File? = null): Result {
        base_dir = project_dir?.absoluteFile ?: file.parentFile
        val parser = Xml.newPullParser().apply { setInput(strip_xml_comments(file.readText()).reader()) }
        var event = parser.eventType
        var root: View? = null
        val views = mutableMapOf<String, View>()

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    check(root == null) { "布局根节点只能有一个" }
                    root = build_view(parser, parent = null, is_root = true, views = views)
                }
            }
            event = parser.next()
        }
        val view = root ?: error("布局为空")
        return Result(view, views)
    }

    // ---- 控件注册表：元素名 -> 构造 ----
    private val view_factories: Map<String, (Context) -> View> = mapOf(
        // 布局
        "LinearLayout" to { LinearLayout(it) },
        "FrameLayout" to { FrameLayout(it) },
        "RelativeLayout" to { RelativeLayout(it) },
        "GridLayout" to { GridLayout(it) },
        "TableLayout" to { TableLayout(it) },
        "TableRow" to { TableRow(it) },
        "RadioGroup" to { RadioGroup(it) },
        "ScrollView" to { ScrollView(it) },
        "HorizontalScrollView" to { HorizontalScrollView(it) },
        "NestedScrollView" to { NestedScrollView(it) },
        "ViewFlipper" to { ViewFlipper(it) },
        // 侧滑抽屉（material 传递依赖自带 drawerlayout）；子 view 用 layout_gravity="start"/"end" 分侧
        "DrawerLayout" to { DrawerLayout(it) },
        // 卡片、标签片、输入框容器、分隔线、工具栏、悬浮按钮：Material / AppCompat 自带的，
        // 光靠 XML 属性就能配好，不需要在代码里塞菜单或者适配器
        "CardView" to { CardView(it) },
        "Chip" to { Chip(it) },
        "ChipGroup" to { ChipGroup(it) },
        "TextInputLayout" to { TextInputLayout(it) },
        "MaterialDivider" to { MaterialDivider(it) },
        "Toolbar" to { Toolbar(it) },
        "FloatingActionButton" to { FloatingActionButton(it) },
        // 基础控件。Material 库里有 MD3 版本的用 Material 的：文本、按钮、输入框、自动补全、
        // 复选框、单选框、开关、进度指示器（宿主主题是 Theme.Material3，所以是 MD3 的外观）；
        // 没有对应版本的（图片按钮、开关按钮、拖动条等）仍是系统控件。元素名不变，布局 XML 不用改。
        // 这份注册表和打包壳里的 runtime_layout_loader 保持一致，改一处要同步另一处。
        "TextView" to { MaterialTextView(it) },
        "Button" to { MaterialButton(it) },
        "EditText" to { TextInputEditText(it) },
        "AutoCompleteTextView" to { MaterialAutoCompleteTextView(it) },
        "ImageView" to { ImageView(it) },
        "ImageButton" to { ImageButton(it) },
        "CheckBox" to { MaterialCheckBox(it) },
        "RadioButton" to { MaterialRadioButton(it) },
        "Switch" to { MaterialSwitch(it) },
        "ToggleButton" to { ToggleButton(it) },
        // 进度条是圆形指示器，默认确定态（max / progress 生效）；indeterminate="true" 变成转圈
        "ProgressBar" to { CircularProgressIndicator(it) },
        "SeekBar" to { SeekBar(it) },
        "RatingBar" to { RatingBar(it) },
        "Space" to { Space(it) },
        "View" to { View(it) },
        // 选择/展示控件
        "Spinner" to { Spinner(it) },
        "ListView" to { ListView(it) },
        "GridView" to { GridView(it) },
        "DatePicker" to { DatePicker(it) },
        "TimePicker" to { TimePicker(it) },
        "CalendarView" to { CalendarView(it) },
        "NumberPicker" to { NumberPicker(it) },
        "Chronometer" to { Chronometer(it) },
        "TextClock" to { TextClock(it) },
        "VideoView" to { runtime_video_view(it) },
        "WebView" to { WebView(it) }
    )

    // ---- 预览用的占位视图：只在 [for_preview] 时生效 ----
    // 这些控件没法在预览的后台线程上创建：WebView 和 AutoCompleteTextView 构造时都要在带 Looper
    // 的线程上建 Handler。占位视图的尺寸、边距、背景照常按布局来；控件专属的属性（url 之类）在
    // 占位视图上找不到对应的方法，会被忽略。
    private val preview_placeholders: Map<String, (Context) -> View> = mapOf(
        "WebView" to { layout_preview_placeholder(it) },
        "AutoCompleteTextView" to { EditText(it) },
        "DrawerLayout" to { FrameLayout(it) }
    )

    private fun build_view(
        parser: XmlPullParser,
        parent: ViewGroup?,
        is_root: Boolean,
        views: MutableMap<String, View>
    ): View {
        // 先读属性再建控件：个别控件的类要看着属性来定（进度条是横条还是圆环）
        val attrs = mutableMapOf<String, String>()
        for (index in 0 until parser.attributeCount) {
            attrs[parser.getAttributeName(index)] = parser.getAttributeValue(index)
        }
        val factory = (if (for_preview) preview_placeholders[parser.name] else null)
            ?: factory_for(parser.name, attrs, parent)
            ?: error("不支持的控件: ${parser.name}")
        val view = factory(context)
        // Go 设置过主题种子时给控件套 M3 动态色；未设置时是空操作，保持 Material 默认
        theme_runtime.apply_to_view(view)

        // 创建与父容器匹配的 LayoutParams（与 AndroLua 相同：默认 wrap_content，根节点 match_parent）
        val default_size = if (is_root) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        val params: ViewGroup.LayoutParams = when (parent) {
            is GridLayout -> GridLayout.LayoutParams()
            is TableRow -> TableRow.LayoutParams(default_size, default_size)
            is TableLayout -> TableLayout.LayoutParams(default_size, default_size)
            is LinearLayout -> LinearLayout.LayoutParams(default_size, default_size)
            is FrameLayout -> FrameLayout.LayoutParams(default_size, default_size)
            is Toolbar -> Toolbar.LayoutParams(default_size, default_size)
            // 标签组是流式布局，先按帧布局的参数带着边距，加进去时它会自己转成自己的那一种
            is ChipGroup -> FrameLayout.LayoutParams(default_size, default_size)
            is RelativeLayout -> RelativeLayout.LayoutParams(default_size, default_size)
            is DrawerLayout -> DrawerLayout.LayoutParams(default_size, default_size)
            else -> ViewGroup.LayoutParams(default_size, default_size)
        }

        // 先处理 layout_* 属性（需要写进 params）
        val layout_prefix = "layout_"
        attrs.filterKeys { it.startsWith(layout_prefix) }.forEach { (key, raw) ->
            apply_layout_attribute(params, key, raw, is_root, attrs)
        }

        // id 注册
        attrs["id"]?.takeIf { it.isNotBlank() }?.let { views[it] = view }

        // padding
        apply_padding(view, attrs)

        // 背景和形状：底色 / 背景图、圆角、描边一起定
        apply_shape(view, attrs)

        // 通用属性：优先显式处理常用项，其余走反射 setXxx（与 AndroLua 相同策略）
        apply_common_attributes(view, attrs)

        // 文字四周的小图标放最后：四个方向凑齐了才设
        apply_compound_drawables(view, attrs)

        view.layoutParams = params
        parent?.addView(view)

        // 递归子节点
        var event = parser.next()
        while (event != XmlPullParser.END_TAG) {
            if (event == XmlPullParser.START_TAG) {
                check(view is ViewGroup) { "${parser.name} 不能包含子控件" }
                build_view(parser, view, is_root = false, views = views)
            }
            event = parser.next()
        }
        return view
    }

    // ---- layout_* 属性 ----
    private fun apply_layout_attribute(
        params: ViewGroup.LayoutParams,
        key: String,
        raw: String,
        is_root: Boolean,
        attrs: Map<String, String>
    ) {
        when (key) {
            "layout_width" -> params.width = dimension_or_size(raw, default = ViewGroup.LayoutParams.WRAP_CONTENT, is_root = is_root)
            "layout_height" -> params.height = dimension_or_size(raw, default = ViewGroup.LayoutParams.WRAP_CONTENT, is_root = is_root)
            "layout_weight" -> (params as? LinearLayout.LayoutParams)?.weight = raw.toFloatOrNull() ?: 1f
            "layout_gravity" -> when (params) {
                is LinearLayout.LayoutParams -> params.gravity = gravity(raw)
                is FrameLayout.LayoutParams -> params.gravity = gravity(raw)
                is DrawerLayout.LayoutParams -> params.gravity = gravity(raw)
                is Toolbar.LayoutParams -> params.gravity = gravity(raw)
            }
            "layout_row" -> (params as? GridLayout.LayoutParams)?.rowSpec = grid_spec(raw, attrs["layout_rowSpan"])
            "layout_column" -> when (params) {
                is GridLayout.LayoutParams -> params.columnSpec = grid_spec(raw, attrs["layout_columnSpan"])
                is TableRow.LayoutParams -> params.column = raw.toIntOrNull() ?: 0
            }
            "layout_rowSpan" -> attrs["layout_row"]?.let { row ->
                (params as? GridLayout.LayoutParams)?.rowSpec = grid_spec(row, raw)
            }
            "layout_columnSpan" -> attrs["layout_column"]?.let { column ->
                (params as? GridLayout.LayoutParams)?.columnSpec = grid_spec(column, raw)
            }
            "layout_centerInParent" -> if (boolean(raw)) {
                (params as? RelativeLayout.LayoutParams)?.addRule(RelativeLayout.CENTER_IN_PARENT)
            }
            "layout_centerHorizontal" -> if (boolean(raw)) {
                (params as? RelativeLayout.LayoutParams)?.addRule(RelativeLayout.CENTER_HORIZONTAL)
            }
            "layout_centerVertical" -> if (boolean(raw)) {
                (params as? RelativeLayout.LayoutParams)?.addRule(RelativeLayout.CENTER_VERTICAL)
            }
            "layout_alignParentTop" -> if (boolean(raw)) {
                (params as? RelativeLayout.LayoutParams)?.addRule(RelativeLayout.ALIGN_PARENT_TOP)
            }
            "layout_alignParentBottom" -> if (boolean(raw)) {
                (params as? RelativeLayout.LayoutParams)?.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
            }
            "layout_alignParentLeft" -> if (boolean(raw)) {
                (params as? RelativeLayout.LayoutParams)?.addRule(RelativeLayout.ALIGN_PARENT_LEFT)
            }
            "layout_alignParentRight" -> if (boolean(raw)) {
                (params as? RelativeLayout.LayoutParams)?.addRule(RelativeLayout.ALIGN_PARENT_RIGHT)
            }
            "layout_margin" -> set_margins(params, raw, raw, raw, raw)
            "layout_marginLeft", "layout_marginStart" -> set_margins(params, left = raw)
            "layout_marginTop" -> set_margins(params, top = raw)
            "layout_marginRight", "layout_marginEnd" -> set_margins(params, right = raw)
            "layout_marginBottom" -> set_margins(params, bottom = raw)
        }
    }

    private fun dimension_or_size(raw: String, default: Int, is_root: Boolean): Int {
        val value = keyword_int(raw)
        if (value != null) return value
        val px = dimension(raw)
        return if (px != null) px else default
    }

    private fun grid_spec(position: String?, span: String?): GridLayout.Spec =
        GridLayout.spec(position?.toIntOrNull() ?: GridLayout.UNDEFINED, span?.toIntOrNull() ?: 1)

    private fun boolean(raw: String): Boolean = raw.equals("true", ignoreCase = true) || raw == "1"

    private fun set_margins(
        params: ViewGroup.LayoutParams,
        all: String? = null, left: String? = null, top: String? = null,
        right: String? = null, bottom: String? = null
    ) {
        if (params !is android.view.ViewGroup.MarginLayoutParams) return
        params.setMargins(
            dimension(left ?: all) ?: params.leftMargin,
            dimension(top ?: all) ?: params.topMargin,
            dimension(right ?: all) ?: params.rightMargin,
            dimension(bottom ?: all) ?: params.bottomMargin
        )
    }

    // ---- padding ----
    private fun apply_padding(view: View, attrs: Map<String, String>) {
        val all = attrs["padding"]?.let { dimension(it) }
        val left = attrs["paddingLeft"]?.let { dimension(it) } ?: all ?: view.paddingLeft
        val top = attrs["paddingTop"]?.let { dimension(it) } ?: all ?: view.paddingTop
        val right = attrs["paddingRight"]?.let { dimension(it) } ?: all ?: view.paddingRight
        val bottom = attrs["paddingBottom"]?.let { dimension(it) } ?: all ?: view.paddingBottom
        if (all != null || attrs.keys.any { it.startsWith("padding") }) {
            view.setPadding(left, top, right, bottom)
        }
    }

    // ---- 常用属性 ----
    private fun apply_common_attributes(view: View, attrs: Map<String, String>) {
        // 进度指示器在转圈状态下 setProgress 不起作用，indeterminate 要先于 progress / max 落实，
        // 否则 <ProgressBar indeterminate="false" progress="40"/> 的结果取决于属性在标签里的先后顺序
        if (view is BaseProgressIndicator<*>) {
            attrs["indeterminate"]?.let { apply_known_attribute(view, "indeterminate", it) }
        }
        attrs.forEach { (key, raw) ->
            when (key) {
                "id", "background" -> {}
                // 形状和图标在 apply_shape / apply_compound_drawables 里连同别的属性一起处理过了
                "style", "cornerRadius", "strokeWidth", "strokeColor",
                "drawableStart", "drawableEnd", "drawableLeft", "drawableRight", "drawableTop", "drawableBottom" -> {}
                "padding", "paddingLeft", "paddingTop", "paddingRight", "paddingBottom" -> {}
                "text", "hint", "textSize", "textColor", "textColorHint", "gravity",
                "orientation", "visibility", "enabled", "singleLine", "lines", "maxLines",
                "inputType", "scaleType", "src", "ellipsize", "textStyle", "url", "layout_weight",
                "checked", "max", "progress", "numStars", "rating", "stepSize",
                "numColumns", "autoStart", "flipInterval", "minValue", "maxValue", "value",
                "format12Hour", "format24Hour",
                "autoLink", "justificationMode", "maxLength", "indicatorColor",
                "buttonTint", "thumbTint", "trackTint", "progressTint", "progressBackgroundTint",
                "chipBackgroundColor", "chipStrokeColor", "javaScriptEnabled", "boxBackgroundMode",
                "dividerColor", "choiceMode", "overScrollMode", "alignmentMode", "stretchMode",
                "icon", "iconGravity", "iconTint", "showDividers", "divider" -> {
                    apply_known_attribute(view, key, raw, attrs)
                }
                else -> {
                    if (!key.startsWith("layout_")) apply_reflection_attribute(view, key, raw)
                }
            }
        }
    }

    private fun apply_known_attribute(view: View, key: String, raw: String, attrs: Map<String, String> = emptyMap()) {
        when (key) {
            "text" -> (view as? TextView)?.text = raw
            "hint" -> {
                (view as? TextView)?.hint = raw
                (view as? TextInputLayout)?.hint = raw
            }
            "inputType" -> (view as? TextView)?.inputType = input_type(raw)
            "numColumns" -> (view as? GridView)?.numColumns = raw.toIntOrNull() ?: 2
            "flipInterval" -> (view as? ViewFlipper)?.flipInterval = raw.toIntOrNull() ?: 3000
            "minValue" -> (view as? NumberPicker)?.minValue = raw.toIntOrNull() ?: 0
            "maxValue" -> (view as? NumberPicker)?.maxValue = raw.toIntOrNull() ?: 0
            "value" -> (view as? NumberPicker)?.value = raw.toIntOrNull() ?: 0
            "textSize" -> {
                val text_view = view as? TextView
                val px = dimension(raw)
                if (text_view != null && px != null) {
                    // dimension() 已换算为 px，必须按 COMPLEX_UNIT_PX 设置，避免二次按 sp 换算
                    text_view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px.toFloat())
                } else if (text_view != null) {
                    raw.toFloatOrNull()?.let { text_view.textSize = it }
                }
                // 数字选择器不是 TextView，字号得单独给它
                px?.let { (view as? NumberPicker)?.setTextSize(it.toFloat()) }
            }
            "src" -> set_local_image(view, raw)
            "scaleType" -> (view as? ImageView)?.scaleType = when (raw) {
                "center" -> ImageView.ScaleType.CENTER
                "centerCrop" -> ImageView.ScaleType.CENTER_CROP
                "centerInside" -> ImageView.ScaleType.CENTER_INSIDE
                "fitCenter" -> ImageView.ScaleType.FIT_CENTER
                "fitEnd" -> ImageView.ScaleType.FIT_END
                "fitStart" -> ImageView.ScaleType.FIT_START
                "fitXY" -> ImageView.ScaleType.FIT_XY
                else -> ImageView.ScaleType.FIT_CENTER
            }
            "textColor" -> parse_color(raw)?.let { color ->
                (view as? TextView)?.setTextColor(color)
                (view as? NumberPicker)?.setTextColor(color)
            }
            "textColorHint" -> parse_color(raw)?.let { (view as? TextView)?.setHintTextColor(it) }
            "gravity" -> {
                (view as? TextView)?.gravity = gravity(raw)
                (view as? LinearLayout)?.gravity = gravity(raw)
                (view as? Spinner)?.gravity = gravity(raw)
                (view as? GridView)?.gravity = gravity(raw)
            }
            "orientation" -> when (view) {
                // 网格布局默认是横排（和线性布局相反），方向属性对它同样生效
                is LinearLayout -> view.orientation = if (raw == "horizontal") LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                is GridLayout -> view.orientation = if (raw == "horizontal") GridLayout.HORIZONTAL else GridLayout.VERTICAL
            }
            "visibility" -> view.visibility = when (raw) {
                "visible" -> View.VISIBLE; "invisible" -> View.INVISIBLE; "gone" -> View.GONE
                else -> View.VISIBLE
            }
            "enabled" -> view.isEnabled = raw == "true"
            "singleLine" -> if (raw == "true") (view as? TextView)?.setSingleLine()
            "lines", "maxLines" -> raw.toIntOrNull()?.let { count ->
                val text_view = view as? TextView ?: return@let
                if (key == "lines") text_view.setLines(count) else text_view.maxLines = count
            }
            // 在它现有的字体上改粗细（主题给的、或者别的属性设的），不把字体本身冲掉
            "textStyle" -> (view as? TextView)?.let { text_view ->
                text_view.typeface = Typeface.create(text_view.typeface ?: Typeface.DEFAULT, text_style_of(raw))
            }
            // 文字放不下时从哪儿省略；要配合 singleLine 或 maxLines 才看得出来。不写、写 none 都是不省略
            "ellipsize" -> (view as? TextView)?.ellipsize = truncate_at_of(raw)
            "url" -> (view as? WebView)?.loadUrl(raw)
            // 文字里的链接（网址、电话、邮箱）：写了就自动变成能点的
            "autoLink" -> (view as? TextView)?.autoLinkMask = link_mask_of(raw)
            // 两端对齐：多行文字左右两边都对齐，中文长段落常用
            "justificationMode" -> (view as? TextView)?.justificationMode =
                if (boolean(raw)) android.text.Layout.JUSTIFICATION_MODE_INTER_WORD else android.text.Layout.JUSTIFICATION_MODE_NONE
            "maxLength" -> raw.toIntOrNull()?.let { (view as? TextView)?.filters = arrayOf(InputFilter.LengthFilter(it)) }
            "indicatorColor" -> parse_color(raw)?.let { (view as? BaseProgressIndicator<*>)?.setIndicatorColor(it) }
            // 下面这些颜色在控件上要的是 ColorStateList，反射兜底包不出来，这里直接包一层
            "buttonTint" -> parse_color(raw)?.let { (view as? CompoundButton)?.buttonTintList = ColorStateList.valueOf(it) }
            "thumbTint" -> parse_color(raw)?.let { color ->
                when (view) {
                    is SwitchCompat -> view.thumbTintList = ColorStateList.valueOf(color)
                    is AbsSeekBar -> view.thumbTintList = ColorStateList.valueOf(color)
                }
            }
            "trackTint" -> parse_color(raw)?.let { color ->
                when (view) {
                    is SwitchCompat -> view.setTrackTintList(ColorStateList.valueOf(color))
                }
            }
            "progressTint" -> parse_color(raw)?.let { (view as? ProgressBar)?.progressTintList = ColorStateList.valueOf(it) }
            "progressBackgroundTint" -> parse_color(raw)?.let {
                (view as? ProgressBar)?.progressBackgroundTintList = ColorStateList.valueOf(it)
            }
            "chipBackgroundColor" -> parse_color(raw)?.let { (view as? Chip)?.setChipBackgroundColor(ColorStateList.valueOf(it)) }
            "chipStrokeColor" -> parse_color(raw)?.let { (view as? Chip)?.setChipStrokeColor(ColorStateList.valueOf(it)) }
            "javaScriptEnabled" -> (view as? WebView)?.settings?.javaScriptEnabled = boolean(raw)
            "boxBackgroundMode" -> (view as? TextInputLayout)?.let { apply_box_background_mode(it, box_background_mode_of(raw), attrs) }
            "dividerColor" -> parse_color(raw)?.let { color ->
                (view as? ListView)?.divider = ColorDrawable(color)
                // 线性布局的分隔线靠图片的高度定粗细，纯色图没有高度，得合成一条有粗细的
                (view as? LinearLayout)?.let { line ->
                    val thin = context.resources.displayMetrics.density.toInt().coerceAtLeast(1)
                    line.dividerDrawable = GradientDrawable().apply { setColor(color); setSize(thin, thin) }
                }
            }
            "choiceMode" -> (view as? AbsListView)?.choiceMode = choice_mode_of(raw)
            "overScrollMode" -> view.overScrollMode = over_scroll_mode_of(raw)
            "alignmentMode" -> (view as? GridLayout)?.alignmentMode = grid_alignment_mode_of(raw)
            "stretchMode" -> (view as? GridView)?.stretchMode = grid_stretch_mode_of(raw)
            "icon" -> load_drawable(raw)?.let { (view as? MaterialButton)?.setIcon(it) }
            "iconGravity" -> (view as? MaterialButton)?.iconGravity = button_icon_gravity_of(raw)
            "iconTint" -> parse_color(raw)?.let { (view as? MaterialButton)?.iconTint = ColorStateList.valueOf(it) }
            "showDividers" -> (view as? LinearLayout)?.showDividers = show_dividers_of(raw)
            "divider" -> load_drawable(raw)?.let { drawable ->
                (view as? LinearLayout)?.dividerDrawable = drawable
                (view as? ListView)?.divider = drawable
            }
            else -> apply_reflection_attribute(view, key, raw)
        }
    }

    /** 输入框容器的底框：filled 填充、outline 描边，不写或者 none 没有底框。 */
    private fun box_background_mode_of(raw: String): Int = when (raw.trim().lowercase()) {
        "filled" -> TextInputLayout.BOX_BACKGROUND_FILLED
        "outline" -> TextInputLayout.BOX_BACKGROUND_OUTLINE
        else -> TextInputLayout.BOX_BACKGROUND_NONE
    }

    /** 按钮图标放哪儿：start / end 贴着按钮两边，textStart / textEnd 贴着文字两边，top / textTop 在上方。 */
    private fun button_icon_gravity_of(raw: String): Int = when (raw.trim()) {
        "start" -> MaterialButton.ICON_GRAVITY_START
        "end" -> MaterialButton.ICON_GRAVITY_END
        "top" -> MaterialButton.ICON_GRAVITY_TOP
        "textTop" -> MaterialButton.ICON_GRAVITY_TEXT_TOP
        "textEnd" -> MaterialButton.ICON_GRAVITY_TEXT_END
        else -> MaterialButton.ICON_GRAVITY_TEXT_START
    }

    // ---- 背景和形状 ----

    /**
     * 背景和形状，对所有组件都管用：
     * - background 可以是颜色（#RRGGBB），也可以是项目里的图片（images/bg.png，铺满整个组件）；
     * - cornerRadius 是圆角，strokeWidth / strokeColor 是描边；
     * - 自己会画形状的控件（按钮、卡片、标签片、悬浮按钮）交给它们自己的方法，圆角、涟漪、投影都还在；
     * - 别的控件：写了底色或者描边就合成一张图当背景；写了圆角就让控件按圆角裁掉超出的内容，
     *   图片和子组件跟着变圆。只写圆角、没写底色时不动它原有的背景。
     */
    private fun apply_shape(view: View, attrs: Map<String, String>) {
        val background = attrs["background"]
        val color = background?.let(::parse_color)
        val corner = attrs["cornerRadius"]?.let(::dimension) ?: 0
        val stroke = attrs["strokeWidth"]?.let(::dimension) ?: 0
        val stroke_color = attrs["strokeColor"]?.let(::parse_color)
        val has_stroke = stroke > 0 && stroke_color != null

        when {
            view is CardView -> {
                color?.let { view.setCardBackgroundColor(it) }
                if (corner > 0) view.radius = corner.toFloat()
            }
            // 标签片的形状归 chipBackgroundColor / chipStrokeColor 这些属性管
            view is Chip -> Unit
            view is FloatingActionButton -> {
                color?.let { view.backgroundTintList = ColorStateList.valueOf(it) }
                // 悬浮按钮的圆角走它的形状模型（默认是圆形；写了 cornerRadius 就变成这么圆的圆角矩形）
                if (corner > 0) {
                    view.shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCornerSizes(corner.toFloat()).build()
                }
            }
            view is MaterialButton -> {
                // setBackgroundColor 被 MaterialButton 重写过：底色落在它自己的形状上，圆角和涟漪都还在
                color?.let { view.setBackgroundColor(it) }
                if (corner > 0) view.cornerRadius = corner
                if (stroke > 0) view.strokeWidth = stroke
                stroke_color?.let { view.strokeColor = ColorStateList.valueOf(it) }
            }
            else -> {
                val image = if (color == null && background != null) load_drawable(background) else null
                when {
                    image != null -> view.background = image
                    // 只有底色：照旧直接设颜色，视频这类只认纯色背景的控件也稳
                    color != null && corner == 0 && !has_stroke -> view.setBackgroundColor(color)
                    color != null || has_stroke -> view.background = GradientDrawable().apply {
                        setColor(color ?: Color.TRANSPARENT)
                        if (corner > 0) cornerRadius = corner.toFloat()
                        if (has_stroke) setStroke(stroke, stroke_color)
                    }
                    // 不是颜色也不是项目里的图片（资源引用之类）：按没写处理，保持以前的行为
                    background != null -> view.setBackgroundResource(android_resource(background))
                }
                if (corner > 0) clip_to_rounded_rect(view, corner)
            }
        }
    }

    /** 让控件按圆角矩形裁剪：超出圆角的内容（图片、子组件）不再画出来，投影也跟着是圆的。 */
    private fun clip_to_rounded_rect(view: View, radius: Int) {
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius.toFloat())
            }
        }
        view.clipToOutline = true
    }

    /** 项目里的图片做成 Drawable，路径和 src 一样按项目目录找；找不到或者解不出来返回 null。 */
    private fun load_drawable(path: String): Drawable? {
        val raw_file = File(path.removePrefix("./"))
        val file = if (raw_file.isAbsolute) raw_file else File(base_dir ?: context.filesDir, raw_file.path)
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        return BitmapDrawable(context.resources, bitmap)
    }

    /** 文字四周的小图标：drawableStart / drawableEnd / drawableTop / drawableBottom（左右也认 drawableLeft / drawableRight）。 */
    private fun apply_compound_drawables(view: View, attrs: Map<String, String>) {
        val text_view = view as? TextView ?: return
        val start = attrs["drawableStart"] ?: attrs["drawableLeft"]
        val end = attrs["drawableEnd"] ?: attrs["drawableRight"]
        val top = attrs["drawableTop"]
        val bottom = attrs["drawableBottom"]
        if (start == null && end == null && top == null && bottom == null) return
        text_view.setCompoundDrawablesRelativeWithIntrinsicBounds(
            start?.let(::load_drawable), top?.let(::load_drawable), end?.let(::load_drawable), bottom?.let(::load_drawable)
        )
    }

    /**
     * 看着属性挑控件类：
     * - 进度条写 style="horizontal" 时是横条，不写是圆环；
     * - 放在输入框容器里的输入框套配套的样式（填充式 / 描边式）：去掉它自己的下划线，留出底框里的内边距。
     * 别的控件都查注册表。
     */
    private fun factory_for(tag: String, attrs: Map<String, String>, parent: ViewGroup?): ((Context) -> View)? = when {
        tag == "ProgressBar" && attrs["style"] == "horizontal" -> {
            { LinearProgressIndicator(it) }
        }
        tag == "EditText" && parent is TextInputLayout -> {
            val style = if (parent.boxBackgroundMode == TextInputLayout.BOX_BACKGROUND_OUTLINE) {
                com.google.android.material.R.style.Widget_Material3_TextInputEditText_OutlinedBox
            } else {
                com.google.android.material.R.style.Widget_Material3_TextInputEditText_FilledBox
            }
            { EditText(it, null, 0, style) }
        }
        else -> view_factories[tag]
    }

    /**
     * 输入框容器的底框。主题默认给的是填充式；描边那一套（描边颜色、粗细、圆角、透明底）写在样式里，
     * 单把模式改成描边时它们是透明和 0，等于没画。所以按 [mode] 把描边底框该有的默认值补上；
     * 布局里自己写了的（[attrs] 里有）不碰，后面的属性照常生效。
     */
    private fun apply_box_background_mode(layout: TextInputLayout, mode: Int, attrs: Map<String, String>) {
        layout.boxBackgroundMode = mode
        if (mode != TextInputLayout.BOX_BACKGROUND_OUTLINE) return
        val density = context.resources.displayMetrics.density
        val corner = 4 * density
        layout.setBoxCornerRadii(corner, corner, corner, corner)
        if ("boxBackgroundColor" !in attrs) layout.boxBackgroundColor = Color.TRANSPARENT
        if ("boxStrokeColor" !in attrs) {
            layout.boxStrokeColor = MaterialColors.getColor(layout, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        }
        if ("boxStrokeWidth" !in attrs) layout.boxStrokeWidth = density.toInt().coerceAtLeast(1)
        if ("boxStrokeWidthFocused" !in attrs) layout.boxStrokeWidthFocused = (2 * density).toInt().coerceAtLeast(1)
    }

    /** AndroLua 的兜底策略：属性名首字母大写后调用 setXxx。 */
    private fun apply_reflection_attribute(view: View, key: String, raw: String) {
        val method_name = "set" + key.replaceFirstChar { it.uppercase() }
        val candidates = view.javaClass.methods.filter { it.name == method_name && it.parameterCount == 1 }
        for (method: Method in candidates) {
            val value = coerce(method.parameterTypes[0], raw) ?: continue
            runCatching { method.invoke(view, value); return }
        }
    }

    private fun coerce(target: Class<*>, raw: String): Any? {
        return when {
            target == java.lang.CharSequence::class.java || target == String::class.java ||
                target == java.lang.String::class.java || target == CharSequence::class.java -> raw
            target == Int::class.java || target == java.lang.Integer::class.java ->
                keyword_int(raw) ?: dimension(raw) ?: parse_color(raw) ?: raw.toIntOrNull()
            target == Float::class.java || target == java.lang.Float::class.java ->
                dimension(raw)?.toFloat() ?: raw.toFloatOrNull()
            target == Boolean::class.java || target == java.lang.Boolean::class.java ->
                raw == "true"
            else -> null
        }
    }

    private fun input_type(raw: String): Int = when (raw) {
        "text" -> android.text.InputType.TYPE_CLASS_TEXT
        "textMultiLine" -> android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        "textPassword" -> android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        "number" -> android.text.InputType.TYPE_CLASS_NUMBER
        "numberDecimal" -> android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        "phone" -> android.text.InputType.TYPE_CLASS_PHONE
        else -> android.text.InputType.TYPE_CLASS_TEXT
    }

    // ---- 值解析（对应 AndroLua 的 checkValue / toint 表）----
    private val keyword_table: Map<String, Int> = mapOf(
        "wrap_content" to -2, "wrap" to -2,
        "match_parent" to -1, "match" to -1, "fill_parent" to -1, "fill" to -1,
        "vertical" to 1, "horizontal" to 0,
        // gravity
        "center" to Gravity.CENTER, "center_horizontal" to Gravity.CENTER_HORIZONTAL,
        "center_vertical" to Gravity.CENTER_VERTICAL, "left" to Gravity.LEFT,
        "right" to Gravity.RIGHT, "top" to Gravity.TOP, "bottom" to Gravity.BOTTOM,
        "start" to Gravity.START, "end" to Gravity.END,
        "fill_horizontal" to Gravity.FILL_HORIZONTAL, "fill_vertical" to Gravity.FILL_VERTICAL,
        // visibility
        "visible" to 0, "invisible" to 4, "gone" to 8,
        "true" to 1, "false" to 0
    )

    private fun keyword_int(raw: String): Int? {
        var result = 0
        var matched = false
        raw.split("|").forEach { part ->
            val value = keyword_table[part.trim()] ?: return@forEach
            result = result or value
            matched = true
        }
        return if (matched) result else null
    }

    private fun gravity(raw: String): Int = keyword_int(raw) ?: Gravity.NO_GRAVITY

    /** "16dp" / "18sp" / "10px" -> px（AndroLua: TypedValue.applyDimension）。 */
    private fun dimension(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("^(-?[\\d.]+)(px|dp|sp|pt|in|mm)$").find(raw.trim()) ?: return null
        val number = match.groupValues[1].toFloatOrNull() ?: return null
        val unit = when (match.groupValues[2]) {
            "px" -> TypedValue.COMPLEX_UNIT_PX
            "dp" -> TypedValue.COMPLEX_UNIT_DIP
            "sp" -> TypedValue.COMPLEX_UNIT_SP
            "pt" -> TypedValue.COMPLEX_UNIT_PT
            "in" -> TypedValue.COMPLEX_UNIT_IN
            "mm" -> TypedValue.COMPLEX_UNIT_MM
            else -> return null
        }
        return TypedValue.applyDimension(unit, number, context.resources.displayMetrics).toInt()
    }

    /** "#RGB" / "#RRGGBB" / "#AARRGGBB"。 */
    private fun parse_color(raw: String): Int? {
        if (!raw.startsWith("#")) return null
        return runCatching { Color.parseColor(raw) }.getOrNull()
    }

    /** android.R.attr.xxx 之类的资源引用，先不支持资源引用，返回 0。 */
    /** 支持 src="images/a.png"；也支持绝对路径。 */
    private fun set_local_image(view: View, raw: String) {
        val image_view = view as? ImageView ?: return
        val raw_file = File(raw.removePrefix("./"))
        val image_file = if (raw_file.isAbsolute) raw_file else File(base_dir ?: context.filesDir, raw_file.path)
        if (!image_file.isFile) return
        val bitmap = BitmapFactory.decodeFile(image_file.absolutePath) ?: return
        image_view.setImageBitmap(bitmap)
    }

    private fun android_resource(raw: String): Int = 0

    data class Result(val root: View, val views: Map<String, View>)
}

/**
 * 预览里顶替 WebView 的空视图。底色和没加载内容的 WebView 一样是白色，
 * 布局里写了 background 就以布局为准。
 */
class layout_preview_placeholder(context: Context) : View(context) {
    init {
        setBackgroundColor(Color.WHITE)
    }
}
