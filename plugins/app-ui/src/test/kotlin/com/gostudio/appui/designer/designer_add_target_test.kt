package com.gostudio.appui.designer

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class designer_add_target_test {

    private var uid_seed = 0

    private fun node(tag: String, vararg attrs: Pair<String, String>, children: List<d_node> = emptyList()): d_node {
        val created = d_node(tag, attrs.toMap().toMutableMap(), uid = 1000 + uid_seed++)
        children.forEach { it.parent = created; created.children.add(it) }
        return created
    }

    @Test
    fun `nothing selected adds at the end of the root layout`() {
        val target = add_target_for(null)

        assertThat(target.container).isNull()
        assertThat(target.index).isEqualTo(Int.MAX_VALUE)
    }

    @Test
    fun `a selected layout takes the new component`() {
        val root = node("LinearLayout")
        val row = node("LinearLayout", children = listOf(node("Button")))
        val target = add_target_for(row)

        assertThat(target.container).isSameInstanceAs(row)
        assertThat(target.index).isEqualTo(Int.MAX_VALUE)
        assertThat(root.tag).isEqualTo("LinearLayout")
    }

    @Test
    fun `a selected component sends the next one into its own layout right behind it`() {
        val first = node("TextView")
        val second = node("Button")
        val tail = node("TextView")
        val row = node("LinearLayout", children = listOf(first, second, tail))
        node("LinearLayout", children = listOf(row))

        val target = add_target_for(second)
        val result = insert_node(row, node("ImageView"), target.container, target.index)

        assertThat(target.container).isSameInstanceAs(row)
        assertThat(result).isSameInstanceAs(row)
        assertThat(row.children.map { it.tag }).containsExactly("TextView", "Button", "ImageView", "TextView").inOrder()
    }

    @Test
    fun `a single child layout that is full hands the component to its inner layout`() {
        val inner = node("LinearLayout")
        val scroll = node("ScrollView", children = listOf(inner))
        val target = add_target_for(scroll)

        assertThat(target.container).isSameInstanceAs(inner)

        val still_empty = node("ScrollView")
        assertThat(add_target_for(still_empty).container).isSameInstanceAs(still_empty)
    }

    @Test
    fun `a new layout fills the width and starts with a height it can be found by`() {
        val uids = designer_uids()

        val column = new_node("LinearLayout", node("LinearLayout"), uids)
        assertThat(column.attrs["layout_width"]).isEqualTo("match_parent")
        assertThat(column.attrs["layout_height"]).isEqualTo("96dp")

        val card = new_node("CardView", node("LinearLayout"), uids)
        assertThat(card.attrs["layout_width"]).isEqualTo("match_parent")
        assertThat(card.attrs["layout_height"]).isEqualTo("96dp")

        val frame = new_node("FrameLayout", node("FrameLayout"), uids)
        assertThat(frame.attrs["layout_width"]).isEqualTo("match_parent")
        assertThat(frame.attrs["layout_height"]).isEqualTo("96dp")

        val text = new_node("TextView", node("LinearLayout"), uids)
        assertThat(text.attrs["layout_width"]).isEqualTo("wrap_content")
        assertThat(text.attrs["layout_height"]).isEqualTo("wrap_content")
    }

    @Test
    fun `inside a horizontal layout a new layout keeps a placeholder width so it does not push its neighbours out`() {
        val uids = designer_uids()
        val row = node("LinearLayout", "orientation" to "horizontal")

        val in_row = new_node("LinearLayout", row, uids, horizontal_parent = is_horizontal_container(row))

        assertThat(in_row.attrs["layout_width"]).isEqualTo("160dp")
        assertThat(in_row.attrs["layout_height"]).isEqualTo("96dp")
        assertThat(is_horizontal_container(node("LinearLayout", "orientation" to "vertical"))).isFalse()
        assertThat(is_horizontal_container(node("RadioGroup", "orientation" to "horizontal"))).isTrue()
        assertThat(is_horizontal_container(node("FrameLayout", "orientation" to "horizontal"))).isFalse()
        assertThat(is_horizontal_container(null)).isFalse()
    }

    @Test
    fun `a layout added as the root fills the screen`() {
        val root = new_node("LinearLayout", null, designer_uids())

        assertThat(root.attrs["layout_width"]).isEqualTo("match_parent")
        assertThat(root.attrs["layout_height"]).isEqualTo("match_parent")
        assertThat(root.attrs).doesNotContainKey("layout_marginTop")
    }

    @Test
    fun `the first child gives the placeholder height back to wrap content and a filled width stays filled`() {
        val box = node("FrameLayout", "layout_width" to "match_parent", "layout_height" to "96dp")
        val root = node("LinearLayout", children = listOf(box))

        insert_node(root, node("TextView"), box, 0)

        assertThat(box.attrs["layout_width"]).isEqualTo("match_parent")
        assertThat(box.attrs["layout_height"]).isEqualTo("wrap_content")

        box.attrs["layout_height"] = "96dp"
        insert_node(root, node("TextView"), box, 1)
        assertThat(box.attrs["layout_height"]).isEqualTo("96dp")

        val own_size = node("LinearLayout", "layout_width" to "220dp", "layout_height" to "96dp")
        root.children.add(own_size).let { own_size.parent = root }
        insert_node(root, node("TextView"), own_size, 0)
        assertThat(own_size.attrs["layout_width"]).isEqualTo("220dp")
        assertThat(own_size.attrs["layout_height"]).isEqualTo("wrap_content")

        val in_row = node("LinearLayout", "layout_width" to "160dp", "layout_height" to "96dp")
        root.children.add(in_row).let { in_row.parent = root }
        insert_node(root, node("TextView"), in_row, 0)
        assertThat(in_row.attrs["layout_width"]).isEqualTo("wrap_content")
        assertThat(in_row.attrs["layout_height"]).isEqualTo("wrap_content")

        val empty = node("LinearLayout", "layout_height" to "96dp")
        release_empty_container_size(empty)
        assertThat(empty.attrs["layout_height"]).isEqualTo("wrap_content")
    }
}
