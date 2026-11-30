package com.gostudio.appui.designer

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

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

                assertWithMessage("$tag in $parent: grouping dropped or duplicated attributes")
                    .that(grouped).containsExactlyElementsIn(attrs.filter { it != "id" })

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

        assertThat(attrs_for("TextView", "TableRow")).containsAtLeast("layout_weight", "layout_gravity")
        assertThat(attrs_for("GridLayout")).containsAtLeast("orientation", "columnCount", "rowCount")

        assertThat(attrs_for("Button")).doesNotContain("orientation")
        assertThat(attrs_for("Button", "ScrollView")).contains("layout_gravity")
    }

    @Test
    fun `where a component sits in its parent comes right after its size`() {
        assertThat(attrs_for("Button", "FrameLayout").take(4))
            .containsExactly("id", "layout_width", "layout_height", "layout_gravity").inOrder()
        assertThat(attrs_for("TextView", "LinearLayout").take(5))
            .containsExactly("id", "layout_width", "layout_height", "layout_weight", "layout_gravity").inOrder()

        assertThat(attrs_for("Button", null).take(4))
            .containsExactly("id", "layout_width", "layout_height", "layout_margin").inOrder()
    }

    @Test
    fun `every component the palette lists can be built by the runtime and nothing is left out`() {
        val registry = registry_tags(File("src/main/kotlin/com/gostudio/appui/runtime/runtime_layout_loader.kt"))
        val shell_registry = registry_tags(File("../../shell/src/main/kotlin/com/jmwl/gostudio/shell/runtime_layout_loader.kt"))
        val palette = WIDGET_TAGS + LAYOUT_TAGS

        assertThat(registry).isNotEmpty()
        assertThat(shell_registry).isEqualTo(registry)

        assertThat(palette.filter { it !in registry }).isEmpty()
        assertThat(registry.filter { it !in palette }).isEmpty()

        assertThat(palette).containsNoDuplicates()
        assertThat(PALETTE_WIDGET_ORDER + PALETTE_LAYOUT_ORDER).containsExactlyElementsIn(palette)

        palette.forEach { tag ->
            assertWithMessage("$tag 没有中文名").that(tag_cn(tag)).isNotEqualTo(tag)
            assertWithMessage("$tag 没有配搜索拼音").that(PALETTE_PINYIN).containsKey(tag)
            assertWithMessage("$tag 没有图标").that(designer_tag_icon_name(tag)).isNotEmpty()
        }
    }

    @Test
    fun `the components added later offer what they are good for`() {
        assertThat(attrs_for("CardView", "FrameLayout")).containsAtLeast("cornerRadius", "background", "cardMaxElevation", "layout_gravity")
        assertThat(attrs_for("Chip", "ChipGroup")).containsAtLeast("text", "checkable", "chipBackgroundColor", "chipStrokeColor", "chipCornerRadius")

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

        assertThat(attrs_for("Button")).doesNotContain("drawableStart")
        assertThat(attrs_for("TextView")).containsAtLeast(
            "drawableStart", "drawableEnd", "textIsSelectable", "maxLength", "autoLink", "justificationMode"
        )
        assertThat(property_spec_for("icon").kind).isEqualTo(property_kind.IMAGE)
    }

    @Test
    fun `attributes the runtime cannot apply are not offered`() {
        assertThat(attrs_for("TableLayout")).containsNoneOf("stretchColumn", "shrinkColumn", "collapseColumn")

        assertThat(attrs_for("SeekBar")).containsNoneOf("trackTint", "trackColor")
        assertThat(attrs_for("SeekBar")).containsAtLeast("progressTint", "progressBackgroundTint", "thumbTint", "min")

        assertThat(attrs_for("GridView")).doesNotContain("dividerColor")
        assertThat(attrs_for("ListView")).contains("dividerColor")

        val loader = File("src/main/kotlin/com/gostudio/appui/runtime/runtime_layout_loader.kt").readText()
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

        assertThat(LAYOUT_TAGS.all { palette_matches(it, "布局") }).isTrue()
        assertThat(WIDGET_TAGS.none { palette_matches(it, "布局") }).isTrue()
        assertThat(WIDGET_TAGS.all { palette_matches(it, "组件") }).isTrue()
        assertThat(LAYOUT_TAGS.none { palette_matches(it, "组件") }).isTrue()

        assertThat(LAYOUT_TAGS.filter { palette_matches(it, "buju") }).containsAtLeast("LinearLayout", "FrameLayout", "RelativeLayout")
        assertThat(palette_matches("FrameLayout", "zhenbujv")).isTrue()
        assertThat(palette_matches("FrameLayout", "叠放")).isTrue()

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

    private fun registry_tags(loader: File): Set<String> {
        val text = loader.readText()
        val start = text.indexOf("private val view_factories")
        val end = text.indexOf("\n    )", start)
        check(start >= 0 && end > start) { "没找到控件注册表: $loader" }
        return Regex(""""([A-Za-z]+)" to \{ [A-Za-z_]+\(it\) \}""").findAll(text.substring(start, end)).map { it.groupValues[1] }.toSet()
    }
}
