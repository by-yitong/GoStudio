package com.gostudio.appui.designer

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class designer_examples_test {

    @Test
    fun `every component in the palette has an example that parses and shows the component`() {
        val tags = LAYOUT_TAGS + WIDGET_TAGS + CONTAINERS_LIST

        assertThat(tags.distinct()).hasSize(47)
        tags.distinct().forEach { tag ->
            val example = component_example_for(tag)
            assertWithMessage("没有 $tag 的示例").that(example).isNotNull()
            assertWithMessage("$tag 示例的类目不对").that(example!!.tag).isEqualTo(tag)
            val root = parse_xml(example.xml, designer_uids())
            assertWithMessage("$tag 示例解析失败").that(root).isNotNull()
            val shown = subtree_tags(root!!)
            assertWithMessage("$tag 示例里没有 $tag").that(shown).contains(tag)
            assertThat(example.points).isNotEmpty()
            assertThat(example.attributes).isNotEmpty()
        }
        assertThat(component_example_for("NoSuchTag")).isNull()
    }

    @Test
    fun `a vertical linear example is split into its children only for a vertical linear layout`() {
        val sample = parse_xml(
            """<LinearLayout orientation="vertical"><TextView text="a"/><Button text="b"/></LinearLayout>""",
            designer_uids()
        )!!

        assertThat(example_pieces_for(sample, "LinearLayout").map { it.tag }).containsExactly("TextView", "Button").inOrder()
        assertThat(example_pieces_for(sample, "FrameLayout")).containsExactly(sample)
        assertThat(example_pieces_for(sample, null)).containsExactly(sample)

        val horizontal = parse_xml("""<LinearLayout orientation="horizontal"><TextView text="a"/></LinearLayout>""", designer_uids())!!
        assertThat(example_pieces_for(horizontal, "LinearLayout")).containsExactly(horizontal)
    }

    @Test
    fun `the example lands where a tapped palette component would`() {
        val inner = d_node("LinearLayout", uid = 1)
        val scroll = d_node("ScrollView", children = mutableListOf(inner), uid = 2).also { inner.parent = it }
        val root = d_node("FrameLayout", children = mutableListOf(scroll), uid = 3).also { scroll.parent = it }
        assertThat(example_target_for(scroll, root)).isSameInstanceAs(inner)

        val leaf = d_node("TextView", uid = 4)
        val filled_scroll = d_node("ScrollView", children = mutableListOf(leaf), uid = 5).also { leaf.parent = it }
        val frame = d_node("FrameLayout", children = mutableListOf(filled_scroll), uid = 6).also { filled_scroll.parent = it }
        assertThat(example_target_for(filled_scroll, frame)).isSameInstanceAs(frame)

        assertThat(example_target_for(null, root)).isSameInstanceAs(root)
        assertThat(example_target_for(null, null)).isNull()
    }

    @Test
    fun `an unset property shows its real default instead of the word default`() {
        assertThat(effective_default("TextView", "textSize")).isEqualTo("14sp")
        assertThat(effective_default("Button", "layout_marginTop")).isEqualTo("0dp")
        assertThat(effective_default("Button", "visibility")).isEqualTo("可见")
        assertThat(effective_default("Button", "enabled")).isEqualTo("是")
        assertThat(effective_default("CheckBox", "checked")).isEqualTo("否")
        assertThat(effective_default("TextView", "background")).isEqualTo("无")
        assertThat(effective_default("TextView", "textColor")).isEqualTo("跟随主题")
        assertThat(effective_default("LinearLayout", "orientation")).isEqualTo("水平")
        assertThat(effective_default("TextView", "gravity")).isEqualTo("左上")
        assertThat(effective_default("Button", "gravity")).isEqualTo("居中")
        assertThat(effective_default("TextView", "maxLines")).isEqualTo("不限")
        assertThat(effective_default("SomeNewTag", "someUnknownAttr")).isEqualTo("空")

        assertThat(property_value_text("TextView", "textSize", "20sp")).isEqualTo("20sp")
        assertThat(property_value_text("TextView", "textSize", "")).isEqualTo("14sp")
        assertThat(property_value_text("TextView", "textSize", null)).isEqualTo("14sp")
        assertThat(property_value_text("TextView", "visibility", "gone")).isEqualTo("不占位")
    }

    @Test
    fun `tabs are the property groups plus events for anything but the root`() {
        val groups = property_groups_for(listOf("text", "background", "layout_width", "padding", "visibility", "somethingElse"))

        assertThat(groups.map { it.title }).containsExactly("内容", "外观", "尺寸", "边距", "行为", "其他属性").inOrder()
        assertThat(groups.first { it.title == "边距" }.attrs).containsExactly("padding")
        assertThat(groups.first { it.title == "尺寸" }.attrs).containsExactly("layout_width")
        assertThat(panel_tabs_for(groups, is_root = false).last()).isEqualTo("事件")
        assertThat(panel_tabs_for(groups, is_root = true)).doesNotContain("事件")
    }

    @Test
    fun `an example block fills the width of the layout it lands in unless that layout is horizontal`() {
        fun layout(tag: String, vararg attrs: Pair<String, String>) = d_node(tag, attrs.toMap().toMutableMap(), uid = 0)

        val column = layout("LinearLayout")
        fit_example_piece(column, layout("FrameLayout"))
        assertThat(column.attrs["layout_width"]).isEqualTo("match_parent")

        val in_row = layout("LinearLayout")
        fit_example_piece(in_row, layout("LinearLayout", "orientation" to "horizontal"))
        assertThat(in_row.attrs).doesNotContainKey("layout_width")

        val fixed = layout("LinearLayout", "layout_width" to "220dp")
        fit_example_piece(fixed, layout("FrameLayout"))
        assertThat(fixed.attrs["layout_width"]).isEqualTo("220dp")
    }

    private fun subtree_tags(node: d_node): List<String> = listOf(node.tag) + node.children.flatMap(::subtree_tags)
}

private val CONTAINERS_LIST = listOf(
    "LinearLayout", "FrameLayout", "RelativeLayout", "ScrollView", "HorizontalScrollView",
    "NestedScrollView", "GridLayout", "TableLayout", "TableRow", "RadioGroup", "ViewFlipper",
    "CardView", "ChipGroup", "TextInputLayout", "Toolbar", "DrawerLayout"
)
