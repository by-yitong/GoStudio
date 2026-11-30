package com.jmwl.gostudio.designer

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

/**
 * 属性面板里每种组件列哪些属性。漏了的用户会以为设计器不支持（「图片怎么没法限制最大宽度」），
 * 列了运行时不认的又会设了没反应，所以两头都钉住。
 */
class designer_attribute_catalog_test {

    private val tags = WIDGET_TAGS + LAYOUT_TAGS

    @Test
    fun `every attribute the panel offers has a label and a section of its own`() {
        val parents = listOf<String?>(null) + LAYOUT_TAGS
        tags.forEach { tag ->
            parents.forEach { parent ->
                val attrs = attrs_for(tag, parent)
                assertWithMessage("$tag in $parent lists the same attribute twice").that(attrs.toSet()).hasSize(attrs.size)
                attrs.forEach { attr ->
                    assertWithMessage("$attr ($tag) has no chinese label").that(ATTR_CN).containsKey(attr)
                }
                val grouped = property_groups_for(attrs).flatMap { it.attrs }
                // 分段会重排（内容、外观、尺寸与位置、行为），但一个属性都不能丢、也不能重复
                assertWithMessage("$tag in $parent: grouping dropped or duplicated attributes")
                    .that(grouped).containsExactlyElementsIn(attrs.filter { it != "id" })
                // 同一段里面还是按清单的先后排
                val sections = property_groups_for(attrs)
                sections.forEach { section ->
                    assertWithMessage("$tag in $parent: ${section.title} changed the order")
                        .that(section.attrs).containsExactlyElementsIn(attrs.filter { it in section.attrs }).inOrder()
                }
                assertWithMessage("$tag in $parent falls into the catch-all section")
                    .that(property_groups_for(attrs).map { it.title }).doesNotContain("其他属性")
            }
        }
    }

    @Test
    fun `every component can set its padding per side, opacity and shadow`() {
        // 标签片的内边距由它自己的 chip 属性管，不给通用的那四项
        tags.filter { it != "Chip" }.forEach { tag ->
            assertThat(attrs_for(tag, "LinearLayout")).containsAtLeast("paddingLeft", "paddingTop", "paddingRight", "paddingBottom", "alpha", "elevation")
        }
        assertThat(attrs_for("Chip", "ChipGroup")).containsAtLeast("alpha", "elevation")
        assertThat(property_spec_for("alpha").max).isEqualTo(1f)
        assertThat(property_spec_for("alpha").kind).isEqualTo(property_kind.NUMBER)
        assertThat(property_spec_for("paddingLeft").kind).isEqualTo(property_kind.DIMENSION)
        assertThat(property_spec_for("elevation").kind).isEqualTo(property_kind.DIMENSION)
    }

    @Test
    fun `text components get typography and size limits, plain views do not get text attributes`() {
        val text = attrs_for("TextView", "LinearLayout")
        assertThat(text).containsAtLeast("allCaps", "letterSpacing", "lineHeight", "includeFontPadding", "lines", "minLines")
        assertThat(text).containsAtLeast("minWidth", "maxWidth", "minHeight", "maxHeight")
        assertThat(attrs_for("Button", "LinearLayout")).containsAtLeast("allCaps", "cornerRadius")
        assertThat(attrs_for("Button", "LinearLayout")).doesNotContain("lines")
        assertThat(attrs_for("EditText", "LinearLayout")).containsAtLeast("inputType", "selectAllOnFocus", "maxLines")
        assertThat(attrs_for("View", "LinearLayout")).containsNoneOf("text", "hint", "gravity", "allCaps")
    }

    @Test
    fun `each widget exposes what it is good for`() {
        assertThat(attrs_for("ImageView", "FrameLayout")).containsAtLeast("src", "scaleType", "adjustViewBounds", "maxWidth", "maxHeight", "layout_gravity")
        assertThat(attrs_for("ProgressBar", "LinearLayout")).containsAtLeast("indeterminate", "trackThickness", "trackColor")
        assertThat(attrs_for("SeekBar", "LinearLayout")).containsAtLeast("max", "progress")
        assertThat(attrs_for("RatingBar", "LinearLayout")).contains("isIndicator")
        assertThat(attrs_for("Switch", "LinearLayout")).containsAtLeast("checked", "textOn", "textOff", "showText", "splitTrack")
        assertThat(attrs_for("ToggleButton", "LinearLayout")).contains("checked")
        assertThat(attrs_for("Spinner", "LinearLayout")).contains("prompt")
        assertThat(attrs_for("ListView", "LinearLayout")).containsAtLeast("dividerHeight", "fastScrollEnabled", "stackFromBottom")
        assertThat(attrs_for("GridView", "LinearLayout")).containsAtLeast("numColumns", "columnWidth", "horizontalSpacing", "verticalSpacing")
        listOf("ScrollView", "HorizontalScrollView", "NestedScrollView").forEach {
            assertThat(attrs_for(it, "LinearLayout")).contains("fillViewport")
        }
        assertThat(attrs_for("DatePicker", "LinearLayout")).containsAtLeast("spinnersShown", "calendarViewShown")
        assertThat(attrs_for("TimePicker", "LinearLayout")).containsAtLeast("hour", "minute", "is24Hour")
        assertThat(attrs_for("CalendarView", "LinearLayout")).containsAtLeast("firstDayOfWeek", "shownWeekCount")
        assertThat(attrs_for("NumberPicker", "LinearLayout")).contains("wrapSelectorWheel")
        assertThat(attrs_for("Chronometer", "LinearLayout")).containsAtLeast("countDown", "autoStart", "format")
        assertThat(attrs_for("TextClock", "LinearLayout")).containsAtLeast("format12Hour", "format24Hour", "timeZone")
        assertThat(attrs_for("ViewFlipper", "LinearLayout")).containsAtLeast("autoStart", "flipInterval", "displayChild")
        assertThat(attrs_for("AutoCompleteTextView", "LinearLayout")).containsAtLeast("threshold", "inputType")
    }

    @Test
    fun `layouts expose their own knobs`() {
        assertThat(attrs_for("LinearLayout")).containsAtLeast("orientation", "gravity", "baselineAligned", "weightSum")
        assertThat(attrs_for("RelativeLayout")).contains("gravity")
        assertThat(attrs_for("TableLayout")).containsAtLeast("stretchAllColumns", "shrinkAllColumns")
        assertThat(attrs_for("TableRow")).contains("gravity")
        // 放在表格行里的组件才有权重和位置可设
        assertThat(attrs_for("TextView", "TableRow")).containsAtLeast("layout_weight", "layout_gravity")
        assertThat(attrs_for("GridLayout")).containsAtLeast("orientation", "columnCount", "rowCount")
        // 容器自己的属性只给容器
        assertThat(attrs_for("Button")).doesNotContain("orientation")
        assertThat(attrs_for("Button", "ScrollView")).contains("layout_gravity")
    }

    @Test
    fun `where a component sits in its parent comes right after its size`() {
        assertThat(attrs_for("Button", "FrameLayout").take(4))
            .containsExactly("id", "layout_width", "layout_height", "layout_gravity").inOrder()
        assertThat(attrs_for("TextView", "LinearLayout").take(5))
            .containsExactly("id", "layout_width", "layout_height", "layout_weight", "layout_gravity").inOrder()
        // 没有容器特有的位置属性时，宽高后面接的就是边距
        assertThat(attrs_for("Button", null).take(4))
            .containsExactly("id", "layout_width", "layout_height", "layout_margin").inOrder()
    }

    @Test
    fun `every component the palette lists can be built by the runtime and nothing is left out`() {
        val registry = registry_tags(File("src/main/kotlin/com/jmwl/gostudio/runtime/runtime_layout_loader.kt"))
        val shell_registry = registry_tags(File("../shell/src/main/kotlin/com/jmwl/gostudio/shell/runtime_layout_loader.kt"))
        val palette = WIDGET_TAGS + LAYOUT_TAGS

        assertThat(registry).isNotEmpty()
        assertThat(shell_registry).isEqualTo(registry)
        // 组件栏里的每一种，运行时都建得出来；运行时建得出来的也都摆进了组件栏
        assertThat(palette.filter { it !in registry }).isEmpty()
        assertThat(registry.filter { it !in palette }).isEmpty()
        // 组件和布局两边不重样，清单和标签表是同一批
        assertThat(palette).containsNoDuplicates()
        assertThat(PALETTE_WIDGET_ORDER + PALETTE_LAYOUT_ORDER).containsExactlyElementsIn(palette)
        // 每种都有中文名和一句图标之外能搜的拼音
        palette.forEach { tag ->
            assertWithMessage("$tag 没有中文名").that(tag_cn(tag)).isNotEqualTo(tag)
            assertWithMessage("$tag 没有配搜索拼音").that(PALETTE_PINYIN).containsKey(tag)
            assertWithMessage("$tag 没有图标").that(designer_tag_icon(tag)).isNotNull()
        }
    }

    @Test
    fun `the components added later offer what they are good for`() {
        assertThat(attrs_for("CardView", "FrameLayout")).containsAtLeast("cornerRadius", "background", "cardMaxElevation", "layout_gravity")
        assertThat(attrs_for("Chip", "ChipGroup")).containsAtLeast("text", "checkable", "chipBackgroundColor", "chipStrokeColor", "chipCornerRadius")
        // 标签片的底色和形状归 chip 开头的属性管，通用的那几项不能出现
        assertThat(attrs_for("Chip", "ChipGroup")).containsNoneOf("background", "strokeColor", "padding")
        assertThat(attrs_for("ChipGroup")).containsAtLeast("singleSelection", "selectionRequired", "chipSpacingHorizontal")
        assertThat(attrs_for("Toolbar")).containsAtLeast("title", "subtitle", "titleTextColor")
        assertThat(attrs_for("Button", "Toolbar")).contains("layout_gravity")
        assertThat(attrs_for("TextInputLayout")).containsAtLeast("hint", "boxBackgroundMode", "boxStrokeColor", "helperText")
        assertThat(attrs_for("TextInputLayout")).doesNotContain("cornerRadius")
        assertThat(attrs_for("FloatingActionButton", "FrameLayout")).containsAtLeast("src", "cornerRadius", "background", "layout_gravity")
        assertThat(attrs_for("MaterialDivider")).containsAtLeast("dividerColor", "dividerThickness")
        assertThat(attrs_for("DrawerLayout")).containsAtLeast("scrimColor", "drawerElevation")
        assertThat(attrs_for("TextView", "DrawerLayout")).contains("layout_gravity")
    }

    @Test
    fun `corner radius and a stroke are available on every plain component`() {
        listOf("TextView", "LinearLayout", "FrameLayout", "ImageView", "EditText", "Button", "CardView").forEach {
            assertThat(attrs_for(it, "FrameLayout")).containsAtLeast("cornerRadius", "background")
        }
        assertThat(property_spec_for("strokeWidth").kind).isEqualTo(property_kind.DIMENSION)
        assertThat(property_spec_for("strokeColor").kind).isEqualTo(property_kind.COLOR)
        assertThat(attrs_for("Button")).containsAtLeast("icon", "iconGravity", "iconSize", "strokeWidth", "strokeColor", "checkable")
        // 按钮的图标走 icon 这一串，不再给文字两侧图标
        assertThat(attrs_for("Button")).doesNotContain("drawableStart")
        assertThat(attrs_for("TextView")).containsAtLeast(
            "drawableStart", "drawableEnd", "textIsSelectable", "maxLength", "autoLink", "justificationMode"
        )
        assertThat(property_spec_for("icon").kind).isEqualTo(property_kind.IMAGE)
    }

    @Test
    fun `attributes the runtime cannot apply are not offered`() {
        // 表格布局没有「按列」拉伸 / 压缩的方法，只有全部列一起
        assertThat(attrs_for("TableLayout")).containsNoneOf("stretchColumn", "shrinkColumn", "collapseColumn")
        // 拖动条没有「轨道」：已填充的叫 progress，没填充的底色叫 progressBackground
        assertThat(attrs_for("SeekBar")).containsNoneOf("trackTint", "trackColor")
        assertThat(attrs_for("SeekBar")).containsAtLeast("progressTint", "progressBackgroundTint", "thumbTint", "min")
        // 网格列表没有分隔线
        assertThat(attrs_for("GridView")).doesNotContain("dividerColor")
        assertThat(attrs_for("ListView")).contains("dividerColor")
        // 颜色类属性运行时要专门处理（控件要的是 ColorStateList），在加载器的处理清单里
        val loader = File("src/main/kotlin/com/jmwl/gostudio/runtime/runtime_layout_loader.kt").readText()
        listOf("indicatorColor", "thumbTint", "progressTint", "buttonTint", "chipBackgroundColor", "dividerColor", "strokeColor", "cornerRadius").forEach { attr ->
            assertWithMessage("$attr 加载器没有处理").that(loader).contains("\"$attr\"")
        }
    }

    @Test
    fun `attributes can be found by chinese name or by attribute name`() {
        assertThat(attribute_matches("cornerRadius", "")).isTrue()
        assertThat(attribute_matches("cornerRadius", "圆角")).isTrue()
        assertThat(attribute_matches("cornerRadius", "CORNER")).isTrue()
        assertThat(attribute_matches("layout_marginTop", "margintop")).isTrue()
        assertThat(attribute_matches("layout_marginTop", "margin_top")).isTrue()
        assertThat(attribute_matches("layout_marginTop", "上边距")).isTrue()
        assertThat(attribute_matches("layout_marginTop", "圆角")).isFalse()
        // 已经写在组件上、不在清单里的属性也按属性名搜得到
        assertThat(attribute_matches("someCustomThing", "custom")).isTrue()
        assertThat(attribute_matches("someCustomThing", "圆角")).isFalse()
    }

    @Test
    fun `the palette search understands class names chinese names and pinyin`() {
        assertThat(palette_matches("Button", "")).isTrue()
        assertThat(palette_matches("Button", "  ")).isTrue()
        assertThat(palette_matches("Button", "按钮")).isTrue()
        assertThat(palette_matches("Button", "BUTTON")).isTrue()
        assertThat(palette_matches("Button", "anniu")).isTrue()
        assertThat(palette_matches("Button", "an")).isTrue()
        assertThat(palette_matches("TextView", "an")).isFalse()
        // 搜「布局」列出所有布局，搜「组件」列出所有组件
        assertThat(LAYOUT_TAGS.all { palette_matches(it, "布局") }).isTrue()
        assertThat(WIDGET_TAGS.none { palette_matches(it, "布局") }).isTrue()
        assertThat(WIDGET_TAGS.all { palette_matches(it, "组件") }).isTrue()
        assertThat(LAYOUT_TAGS.none { palette_matches(it, "组件") }).isTrue()
        // 「buju」搜得到布局，v 和 u 两种写法都认
        assertThat(LAYOUT_TAGS.filter { palette_matches(it, "buju") }).containsAtLeast("LinearLayout", "FrameLayout", "RelativeLayout")
        assertThat(palette_matches("FrameLayout", "zhenbujv")).isTrue()
        assertThat(palette_matches("FrameLayout", "叠放")).isTrue()
        // 拼音正好以关键字开头的排在拼音中间才沾上的前面
        val ranked = listOf("TextView", "ImageView", "Button", "Switch").filter { palette_matches(it, "an") }
            .sortedBy { palette_rank(it, "an") }
        assertThat(ranked.first()).isEqualTo("Button")
        assertThat(palette_rank("Button", "an")).isLessThan(palette_rank("ImageView", "an"))
        assertThat(palette_rank("FrameLayout", "zhen")).isEqualTo(0)
        assertThat(palette_rank("TextView", "wenben")).isEqualTo(0)
    }

    @Test
    fun `the new attributes come with an editor that fits`() {
        assertThat(property_spec_for("indeterminate").kind).isEqualTo(property_kind.BOOLEAN)
        assertThat(property_spec_for("is24Hour").kind).isEqualTo(property_kind.BOOLEAN)
        assertThat(property_spec_for("cornerRadius").kind).isEqualTo(property_kind.DIMENSION)
        assertThat(property_spec_for("trackColor").kind).isEqualTo(property_kind.COLOR)
        assertThat(property_spec_for("minLines").kind).isEqualTo(property_kind.NUMBER)
        assertThat(property_spec_for("hour").min).isEqualTo(0f)
        assertThat(property_spec_for("hour").max).isEqualTo(23f)
        assertThat(property_spec_for("firstDayOfWeek").min).isEqualTo(1f)
        assertThat(property_spec_for("letterSpacing").step).isEqualTo(0.05f)
        assertThat(property_spec_for("contentDescription").kind).isEqualTo(property_kind.TEXT)
    }

    @Test
    fun `alignment can be start, end and fill like the runtime understands`() {
        assertThat(GRAVITY_OPTIONS).containsAtLeast("start", "end", "fill_horizontal", "fill_vertical")
        assertThat(option_label("layout_gravity", "start")).isEqualTo("起始边")
        assertThat(option_label("gravity", "fill_horizontal")).isEqualTo("水平填满")
    }

    @Test
    fun `text style and ellipsis are offered on text components now that the loader handles them`() {
        listOf("TextView", "EditText", "Button", "CheckBox", "Switch").forEach { tag ->
            assertThat(attrs_for(tag, "LinearLayout")).containsAtLeast("textStyle", "ellipsize")
        }
        assertThat(attrs_for("ImageView", "LinearLayout")).containsNoneOf("textStyle", "ellipsize")
        assertThat(property_spec_for("textStyle").kind).isEqualTo(property_kind.SINGLE_CHOICE)
        assertThat(property_spec_for("textStyle").options).containsExactly("normal", "bold", "italic", "bold|italic").inOrder()
        assertThat(property_spec_for("ellipsize").options).containsExactly("none", "start", "middle", "end", "marquee").inOrder()
        assertThat(option_label("textStyle", "bold|italic")).isEqualTo("粗斜体")
        assertThat(option_label("ellipsize", "end")).isEqualTo("省略末尾")
    }

    @Test
    fun `a web view takes its address in the layout`() {
        assertThat(attrs_for("WebView", "LinearLayout")).contains("url")
        assertThat(property_spec_for("url").kind).isEqualTo(property_kind.TEXT)
        assertThat(property_groups_for(attrs_for("WebView", "LinearLayout")).first().title).isEqualTo("内容")
    }

    @Test
    fun `numbers keep two decimals when one is not enough`() {
        assertThat(format_number(3f)).isEqualTo("3")
        assertThat(format_number(22.5f)).isEqualTo("22.5")
        assertThat(format_number(0.25f)).isEqualTo("0.25")
        assertThat(format_number(0.05f)).isEqualTo("0.05")
        assertThat(format_number(1.25f + 0.25f)).isEqualTo("1.5")
    }

    /** 加载器的控件注册表里有哪些元素名（和 shell_source_parity_test 用的是同一个写法）。 */
    private fun registry_tags(loader: File): Set<String> {
        val text = loader.readText()
        val start = text.indexOf("private val view_factories")
        val end = text.indexOf("\n    )", start)
        check(start >= 0 && end > start) { "没找到控件注册表: $loader" }
        return Regex(""""([A-Za-z]+)" to \{ [A-Za-z_]+\(it\) \}""").findAll(text.substring(start, end)).map { it.groupValues[1] }.toSet()
    }
}
