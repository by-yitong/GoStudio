package com.gostudio.appui.runtime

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

fun strip_xml_comments(xml: String): String {
    val stripped = xml_comment_regex.replace(xml, "")
    val unclosed = stripped.indexOf("<!--")
    return if (unclosed >= 0) stripped.substring(0, unclosed) else stripped
}

private val xml_comment_regex = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))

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

internal fun truncate_at_of(raw: String): TextUtils.TruncateAt? = when (raw.trim().lowercase()) {
    "start" -> TextUtils.TruncateAt.START
    "middle" -> TextUtils.TruncateAt.MIDDLE
    "end" -> TextUtils.TruncateAt.END
    "marquee" -> TextUtils.TruncateAt.MARQUEE
    else -> null
}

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

internal fun choice_mode_of(raw: String): Int = when (raw.trim().lowercase()) {
    "single" -> android.widget.AbsListView.CHOICE_MODE_SINGLE
    "multiple", "multi" -> android.widget.AbsListView.CHOICE_MODE_MULTIPLE
    else -> android.widget.AbsListView.CHOICE_MODE_NONE
}

internal fun over_scroll_mode_of(raw: String): Int = when (raw.trim().lowercase()) {
    "always" -> View.OVER_SCROLL_ALWAYS
    "never" -> View.OVER_SCROLL_NEVER
    else -> View.OVER_SCROLL_IF_CONTENT_SCROLLS
}

internal fun grid_alignment_mode_of(raw: String): Int =
    if (raw.trim().equals("alignBounds", ignoreCase = true)) GridLayout.ALIGN_BOUNDS else GridLayout.ALIGN_MARGINS

internal fun grid_stretch_mode_of(raw: String): Int = when (raw.trim()) {
    "spacingWidth" -> android.widget.GridView.STRETCH_SPACING
    "spacingWidthUniform" -> android.widget.GridView.STRETCH_SPACING_UNIFORM
    "none" -> android.widget.GridView.NO_STRETCH
    else -> android.widget.GridView.STRETCH_COLUMN_WIDTH
}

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

class runtime_layout_loader(
    private val context: Context,
    private val for_preview: Boolean = false
) {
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

    private val view_factories: Map<String, (Context) -> View> = mapOf(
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

        "DrawerLayout" to { DrawerLayout(it) },

        "CardView" to { CardView(it) },
        "Chip" to { Chip(it) },
        "ChipGroup" to { ChipGroup(it) },
        "TextInputLayout" to { TextInputLayout(it) },
        "MaterialDivider" to { MaterialDivider(it) },
        "Toolbar" to { Toolbar(it) },
        "FloatingActionButton" to { FloatingActionButton(it) },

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

        "ProgressBar" to { CircularProgressIndicator(it) },
        "SeekBar" to { SeekBar(it) },
        "RatingBar" to { RatingBar(it) },
        "Space" to { Space(it) },
        "View" to { View(it) },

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
        "WebView" to { WebView(it) },
        "StatusBarSpacer" to { status_bar_spacer(it) },
        "NavigationBarSpacer" to { navigation_bar_spacer(it) }
    )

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
        val attrs = mutableMapOf<String, String>()
        for (index in 0 until parser.attributeCount) {
            attrs[parser.getAttributeName(index)] = parser.getAttributeValue(index)
        }
        val factory = (if (for_preview) preview_placeholders[parser.name] else null)
            ?: factory_for(parser.name, attrs, parent)
            ?: error("不支持的控件: ${parser.name}")
        val view = factory(context)
        if (view is WebView) setup_web_view(view)

        theme_runtime.apply_to_view(view)

        val default_size = if (is_root) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        val params: ViewGroup.LayoutParams = when (parent) {
            is GridLayout -> GridLayout.LayoutParams()
            is TableRow -> TableRow.LayoutParams(default_size, default_size)
            is TableLayout -> TableLayout.LayoutParams(default_size, default_size)
            is LinearLayout -> LinearLayout.LayoutParams(default_size, default_size)
            is FrameLayout -> FrameLayout.LayoutParams(default_size, default_size)
            is Toolbar -> Toolbar.LayoutParams(default_size, default_size)

            is ChipGroup -> FrameLayout.LayoutParams(default_size, default_size)
            is RelativeLayout -> RelativeLayout.LayoutParams(default_size, default_size)
            is DrawerLayout -> DrawerLayout.LayoutParams(default_size, default_size)
            else -> ViewGroup.LayoutParams(default_size, default_size)
        }

        val layout_prefix = "layout_"
        attrs.filterKeys { it.startsWith(layout_prefix) }.forEach { (key, raw) ->
            apply_layout_attribute(params, key, raw, is_root, attrs)
        }

        attrs["id"]?.takeIf { it.isNotBlank() }?.let { views[it] = view }

        apply_padding(view, attrs)

        apply_shape(view, attrs)

        apply_common_attributes(view, attrs)

        apply_compound_drawables(view, attrs)

        view.layoutParams = params
        parent?.addView(view)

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

    private fun apply_common_attributes(view: View, attrs: Map<String, String>) {
        if (view is BaseProgressIndicator<*>) {
            attrs["indeterminate"]?.let { apply_known_attribute(view, "indeterminate", it) }
        }
        attrs.forEach { (key, raw) ->
            when (key) {
                "id", "background" -> {}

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
                    text_view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px.toFloat())
                } else if (text_view != null) {
                    raw.toFloatOrNull()?.let { text_view.textSize = it }
                }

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

            "textStyle" -> (view as? TextView)?.let { text_view ->
                text_view.typeface = Typeface.create(text_view.typeface ?: Typeface.DEFAULT, text_style_of(raw))
            }

            "ellipsize" -> (view as? TextView)?.ellipsize = truncate_at_of(raw)
            "url" -> (view as? WebView)?.loadUrl(raw)

            "autoLink" -> (view as? TextView)?.autoLinkMask = link_mask_of(raw)

            "justificationMode" -> (view as? TextView)?.justificationMode =
                if (boolean(raw)) android.text.Layout.JUSTIFICATION_MODE_INTER_WORD else android.text.Layout.JUSTIFICATION_MODE_NONE
            "maxLength" -> raw.toIntOrNull()?.let { (view as? TextView)?.filters = arrayOf(InputFilter.LengthFilter(it)) }
            "indicatorColor" -> parse_color(raw)?.let { (view as? BaseProgressIndicator<*>)?.setIndicatorColor(it) }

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

    private fun box_background_mode_of(raw: String): Int = when (raw.trim().lowercase()) {
        "filled" -> TextInputLayout.BOX_BACKGROUND_FILLED
        "outline" -> TextInputLayout.BOX_BACKGROUND_OUTLINE
        else -> TextInputLayout.BOX_BACKGROUND_NONE
    }

    private fun button_icon_gravity_of(raw: String): Int = when (raw.trim()) {
        "start" -> MaterialButton.ICON_GRAVITY_START
        "end" -> MaterialButton.ICON_GRAVITY_END
        "top" -> MaterialButton.ICON_GRAVITY_TOP
        "textTop" -> MaterialButton.ICON_GRAVITY_TEXT_TOP
        "textEnd" -> MaterialButton.ICON_GRAVITY_TEXT_END
        else -> MaterialButton.ICON_GRAVITY_TEXT_START
    }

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

            view is Chip -> Unit
            view is FloatingActionButton -> {
                color?.let { view.backgroundTintList = ColorStateList.valueOf(it) }

                if (corner > 0) {
                    view.shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCornerSizes(corner.toFloat()).build()
                }
            }
            view is MaterialButton -> {
                color?.let {
                    view.setBackgroundColor(it)
                    if (!attrs.containsKey("textColor")) view.setTextColor(ColorStateList.valueOf(text_color_on(it)))
                }
                if (corner > 0) view.cornerRadius = corner
                if (stroke > 0) view.strokeWidth = stroke
                stroke_color?.let { view.strokeColor = ColorStateList.valueOf(it) }
            }
            else -> {
                val image = if (color == null && background != null) load_drawable(background) else null
                when {
                    image != null -> view.background = image

                    color != null && corner == 0 && !has_stroke -> view.setBackgroundColor(color)
                    color != null || has_stroke -> view.background = GradientDrawable().apply {
                        setColor(color ?: Color.TRANSPARENT)
                        if (corner > 0) cornerRadius = corner.toFloat()
                        if (has_stroke) setStroke(stroke, stroke_color)
                    }

                    background != null -> view.setBackgroundResource(android_resource(background))
                }
                if (corner > 0) clip_to_rounded_rect(view, corner)
            }
        }
    }

    private fun clip_to_rounded_rect(view: View, radius: Int) {
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius.toFloat())
            }
        }
        view.clipToOutline = true
    }

    private fun load_drawable(path: String): Drawable? {
        val raw_file = File(path.removePrefix("./"))
        val file = if (raw_file.isAbsolute) raw_file else File(base_dir ?: context.filesDir, raw_file.path)
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        return BitmapDrawable(context.resources, bitmap)
    }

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

    private val keyword_table: Map<String, Int> = mapOf(
        "wrap_content" to -2, "wrap" to -2,
        "match_parent" to -1, "match" to -1, "fill_parent" to -1, "fill" to -1,
        "vertical" to 1, "horizontal" to 0,

        "center" to Gravity.CENTER, "center_horizontal" to Gravity.CENTER_HORIZONTAL,
        "center_vertical" to Gravity.CENTER_VERTICAL, "left" to Gravity.LEFT,
        "right" to Gravity.RIGHT, "top" to Gravity.TOP, "bottom" to Gravity.BOTTOM,
        "start" to Gravity.START, "end" to Gravity.END,
        "fill_horizontal" to Gravity.FILL_HORIZONTAL, "fill_vertical" to Gravity.FILL_VERTICAL,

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

    private fun parse_color(raw: String): Int? {
        if (!raw.startsWith("#")) return null
        return runCatching { Color.parseColor(raw) }.getOrNull()
    }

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

class layout_preview_placeholder(context: Context) : View(context) {
    init {
        setBackgroundColor(Color.WHITE)
    }
}

internal fun status_bar_spacer(context: Context): View = runtime_system_bar_spacer(context, true)

internal fun navigation_bar_spacer(context: Context): View = runtime_system_bar_spacer(context, false)

class runtime_system_bar_spacer(context: Context, private val status_bar: Boolean) : View(context) {
    private var bar_px = ((if (status_bar) 24 else 48) * resources.displayMetrics.density).toInt()

    override fun onApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
        val px = if (android.os.Build.VERSION.SDK_INT >= 30) {
            val type = if (status_bar) android.view.WindowInsets.Type.statusBars() else android.view.WindowInsets.Type.navigationBars()
            val bars = insets.getInsets(type)
            if (status_bar) bars.top else bars.bottom
        } else if (status_bar) {
            insets.systemWindowInsetTop
        } else {
            insets.systemWindowInsetBottom
        }
        if (px > 0 && px != bar_px) {
            bar_px = px
            requestLayout()
        }
        return insets
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val exact = View.MeasureSpec.getMode(widthMeasureSpec) == View.MeasureSpec.EXACTLY
        val width = if (exact) View.MeasureSpec.getSize(widthMeasureSpec) else 0
        val height = if (View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.EXACTLY) View.MeasureSpec.getSize(heightMeasureSpec) else bar_px
        setMeasuredDimension(width, height)
    }
}

internal fun text_color_on(background: Int): Int {
    val red = (background shr 16) and 0xFF
    val green = (background shr 8) and 0xFF
    val blue = background and 0xFF
    val luminance = (299 * red + 587 * green + 114 * blue) / 255000.0
    return if (luminance > 0.5) 0xE1000000.toInt() else 0xFFFFFFFF.toInt()
}
