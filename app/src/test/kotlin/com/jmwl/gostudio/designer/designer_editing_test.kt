package com.jmwl.gostudio.designer

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 布局设计器纯逻辑回归：拖拽落点的推断、已有组件的挪动、撤销历史的合并规则、预览视图和节点的对应关系、
 * 点按/长按/拖动的识别、可以编辑的文件清单。这些错了用户会直接看到
 * 「组件放错位置」「点 A 选中 B」「撤销一步退太多」。
 */
class designer_editing_test {

    @get:Rule
    val temp_folder = TemporaryFolder()

    private var uid_seed = 0

    private fun node(tag: String, vararg attrs: Pair<String, String>, children: List<d_node> = emptyList()): d_node {
        val n = d_node(tag, attrs.toMap().toMutableMap(), uid = 1000 + uid_seed++)
        children.forEach { it.parent = n; n.children.add(it) }
        return n
    }

    /* ---------- 节点查找 ---------- */

    @Test
    fun `deep copy keeps uid so selection survives a rebuild`() {
        val a = node("LinearLayout", "id" to "ll", children = listOf(node("Button", "id" to "btn")))
        val copy = a.deep_copy()
        val button_in_copy = copy.children.single()

        assertThat(button_in_copy).isNotSameInstanceAs(a.children.single())
        assertThat(button_in_copy.uid).isEqualTo(a.children.single().uid)
        assertThat(find_by_uid(copy, a.children.single().uid)).isSameInstanceAs(button_in_copy)
        assertThat(find_by_uid(copy, 42)).isNull()
        assertThat(find_by_uid(null, 1000)).isNull()
        assertThat(find_by_uid(copy, null)).isNull()
    }

    @Test
    fun `two nodes without ids are still told apart`() {
        val first = node("TextView", "text" to "a")
        val second = node("TextView", "text" to "a")
        val root = node("LinearLayout", children = listOf(first, second))
        val copy = root.deep_copy()

        assertThat(find_by_uid(copy, second.uid)).isSameInstanceAs(copy.children[1])
    }

    @Test
    fun `deep copy with fresh uids is used for paste`() {
        val a = node("LinearLayout", children = listOf(node("Button")))
        val copy = a.deep_copy(fresh_uids = true)

        assertThat(copy.uid).isNotEqualTo(a.uid)
        assertThat(copy.children.single().uid).isNotEqualTo(a.children.single().uid)
    }

    @Test
    fun `subtree uids cover a container and everything inside it`() {
        val inner = node("Button")
        val frame = node("FrameLayout", children = listOf(inner))
        val root = node("LinearLayout", children = listOf(frame, node("TextView")))

        assertThat(subtree_uids(frame)).containsExactly(frame.uid, inner.uid)
        assertThat(subtree_uids(inner)).containsExactly(inner.uid)
        assertThat(is_descendant(inner, frame)).isTrue()
        assertThat(is_descendant(inner, root)).isTrue()
        assertThat(is_descendant(frame, inner)).isFalse()
        assertThat(is_descendant(root, root)).isFalse()
    }

    /* ---------- 插入 ---------- */

    @Test
    fun `first component becomes the root`() {
        val added = node("LinearLayout")
        val root = insert_node(null, added, container = null, index = 0)

        assertThat(root).isSameInstanceAs(added)
        assertThat(added.parent).isNull()
    }

    @Test
    fun `insert into container at index and clamp out of range indexes`() {
        val a = node("Button")
        val b = node("Button")
        val box = node("FrameLayout", children = mutableListOf(a, b))
        val root = node("LinearLayout", children = listOf(box))
        val late = node("TextView")
        val early = node("TextView")
        val middle = node("TextView")

        assertThat(insert_node(root, late, box, 99).children.single().children.map { it.uid })
            .containsExactly(a.uid, b.uid, late.uid).inOrder()
        assertThat(insert_node(root, early, box, -5).children.single().children.map { it.uid })
            .containsExactly(early.uid, a.uid, b.uid, late.uid).inOrder()
        assertThat(insert_node(root, middle, box, 2).children.single().children.map { it.uid })
            .containsExactly(early.uid, a.uid, middle.uid, b.uid, late.uid).inOrder()
        assertThat(middle.parent).isSameInstanceAs(box)
    }

    @Test
    fun `container that is not a container falls back to the root`() {
        val button = node("Button")
        val root = node("LinearLayout", children = listOf(button))
        val added = node("TextView")

        val result = insert_node(root, added, button, 0)

        assertThat(result).isSameInstanceAs(root)
        assertThat(root.children.map { it.uid }).containsExactly(button.uid, added.uid).inOrder()
    }

    @Test
    fun `new node gets default attrs and an unused id`() {
        val root = node(
            "LinearLayout",
            children = listOf(
                node("TextView", "id" to "textview1"),
                node("TextView", "id" to "textview3")
            )
        )

        val added = new_node("TextView", root)

        assertThat(added.attrs["id"]).isEqualTo("textview2")
        assertThat(added.attrs["layout_width"]).isEqualTo("wrap_content")
        assertThat(new_node("LinearLayout", null).attrs["orientation"]).isEqualTo("vertical")
    }

    @Test
    fun `reassign ids gives the pasted subtree a fresh set of ids`() {
        val source = node(
            "LinearLayout",
            "id" to "ll1",
            children = listOf(node("Button", "id" to "button1"), node("TextView"))
        )
        val root = node(
            "LinearLayout",
            "id" to "root",
            children = listOf(node("Button", "id" to "button1"))
        )
        val pasted = source.deep_copy(fresh_uids = true)

        reassign_ids(pasted, root)

        assertThat(pasted.attrs["id"]).isEqualTo("linearlayout1")
        assertThat(pasted.children[0].attrs["id"]).isEqualTo("button2")
        assertThat(pasted.children[1].attrs).doesNotContainKey("id")
        assertThat(root.children.single().attrs["id"]).isEqualTo("button1")
    }

    /* ---------- 拖拽落点 ---------- */

    /** 虚拟屏幕 1000 x 2000，横着铺满的一行。 */
    private fun row(top: Float, bottom: Float) = hit_rect(0f, top, 1000f, bottom)

    /** 竖着的一格（横排的布局里用）。 */
    private fun column(left: Float, right: Float) = hit_rect(left, 0f, right, 200f)

    /**
     * 一次命中。[fx] [fy] 是落点在最上层节点里的位置，[parent_fx] [parent_fy] 是在它父容器里的位置，
     * [x] [y] 是虚拟屏幕坐标，[children] 是目标容器各个子节点的范围，[metrics] 是假的预览宿主（不给就没有位置信息）。
     */
    private fun hit(
        uid: Int?,
        fx: Float = 0.5f,
        fy: Float = 0.5f,
        parent_fx: Float = fx,
        parent_fy: Float = fy,
        x: Float = 500f,
        y: Float = 1000f,
        children: List<hit_rect> = emptyList(),
        root: hit_rect = hit_rect(0f, 0f, 1000f, 2000f),
        metrics: preview_metrics? = null
    ) = preview_hit(uid, fx, fy, hit_geometry(parent_fx, parent_fy, x, y, children, root, metrics))

    @Test
    fun `drop on an empty layout creates the root`() {
        val plan = drop_plan_for(root = null, hit = hit(uid = null))!!

        assertThat(plan.container_uid).isNull()
        assertThat(describe_drop(null, plan)).isEqualTo("松手：设为根布局")
        // 手指不在预览区里：放不了
        assertThat(drop_plan_for(null, hit = null)).isNull()
    }

    @Test
    fun `drop on the lower half of a widget puts it below the widget`() {
        val title = node("TextView", "id" to "title")
        val button = node("Button", "id" to "btn")
        val root = node("LinearLayout", "orientation" to "vertical", children = listOf(title, button))
        val children = listOf(row(0f, 100f), row(100f, 200f))

        val below = drop_plan_for(root, hit(button.uid, fy = 0.9f, parent_fx = 0.2f, parent_fy = 0.075f, y = 180f, children = children))!!
        val above = drop_plan_for(root, hit(button.uid, fy = 0.1f, parent_fx = 0.2f, parent_fy = 0.055f, y = 110f, children = children))!!

        assertThat(below.container_uid).isEqualTo(root.uid)
        assertThat(below.index).isEqualTo(2)
        assertThat(below.anchor_uid).isEqualTo(button.uid)
        assertThat(below.after_anchor).isTrue()
        assertThat(below.hint).isEqualTo(drop_hint.LINE)
        assertThat(below.placement).isEmpty()
        assertThat(below.before).isSameInstanceAs(children[1])
        assertThat(below.after).isNull()
        assertThat(describe_drop(root, below)).isEqualTo("松手：放在「按钮」下方")
        assertThat(above.index).isEqualTo(1)
        assertThat(above.after_anchor).isFalse()
        assertThat(above.after).isSameInstanceAs(children[1])
        assertThat(describe_drop(root, above)).isEqualTo("松手：放在「按钮」上方")
    }

    @Test
    fun `drop on a widget without geometry still uses its upper and lower half`() {
        val title = node("TextView")
        val button = node("Button")
        val root = node("LinearLayout", children = listOf(title, button))

        assertThat(drop_plan_for(root, preview_hit(button.uid, 0.1f, 0.9f))!!.index).isEqualTo(2)
        assertThat(drop_plan_for(root, preview_hit(button.uid, 0.9f, 0.1f))!!.index).isEqualTo(1)
    }

    @Test
    fun `drop in the blank area at the top of a layout goes to the front and at the bottom to the end`() {
        val button = node("Button")
        // 线性布局上面留了一段内边距，按钮从 100 排到 200
        val root = node("LinearLayout", "orientation" to "vertical", "paddingTop" to "50dp", children = listOf(button))
        val children = listOf(row(100f, 200f))

        val top = drop_plan_for(root, hit(root.uid, x = 200f, y = 30f, children = children))!!
        val bottom = drop_plan_for(root, hit(root.uid, x = 200f, y = 600f, children = children))!!

        assertThat(top.container_uid).isEqualTo(root.uid)
        assertThat(top.index).isEqualTo(0)
        assertThat(top.anchor_uid).isNull()
        assertThat(top.after).isSameInstanceAs(children[0])
        assertThat(top.before).isNull()
        assertThat(describe_drop(root, top)).isEqualTo("松手：放到「线性布局」最前面")
        assertThat(bottom.index).isEqualTo(1)
        assertThat(bottom.before).isSameInstanceAs(children[0])
        assertThat(describe_drop(root, bottom)).isEqualTo("松手：加到「线性布局」末尾")
    }

    @Test
    fun `drop between two widgets names the position it will take`() {
        val first = node("Button")
        val second = node("Button")
        val root = node("LinearLayout", children = listOf(first, second))
        val children = listOf(row(0f, 100f), row(200f, 300f))

        val plan = drop_plan_for(root, hit(root.uid, x = 200f, y = 150f, children = children))!!

        assertThat(plan.index).isEqualTo(1)
        assertThat(plan.before).isSameInstanceAs(children[0])
        assertThat(plan.after).isSameInstanceAs(children[1])
        assertThat(describe_drop(root, plan)).isEqualTo("松手：放到「线性布局」第 2 位")
    }

    @Test
    fun `drop position follows the horizontal axis in a horizontal container`() {
        val a = node("Button")
        val b = node("Button")
        val row_layout = node("LinearLayout", "orientation" to "horizontal", children = listOf(a, b))
        val root = node("LinearLayout", children = listOf(row_layout))
        val children = listOf(column(0f, 100f), column(100f, 200f))

        val right = drop_plan_for(root, hit(a.uid, fx = 0.8f, parent_fx = 0.2f, x = 140f, y = 50f, children = children))!!
        val left = drop_plan_for(root, hit(a.uid, fx = 0.2f, parent_fx = 0.2f, x = 20f, y = 50f, children = children))!!

        assertThat(right.container_uid).isEqualTo(row_layout.uid)
        assertThat(right.index).isEqualTo(1)
        assertThat(describe_drop(root, right)).isEqualTo("松手：放在「按钮」右侧")
        assertThat(left.index).isEqualTo(0)
        assertThat(describe_drop(root, left)).isEqualTo("松手：放在「按钮」左侧")
    }

    @Test
    fun `table rows flow horizontally and the table itself flows vertically`() {
        val cell = node("TextView")
        val table_row = node("TableRow", children = listOf(cell))
        val table = node("TableLayout", children = listOf(table_row))
        val root = node("FrameLayout", children = listOf(table))

        assertThat(flows_horizontally(table_row)).isTrue()
        assertThat(flows_horizontally(table)).isFalse()
        val on_cell = drop_plan_for(root, hit(cell.uid, fx = 0.9f, parent_fx = 0.9f, x = 90f, children = listOf(column(0f, 100f))))!!
        assertThat(on_cell.container_uid).isEqualTo(table_row.uid)
        assertThat(on_cell.index).isEqualTo(1)
        // 表格自己是一片空白：按上下位置插到某一行之前 / 之后
        val on_table = drop_plan_for(root, hit(table.uid, y = 250f, children = listOf(row(0f, 200f))))!!
        assertThat(on_table.container_uid).isEqualTo(table.uid)
        assertThat(on_table.index).isEqualTo(1)
    }

    @Test
    fun `dropping above the layout puts the component first and below it last`() {
        val root = node("LinearLayout", children = listOf(node("Button")))
        // 根布局是自适应高度，排在虚拟屏幕 100..300 这一段；拖到它上面那条空白里
        val root_rect = hit_rect(0f, 100f, 1000f, 300f)

        val above = drop_plan_for(root, hit(null, x = 500f, y = 40f, root = root_rect))!!
        val below = drop_plan_for(root, hit(null, x = 500f, y = 900f, root = root_rect))!!

        assertThat(above.container_uid).isEqualTo(root.uid)
        assertThat(above.index).isEqualTo(0)
        assertThat(describe_drop(root, above)).isEqualTo("松手：放到「线性布局」最前面")
        assertThat(below.index).isEqualTo(1)
    }

    @Test
    fun `dropping outside a stacked layout appends without a position`() {
        val root = node("FrameLayout", children = listOf(node("Button")))

        val plan = drop_plan_for(root, hit(null, y = 40f, root = hit_rect(0f, 100f, 500f, 300f)))!!

        assertThat(plan.container_uid).isEqualTo(root.uid)
        assertThat(plan.index).isEqualTo(1)
        assertThat(plan.hint).isEqualTo(drop_hint.CONTAINER)
        assertThat(plan.placement).isEmpty()
    }

    @Test
    fun `without the preview's numbers a frame layout only knows which container was hit`() {
        val frame = node("FrameLayout", children = listOf(node("Button")))
        val root = node("LinearLayout", children = listOf(frame))

        // 没有容器的内边距和组件的大小就算不出边距：退化成整个容器高亮，组件按默认位置加进去
        val plan = drop_plan_for(root, hit(frame.uid, fx = 0.9f, fy = 0.9f))!!

        assertThat(plan.container_uid).isEqualTo(frame.uid)
        assertThat(plan.index).isEqualTo(1)
        assertThat(plan.hint).isEqualTo(drop_hint.CONTAINER)
        assertThat(plan.placement).isEmpty()
        assertThat(plan.frame).isNull()
    }

    /* ---------- 帧 / 相对布局：按落点自由放置 ---------- */

    /** 假的预览宿主：只记得几个容器、节点的范围。密度 2（1dp = 2 像素），离中线或边缘 16 像素（8dp）以内吸上去。 */
    private class fake_metrics(
        val boxes: Map<Int?, container_box>,
        val rects: Map<Int, hit_rect> = emptyMap(),
        override val px_per_dp: Float = 2f,
        override val snap_distance_px: Float = 16f
    ) : preview_metrics {
        override fun node_rect(uid: Int) = rects[uid]
        override fun container_of(uid: Int?) = boxes[uid]
    }

    /** 一块 720 x 1280 像素的容器（密度 2 时就是 360 x 640dp），四边内边距 [pad]，右边可以单独给。 */
    private fun box(pad: Float = 0f, pad_right: Float = pad) =
        container_box(hit_rect(0f, 0f, 720f, 1280f), pad, pad, pad_right, pad)

    private fun box(left: Float, top: Float, right: Float, bottom: Float) =
        container_box(hit_rect(left, top, right, bottom), 0f, 0f, 0f, 0f)

    /** 一个 200 x 100 像素（100 x 50dp）的组件；默认是手指捏在正中间的新按钮。 */
    private fun button(grab_x: Float = 100f, grab_y: Float = 50f) =
        carried_item(200f, 100f, fill_width = false, fill_height = false, grab_x = grab_x, grab_y = grab_y)

    /** 一个铺满的容器。放进别的布局里要把尺寸写明白：不写的话按「自适应大小」算，就没有居中和贴另一头可言了。 */
    private fun full(tag: String, children: List<d_node> = emptyList()) =
        node(tag, "layout_width" to "match_parent", "layout_height" to "match_parent", children = children)

    /** 以 [container] 为根的假宿主：它就是整个布局，按「根」找它拿到的也是同一块。 */
    private fun host_of(container: d_node, box: container_box): preview_metrics =
        fake_metrics(mapOf<Int?, container_box>(container.uid to box, null to box))

    /** 手指按在 [container] 上的 (x, y)（虚拟屏幕坐标）。 */
    private fun press(container: d_node, x: Float, y: Float, metrics: preview_metrics) =
        hit(container.uid, x = x, y = y, metrics = metrics)

    @Test
    fun `a frame layout puts the component exactly where the finger is`() {
        val frame = full("FrameLayout")
        val root = node("LinearLayout", children = listOf(frame))
        val metrics = fake_metrics(mapOf<Int?, container_box>(frame.uid to box()))

        // 手指停在 (150dp, 250dp)：组件的中心就在那儿。它的中线落在中间那一段，所以写成「居中 + 偏多少」
        val plan = drop_plan_for(root, press(frame, 300f, 500f, metrics), carried = button())!!

        assertThat(plan.container_uid).isEqualTo(frame.uid)
        assertThat(plan.hint).isEqualTo(drop_hint.POSITION)
        assertThat(plan.placement).containsExactly(
            "layout_gravity", "center", "layout_marginRight", "30dp", "layout_marginBottom", "70dp"
        )
        assertThat(plan.frame!!.left).isEqualTo(200f)
        assertThat(plan.frame!!.top).isEqualTo(450f)
        assertThat(plan.frame!!.right).isEqualTo(400f)
        assertThat(plan.frame!!.bottom).isEqualTo(550f)
        assertThat(plan.row_snapped).isFalse()
        assertThat(plan.column_snapped).isFalse()
        assertThat(plan.guide_x).isNull()
        assertThat(describe_drop(root, plan)).isEqualTo("松手：放到「帧布局」居中左偏 30dp、居中上偏 70dp")
    }

    @Test
    fun `dropping near the middle of a frame layout snaps to it and needs no margins`() {
        val frame = node("FrameLayout")
        val metrics = host_of(frame, box())

        // 离正中差了 8 像素、10 像素，都在吸附距离（16 像素）以内
        val plan = drop_plan_for(frame, press(frame, 368f, 630f, metrics), carried = button())!!

        assertThat(plan.placement).containsExactly("layout_gravity", "center")
        assertThat(plan.frame!!.left).isEqualTo(260f)
        assertThat(plan.frame!!.top).isEqualTo(590f)
        assertThat(plan.row_snapped).isTrue()
        assertThat(plan.column_snapped).isTrue()
        assertThat(plan.guide_x).isEqualTo(360f)
        assertThat(plan.guide_y).isEqualTo(640f)
        assertThat(describe_drop(frame, plan)).isEqualTo("松手：放到「帧布局」居中")
    }

    @Test
    fun `dropping past an edge of a frame layout pulls the component back inside`() {
        val frame = node("FrameLayout")
        val metrics = host_of(frame, box())

        // 拖到左边框外面、高度的四成处：贴回左边缘，上下还是按落点
        val left = drop_plan_for(frame, press(frame, 10f, 400f, metrics), carried = button())!!
        assertThat(left.placement).containsExactly("layout_marginTop", "175dp")
        assertThat(left.frame!!.left).isEqualTo(0f)
        assertThat(left.column_snapped).isTrue()
        assertThat(left.guide_x).isEqualTo(0f)
        assertThat(left.row_snapped).isFalse()
        assertThat(describe_drop(frame, left)).isEqualTo("松手：放到「帧布局」贴左、距上 175dp")

        // 拖到右下角外面：贴右下角，两个方向都不用写边距
        val corner = drop_plan_for(frame, press(frame, 700f, 1240f, metrics), carried = button())!!
        assertThat(corner.placement).containsExactly("layout_gravity", "bottom|right")
        assertThat(corner.frame!!.left).isEqualTo(520f)
        assertThat(corner.frame!!.top).isEqualTo(1180f)
        assertThat(describe_drop(frame, corner)).isEqualTo("松手：放到「帧布局」右下角")
    }

    @Test
    fun `the padding of a frame layout is where its edges are`() {
        val frame = node("FrameLayout")
        val metrics = host_of(frame, box(pad = 20f))

        // 拖到内边距里：算贴着内边缘，边距是 0，不用写
        val plan = drop_plan_for(frame, press(frame, 5f, 5f, metrics), carried = button())!!

        assertThat(plan.placement).isEmpty()
        assertThat(plan.frame!!.left).isEqualTo(20f)
        assertThat(plan.frame!!.top).isEqualTo(20f)
        assertThat(plan.row_snapped).isTrue()
        assertThat(plan.column_snapped).isTrue()
        assertThat(describe_drop(frame, plan)).isEqualTo("松手：放到「帧布局」左上角")
    }

    @Test
    fun `dropping outside a frame layout that is the root still follows the finger`() {
        val frame = node("FrameLayout")
        val metrics = host_of(frame, box())

        // 拖到布局左边那条窄边上、比布局还靠下的地方：贴回左边缘和底边
        val outside = preview_hit(
            null, 0.5f, 0.5f,
            hit_geometry(0.5f, 0.5f, -40f, 5000f, emptyList(), box().rect, metrics)
        )
        val plan = drop_plan_for(frame, outside, carried = button())!!

        assertThat(plan.container_uid).isEqualTo(frame.uid)
        assertThat(plan.hint).isEqualTo(drop_hint.POSITION)
        assertThat(plan.placement).containsExactly("layout_gravity", "bottom")
        assertThat(plan.frame!!.left).isEqualTo(0f)
        assertThat(plan.frame!!.top).isEqualTo(1180f)
        assertThat(describe_drop(frame, plan)).isEqualTo("松手：放到「帧布局」左下角")
    }

    @Test
    fun `dropping onto a child of a frame layout still uses the position inside the frame`() {
        val child = full("View")
        val frame = full("FrameLayout", children = listOf(child))
        val root = node("LinearLayout", children = listOf(frame))
        val metrics = fake_metrics(mapOf<Int?, container_box>(frame.uid to box()))

        // 子视图铺满整个帧布局：落在它右下角，等于落在帧布局的右下角
        val on_child = hit(child.uid, fx = 0.95f, fy = 0.95f, parent_fx = 0.95f, parent_fy = 0.95f, x = 684f, y = 1216f, metrics = metrics)
        val plan = drop_plan_for(root, on_child, carried = button())!!

        assertThat(plan.container_uid).isEqualTo(frame.uid)
        assertThat(plan.index).isEqualTo(1)
        assertThat(plan.placement).containsExactly("layout_gravity", "bottom|right")
    }

    @Test
    fun `a frame layout that wraps its content is measured from its top left only`() {
        val frame = node("FrameLayout")
        val root = node("LinearLayout", children = listOf(frame))
        // 刚拖进来的帧布局是自适应大小：现在只占 300 x 300 像素
        val metrics = fake_metrics(mapOf<Int?, container_box>(frame.uid to box(100f, 200f, 400f, 500f)))

        // 放得比它现在还大：不往回拉（容器会被新组件撑大），也没有中线可吸
        val plan = drop_plan_for(root, press(frame, 500f, 600f, metrics), carried = button())!!

        assertThat(plan.placement).containsExactly("layout_marginLeft", "150dp", "layout_marginTop", "175dp")
        assertThat(plan.frame!!.left).isEqualTo(400f)
        assertThat(plan.frame!!.top).isEqualTo(550f)
        assertThat(plan.row_snapped).isFalse()
        assertThat(plan.column_snapped).isFalse()
    }

    @Test
    fun `a component that fills an axis only moves along the other one`() {
        val frame = node("FrameLayout")
        val metrics = host_of(frame, box())
        val bar = carried_item(720f, 40f, fill_width = true, fill_height = false, grab_x = 360f, grab_y = 20f)

        val plan = drop_plan_for(frame, press(frame, 300f, 500f, metrics), carried = bar)!!

        // 左右没有位置可调；上下照常
        assertThat(plan.placement).containsExactly("layout_gravity", "center_vertical", "layout_marginBottom", "70dp")
        assertThat(plan.frame!!.left).isEqualTo(0f)
        assertThat(plan.frame!!.right).isEqualTo(720f)
        assertThat(plan.frame!!.top).isEqualTo(480f)
        assertThat(plan.guide_x).isNull()

        // 已有的组件填满宽度、右边留了一截：拖动只改上下，右边那一截不能被抹掉
        val seek_bar = node("SeekBar", "layout_width" to "match_parent", "layout_marginRight" to "16dp")
        frame.children.add(seek_bar)
        seek_bar.parent = frame
        val moved = drop_plan_for(
            frame, press(frame, 300f, 500f, metrics), moving_uid = seek_bar.uid,
            carried = carried_item(704f, 40f, fill_width = true, fill_height = false, grab_x = 0f, grab_y = 0f)
        )!!
        assertThat(moved.placement).containsExactly(
            "layout_gravity", "center_vertical", "layout_marginRight", "16dp", "layout_marginBottom", "60dp"
        )
    }

    @Test
    fun `a dragged component follows the finger from the point it was picked up at`() {
        val other = node("TextView")
        val moved = node("Button")
        val frame = node("FrameLayout", children = listOf(other, moved))
        // 按钮现在占 (100, 200) 到 (300, 300)；长按时手指按在离它左上角 (50, 25) 像素的地方
        val metrics = fake_metrics(mapOf(frame.uid to box()), mapOf(moved.uid to hit_rect(100f, 200f, 300f, 300f)))

        // 手指挪到 (260, 345)：按钮跟着挪 (110, 120)，手指捏住的还是同一个点
        val plan = drop_plan_for(
            frame, press(frame, 260f, 345f, metrics), moving_uid = moved.uid,
            carried = button(grab_x = 50f, grab_y = 25f)
        )!!

        assertThat(plan.frame!!.left).isEqualTo(210f)
        assertThat(plan.frame!!.top).isEqualTo(320f)
        assertThat(plan.placement).containsExactly(
            "layout_gravity", "center_horizontal", "layout_marginRight", "25dp", "layout_marginTop", "160dp"
        )
        // 只是在原地挪了挪：叠放的顺序不变（新拖进来的组件才加到最后）
        assertThat(plan.index).isEqualTo(1)
        assertThat(relocate_node(frame, moved.uid, plan)).isTrue()
        assertThat(frame.children.map { it.uid }).containsExactly(other.uid, moved.uid).inOrder()
        assertThat(moved.attrs).containsExactlyEntriesIn(plan.placement)
    }

    @Test
    fun `moving inside a frame layout rewrites the whole position and dropping in place changes nothing`() {
        val other = node("TextView")
        val button = node("Button", "id" to "btn", "layout_margin" to "16dp", "layout_gravity" to "bottom|right")
        val frame = node("FrameLayout", children = listOf(other, button))

        // 还落在右下角：位置一个字没变，不算修改，不记撤销
        val same = placed(frame, 1, mapOf("layout_margin" to "16dp", "layout_gravity" to "bottom|right"))
        assertThat(relocate_node(frame, button.uid, same)).isFalse()

        // 挪到别处：原来的边距、对齐全部作废（四边同值的 layout_margin 也拆掉），只留新的
        val elsewhere = placed(frame, 1, mapOf("layout_marginLeft" to "120dp", "layout_marginTop" to "40dp"))
        assertThat(relocate_node(frame, button.uid, elsewhere)).isTrue()
        assertThat(button.attrs).containsExactly("id", "btn", "layout_marginLeft", "120dp", "layout_marginTop", "40dp")
        assertThat(frame.children.map { it.uid }).containsExactly(other.uid, button.uid).inOrder()
    }

    @Test
    fun `a relative layout writes edge rules instead of gravity`() {
        val relative = full("RelativeLayout")
        val root = node("LinearLayout", children = listOf(relative))
        val metrics = fake_metrics(mapOf<Int?, container_box>(relative.uid to box()))

        // 正好落在正中
        val centered = drop_plan_for(root, press(relative, 360f, 640f, metrics), carried = button())!!
        assertThat(centered.placement).containsExactly("layout_centerInParent", "true")
        assertThat(centered.row_snapped).isTrue()
        assertThat(describe_drop(root, centered)).isEqualTo("松手：放到「相对布局」居中")

        // 相对布局里居中的组件不吃边距：没正好居中，就改成从左上角量过去
        val off_center = drop_plan_for(root, press(relative, 300f, 500f, metrics), carried = button())!!
        assertThat(off_center.placement).containsExactly("layout_marginLeft", "100dp", "layout_marginTop", "225dp")

        // 贴右下角
        val corner = drop_plan_for(root, press(relative, 700f, 1240f, metrics), carried = button())!!
        assertThat(corner.placement)
            .containsExactly("layout_alignParentRight", "true", "layout_alignParentBottom", "true")
    }

    @Test
    fun `a relative layout centres on the whole layout and a frame layout on the area inside its padding`() {
        val relative = node("RelativeLayout")
        val frame = node("FrameLayout")
        // 右边有 100 像素内边距：内边距以里的正中在 310，整个布局的正中在 360
        val padded = box(pad_right = 100f)

        val in_relative = drop_plan_for(relative, press(relative, 360f, 640f, host_of(relative, padded)), carried = button())!!
        assertThat(in_relative.placement).containsExactly("layout_centerInParent", "true")
        assertThat(in_relative.guide_x).isEqualTo(360f)

        // 离内边距以里的正中差了 50 像素，不在吸附距离以内：居中偏右 25dp
        val in_frame = drop_plan_for(frame, press(frame, 360f, 640f, host_of(frame, padded)), carried = button())!!
        assertThat(in_frame.placement).containsExactly("layout_gravity", "center", "layout_marginLeft", "25dp")
    }

    @Test
    fun `a card positions its children freely and an input container takes only one child`() {
        val card = node("CardView")
        val on_card = drop_plan_for(card, press(card, 368f, 630f, host_of(card, box())), carried = button())!!
        assertThat(on_card.hint).isEqualTo(drop_hint.POSITION)
        assertThat(on_card.placement).containsExactly("layout_gravity", "center")

        // 输入框容器里已经有一个输入框：再拖进去的东西放到容器后面
        val input = node("TextInputLayout", children = listOf(node("EditText")))
        val outer = node("LinearLayout", children = listOf(input))
        val beside = drop_plan_for(outer, hit(input.uid, children = listOf(row(0f, 200f))))!!
        assertThat(beside.container_uid).isEqualTo(outer.uid)
        assertThat(beside.anchor_uid).isEqualTo(input.uid)
        assertThat(beside.after_anchor).isTrue()
        // 空的输入框容器能放进第一个
        val empty = node("TextInputLayout")
        assertThat(drop_plan_for(empty, hit(empty.uid))!!.container_uid).isEqualTo(empty.uid)
    }

    @Test
    fun `rounding a margin to whole dp never pushes the component out of the container`() {
        val frame = node("FrameLayout")
        // 密度 3，容器 721 像素宽；组件 500 像素宽，拖到最左边。它的中线落在中间那一段，离正中 110.5 像素 = 36.83dp。
        // 吸附距离给成负的：哪儿都不吸，只看取整
        val metrics = fake_metrics(
            mapOf<Int?, container_box>(frame.uid to box(0f, 0f, 721f, 1280f), null to box(0f, 0f, 721f, 1280f)),
            px_per_dp = 3f,
            snap_distance_px = -1f
        )
        val wide = carried_item(500f, 100f, fill_width = false, fill_height = false, grab_x = 0f, grab_y = 0f)

        val plan = drop_plan_for(frame, press(frame, 0f, 300f, metrics), carried = wide)!!

        // 四舍五入是 37dp，那样左边会伸出容器一个多像素：只舍不入，收到 36dp
        assertThat(plan.placement).containsExactly(
            "layout_gravity", "center_horizontal", "layout_marginRight", "36dp", "layout_marginTop", "100dp"
        )
        assertThat(plan.frame!!.left).isEqualTo(2.5f)
        assertThat(plan.frame!!.right).isAtMost(721f)
    }

    @Test
    fun `the drop hint spells out the position the same way the xml will`() {
        assertThat(describe_position(mapOf("layout_marginLeft" to "83dp", "layout_marginTop" to "150dp"), row = 0, column = 0))
            .isEqualTo("距左 83dp、距上 150dp")
        assertThat(describe_position(mapOf("layout_marginRight" to "12dp"), row = 0, column = 2)).isEqualTo("距右 12dp、贴上")
        assertThat(describe_position(mapOf("layout_gravity" to "bottom|center_horizontal"), row = 2, column = 1))
            .isEqualTo("水平居中、贴下")
        assertThat(describe_position(mapOf("layout_gravity" to "center", "layout_marginTop" to "4dp"), row = 1, column = 1))
            .isEqualTo("水平居中、居中下偏 4dp")
    }

    @Test
    fun `a linear layout takes only the cross axis alignment from the drop`() {
        val vertical = node("LinearLayout", "orientation" to "vertical")
        val horizontal = node("LinearLayout", "orientation" to "horizontal")

        // 竖排：拖到右边那一条才靠右；往正中间放是最常见的，保持默认（不写属性）
        assertThat(placement_for(vertical, 0.9f, 0.05f)).containsExactly("layout_gravity", "right")
        assertThat(placement_for(vertical, 0.7f, 0.5f)).containsExactly("layout_gravity", "right")
        assertThat(placement_for(vertical, 0.5f, 0.95f)).isEmpty()
        assertThat(placement_for(vertical, 0.05f, 0.9f)).isEmpty()
        // 横排：拖到下面那一条才靠下
        assertThat(placement_for(horizontal, 0.05f, 0.95f)).containsExactly("layout_gravity", "bottom")
        assertThat(placement_for(horizontal, 0.9f, 0.5f)).isEmpty()
        assertThat(placement_for(horizontal, 0.9f, 0.05f)).isEmpty()
        // 网格、滚动视图里位置不由 layout_gravity 决定
        assertThat(placement_for(node("GridLayout"), 0.9f, 0.9f)).isEmpty()
        assertThat(placement_for(node("ScrollView"), 0.9f, 0.9f)).isEmpty()
    }

    @Test
    fun `the alignment shows up in the drop hint`() {
        val button = node("Button")
        val root = node("LinearLayout", "orientation" to "vertical", children = listOf(button))

        val plan = drop_plan_for(
            root,
            hit(button.uid, fy = 0.9f, parent_fx = 0.9f, parent_fy = 0.45f, y = 90f, children = listOf(row(0f, 100f)))
        )!!

        assertThat(plan.placement).containsExactly("layout_gravity", "right")
        assertThat(plan.cross_third).isEqualTo(2)
        assertThat(describe_drop(root, plan)).isEqualTo("松手：放在「按钮」下方，靠右")
    }

    @Test
    fun `gone children follow the visible sibling next to them`() {
        val gone = hit_rect(0f, 0f, 0f, 0f)
        val visible = row(100f, 200f)

        // 看不见的排在按钮前面：跟着按钮走，新组件插到按钮后面时它不会被落在前面
        assertThat(insertion_index(listOf(gone, visible), x = 0f, y = 50f, horizontal = false)).isEqualTo(0)
        assertThat(insertion_index(listOf(gone, visible), x = 0f, y = 150f, horizontal = false)).isEqualTo(2)
        assertThat(insertion_index(listOf(gone, visible), x = 0f, y = 400f, horizontal = false)).isEqualTo(2)
        // 看不见的排在最后：跟着前面的按钮走
        assertThat(insertion_index(listOf(visible, gone), x = 0f, y = 50f, horizontal = false)).isEqualTo(0)
        assertThat(insertion_index(listOf(visible, gone), x = 0f, y = 400f, horizontal = false)).isEqualTo(2)
        // 横排按中线比
        assertThat(insertion_index(listOf(column(0f, 100f), column(100f, 200f)), x = 140f, y = 0f, horizontal = true)).isEqualTo(1)
        assertThat(insertion_index(listOf(column(0f, 100f), column(100f, 200f)), x = 250f, y = 0f, horizontal = true)).isEqualTo(2)
        assertThat(insertion_index(emptyList(), x = 250f, y = 0f, horizontal = true)).isEqualTo(0)
        // 第 1 位前后画插入线用的兄弟：前面没有看得见的，后面是那个按钮
        val root = node("LinearLayout", children = listOf(node("Button"), node("Button")))
        val plan = drop_plan_for(root, hit(root.uid, y = 150f, children = listOf(gone, visible)))!!
        assertThat(plan.index).isEqualTo(2)
        assertThat(plan.before).isSameInstanceAs(visible)
        assertThat(plan.after).isNull()
    }

    @Test
    fun `a scroll container that already has content cannot take another child`() {
        val content = node("LinearLayout")
        val scroll = node("ScrollView", children = listOf(content))
        val root = node("LinearLayout", children = listOf(scroll))

        val on_scroll = drop_plan_for(root, hit(scroll.uid))!!
        // 拖到滚动视图自己的空白处：里面已经装满，退到外面放在滚动视图后面
        assertThat(on_scroll.container_uid).isEqualTo(root.uid)
        assertThat(on_scroll.index).isEqualTo(1)
        assertThat(on_scroll.anchor_uid).isEqualTo(scroll.uid)
        assertThat(on_scroll.after_anchor).isTrue()
        assertThat(on_scroll.hint).isEqualTo(drop_hint.LINE)
        assertThat(describe_drop(root, on_scroll)).isEqualTo("松手：放在「滚动视图」下方")
    }

    @Test
    fun `dropping on the content inside a scroll container adds to that content`() {
        val content = node("LinearLayout")
        val scroll = node("ScrollView", children = listOf(content))

        val plan = drop_plan_for(scroll, hit(content.uid))!!

        assertThat(plan.container_uid).isEqualTo(content.uid)
        assertThat(plan.placement).isEmpty()
        assertThat(describe_drop(scroll, plan)).isEqualTo("松手：放到「线性布局」最前面")
    }

    @Test
    fun `the content being dragged can be dropped back into its own scroll container`() {
        val content = node("LinearLayout")
        val scroll = node("ScrollView", children = listOf(content))
        val root = node("LinearLayout", children = listOf(scroll))

        // 正在拖的就是滚动视图里那块内容：对它来说滚动视图是空的，可以放回去
        val back = drop_plan_for(root, hit(scroll.uid), moving_uid = content.uid)!!
        assertThat(back.container_uid).isEqualTo(scroll.uid)
        assertThat(back.index).isEqualTo(0)
    }

    @Test
    fun `an empty scroll container accepts one child`() {
        val scroll = node("ScrollView")
        val root = node("LinearLayout", children = listOf(scroll))

        assertThat(drop_plan_for(root, hit(scroll.uid))!!.container_uid).isEqualTo(scroll.uid)
    }

    @Test
    fun `a full scroll container as the root has nowhere to drop`() {
        // 滚动视图里已经装着一个普通控件：不能再往滚动视图里加，它又是根，外面也没地方放
        val scroll = node("ScrollView", children = listOf(node("ImageView")))

        assertThat(drop_plan_for(scroll, hit(scroll.children.single().uid))).isNull()
        assertThat(drop_plan_for(scroll, hit(null))).isNull()
        assertThat(describe_drop(scroll, null)).isNull()
    }

    @Test
    fun `a widget as the root cannot hold anything`() {
        val root = node("Button")

        assertThat(drop_plan_for(root, hit(root.uid))).isNull()
        assertThat(drop_plan_for(root, hit(null))).isNull()
    }

    @Test
    fun `the dragged node does not count as a sibling`() {
        val a = node("Button")
        val b = node("Button")
        val root = node("LinearLayout", children = listOf(a, b))

        // 拖着 a 拖到 b 的下半边：b 算在前面，a 应该排到 b 后面（去掉 a 之后是第 1 位）
        val plan = drop_plan_for(root, hit(b.uid, fy = 0.9f, parent_fy = 0.75f, y = 150f, children = listOf(row(100f, 200f))), moving_uid = a.uid)!!

        assertThat(plan.index).isEqualTo(1)
        assertThat(plan.total).isEqualTo(1)
        assertThat(plan.anchor_uid).isEqualTo(b.uid)
        assertThat(describe_drop(root, plan)).isEqualTo("松手：放在「按钮」下方")
    }

    /* ---------- 挪动已有组件 ---------- */

    private fun plan(container: d_node, index: Int, placement: Map<String, String> = emptyMap()) =
        drop_plan(container_uid = container.uid, index = index, total = container.children.size, placement = placement)

    /** 帧 / 相对布局里的落点：位置属性是按落点算好的（见上面「按落点自由放置」那一节）。 */
    private fun placed(container: d_node, index: Int, placement: Map<String, String>) =
        drop_plan(container_uid = container.uid, index = index, total = container.children.size, hint = drop_hint.POSITION, placement = placement)

    @Test
    fun `relocate reorders a node inside its parent`() {
        val a = node("Button")
        val b = node("TextView")
        val c = node("ImageView")
        val root = node("LinearLayout", children = listOf(a, b, c))

        assertThat(relocate_node(root, b.uid, plan(root, 2))).isTrue()
        assertThat(root.children.map { it.uid }).containsExactly(a.uid, c.uid, b.uid).inOrder()
        assertThat(b.parent).isSameInstanceAs(root)

        assertThat(relocate_node(root, b.uid, plan(root, 0))).isTrue()
        assertThat(root.children.map { it.uid }).containsExactly(b.uid, a.uid, c.uid).inOrder()
    }

    @Test
    fun `dropping a node where it already was is not a change`() {
        val a = node("Button")
        val b = node("Button")
        val root = node("LinearLayout", children = listOf(a, b))

        assertThat(relocate_node(root, b.uid, plan(root, 1))).isFalse()
        assertThat(relocate_node(root, b.uid, plan(root, 99))).isFalse()
        assertThat(root.children.map { it.uid }).containsExactly(a.uid, b.uid).inOrder()
    }

    @Test
    fun `relocate into another container drops attributes that only the old one understood`() {
        val frame = node("FrameLayout")
        val weighted = node("TextView", "layout_weight" to "1", "layout_gravity" to "right", "id" to "tv")
        val root = node("LinearLayout", children = listOf(frame, weighted))

        val moved = relocate_node(
            root, weighted.uid, placed(frame, 0, mapOf("layout_gravity" to "bottom|center_horizontal"))
        )

        assertThat(moved).isTrue()
        assertThat(frame.children.single()).isSameInstanceAs(weighted)
        assertThat(weighted.parent).isSameInstanceAs(frame)
        assertThat(root.children).containsExactly(frame)
        assertThat(weighted.attrs).containsExactly("id", "tv", "layout_gravity", "bottom|center_horizontal")
    }

    @Test
    fun `relocate into a relative layout writes edge rules and clears gravity`() {
        val relative = node("RelativeLayout")
        val button = node("Button", "layout_gravity" to "center")
        val root = node("LinearLayout", children = listOf(relative, button))

        relocate_node(root, button.uid, placed(relative, 0, mapOf("layout_alignParentBottom" to "true")))

        assertThat(button.attrs).containsExactly("layout_alignParentBottom", "true")
    }

    @Test
    fun `reordering inside a linear layout does not touch the alignment but moving to the other side does`() {
        val right_aligned = node("Button", "layout_gravity" to "right")
        val other = node("Button")
        val root = node("LinearLayout", "orientation" to "vertical", children = listOf(right_aligned, other))

        // 沿着右边拖到下面：顺序变了，对齐照旧
        assertThat(relocate_node(root, right_aligned.uid, plan(root, 1, mapOf("layout_gravity" to "right")))).isTrue()
        assertThat(right_aligned.attrs["layout_gravity"]).isEqualTo("right")
        // 再拖到左边：变成左对齐（默认位置，属性去掉）
        assertThat(relocate_node(root, right_aligned.uid, plan(root, 0))).isTrue()
        assertThat(right_aligned.attrs).doesNotContainKey("layout_gravity")
        assertThat(relocate_node(root, right_aligned.uid, plan(root, 1, mapOf("layout_gravity" to "center_horizontal")))).isTrue()
        assertThat(right_aligned.attrs["layout_gravity"]).isEqualTo("center_horizontal")
    }

    @Test
    fun `a horizontal linear layout compares the vertical part of the alignment`() {
        val button = node("Button", "layout_gravity" to "bottom")
        val row_layout = node("LinearLayout", "orientation" to "horizontal", children = listOf(button, node("TextView")))

        assertThat(relocate_node(row_layout, button.uid, plan(row_layout, 0, mapOf("layout_gravity" to "bottom")))).isFalse()
        assertThat(relocate_node(row_layout, button.uid, plan(row_layout, 0, mapOf("layout_gravity" to "center_vertical")))).isTrue()
        assertThat(button.attrs["layout_gravity"]).isEqualTo("center_vertical")
    }

    @Test
    fun `a container cannot be dropped inside itself`() {
        val inner = node("FrameLayout")
        val outer = node("FrameLayout", children = listOf(inner))
        val root = node("LinearLayout", children = listOf(outer))

        assertThat(relocate_node(root, outer.uid, plan(inner, 0))).isFalse()
        assertThat(relocate_node(root, outer.uid, plan(outer, 0))).isFalse()
        assertThat(relocate_node(root, 12345, plan(root, 0))).isFalse()
        assertThat(outer.parent).isSameInstanceAs(root)
        assertThat(root.children).containsExactly(outer)
    }

    /* ---------- 撤销历史 ---------- */

    @Test
    fun `history walks back and forward through separate edits`() {
        val root = node("LinearLayout")
        val history = designer_history(root, initial_selection = null)

        assertThat(history.can_undo).isFalse()
        assertThat(history.undo()).isNull()

        root.attrs["text"] = "a"
        history.record(root, 7, merge_key = "attr:7:text")
        root.attrs["text"] = "b"
        history.record(root, 8, merge_key = "attr:8:text")
        root.attrs["text"] = "c"
        history.record(root, 9, merge_key = "attr:9:text")

        val back = history.undo()!!
        assertThat(back.tree!!.attrs["text"]).isEqualTo("b")
        assertThat(back.selected_uid).isEqualTo(8)
        assertThat(history.can_redo).isTrue()

        val forward = history.redo()!!
        assertThat(forward.tree!!.attrs["text"]).isEqualTo("c")
        assertThat(forward.selected_uid).isEqualTo(9)
        assertThat(history.can_redo).isFalse()
    }

    @Test
    fun `typing in the same field is one undo step`() {
        val root = node("TextView")
        val history = designer_history(root, null)
        val key = "attr:${root.uid}:text"

        listOf("你", "你好", "你好，").forEach { history.record(root.apply { attrs["text"] = it }, null, merge_key = key) }

        val back = history.undo()!!
        assertThat(back.tree!!.attrs).doesNotContainKey("text")
        assertThat(history.can_undo).isFalse()
    }

    @Test
    fun `editing another attribute starts a new step`() {
        val root = node("TextView")
        val history = designer_history(root, null)

        history.record(root.apply { attrs["text"] = "a" }, null, merge_key = "attr:1:text")
        history.record(root.apply { attrs["text"] = "ab" }, null, merge_key = "attr:1:text")
        history.record(root.apply { attrs["hint"] = "h" }, null, merge_key = "attr:1:hint")

        val back = history.undo()!!
        assertThat(back.tree!!.attrs["text"]).isEqualTo("ab")
        assertThat(back.tree.attrs).doesNotContainKey("hint")
    }

    @Test
    fun `an undo followed by a new edit drops the redo branch`() {
        val root = node("LinearLayout")
        val history = designer_history(root, null)

        history.record(root.apply { attrs["a"] = "1" }, null, merge_key = "a1")
        history.record(root.apply { attrs["b"] = "2" }, null, merge_key = "b2")
        history.undo()

        root.attrs.remove("b")
        root.attrs["c"] = "3"
        history.record(root, null, merge_key = "c3")

        assertThat(history.can_redo).isFalse()
        assertThat(history.undo()!!.tree!!.attrs).containsExactly("a", "1")
    }

    @Test
    fun `history keeps its own copy of the tree`() {
        val root = node("TextView", "text" to "before")
        val history = designer_history(root, null)
        history.record(root, null, merge_key = "k")

        // 录进去之后再改树，不应该改到历史里的快照
        root.attrs["text"] = "after"

        assertThat(history.undo()!!.tree!!.attrs["text"]).isEqualTo("before")
    }

    @Test
    fun `deleting the whole layout is an undoable step`() {
        val root = node("LinearLayout")
        val history = designer_history(root, root.uid)

        history.record(null, null, merge_key = "delete-root")
        assertThat(history.undo()!!.tree!!.uid).isEqualTo(root.uid)
        assertThat(history.redo()!!.tree).isNull()
    }

    /* ---------- 预览视图和节点的对应 ---------- */

    /** 测试用的假视图树。 */
    private class fake_view(val name: String, val children: List<fake_view> = emptyList())

    private fun shape_of(root: d_node): preview_snapshot = preview_snapshot_of(root, revision = 1)

    @Test
    fun `views are matched to nodes by hierarchy even when no node has an id`() {
        val root = node(
            "LinearLayout",
            children = listOf(
                node("TextView"),
                node(
                    "FrameLayout",
                    children = listOf(node("Button"), node("Button"))
                ),
                node("EditText")
            )
        )
        val button_views = listOf(fake_view("b1"), fake_view("b2"))
        val view_root = fake_view(
            "line",
            listOf(
                fake_view("text"),
                fake_view("frame", button_views),
                fake_view("edit")
            )
        )

        val bound = bind_preview_views(shape_of(root), view_root) { it.children }

        val nodes = listOf(root, root.children[0], root.children[1], root.children[1].children[0], root.children[1].children[1], root.children[2])
        assertThat(bound).hasSize(6)
        assertThat(bound[nodes[0].uid]!!.name).isEqualTo("line")
        assertThat(bound[nodes[2].uid]!!.name).isEqualTo("frame")
        assertThat(bound[nodes[4].uid]).isSameInstanceAs(button_views[1])
        assertThat(bound[nodes[5].uid]!!.name).isEqualTo("edit")
    }

    @Test
    fun `children inside a compound widget are never mistaken for nodes`() {
        // NumberPicker 内部自带 3 个子视图，但节点树里它是叶子
        val picker = node("NumberPicker")
        val root = node("LinearLayout", children = listOf(picker, node("Button")))
        val view_root = fake_view(
            "line",
            listOf(
                fake_view("picker", listOf(fake_view("input"), fake_view("input"), fake_view("input"))),
                fake_view("button")
            )
        )

        val bound = bind_preview_views(shape_of(root), view_root) { it.children }

        assertThat(bound).hasSize(3)
        assertThat(bound[picker.uid]!!.name).isEqualTo("picker")
        assertThat(bound[root.children[1].uid]!!.name).isEqualTo("button")
    }

    @Test
    fun `a container whose child count disagrees leaves its subtree unmatched`() {
        val child = node("Button")
        val inner = node("LinearLayout", children = listOf(child))
        val root = node("FrameLayout", children = listOf(inner, node("TextView")))
        // 视图树里这个容器只有 0 个子视图，和节点的 1 个对不上
        val view_root = fake_view("frame", listOf(fake_view("inner"), fake_view("text")))

        val bound = bind_preview_views(shape_of(root), view_root) { it.children }

        assertThat(bound.containsKey(child.uid)).isFalse()
        assertThat(bound[inner.uid]!!.name).isEqualTo("inner")
        // 跳过对不上的整棵子树之后，后面的节点仍然对得上
        assertThat(bound[root.children[1].uid]!!.name).isEqualTo("text")
    }

    @Test
    fun `snapshot carries xml and document order shapes`() {
        val root = node("LinearLayout", children = listOf(node("Button"), node("TextView")))

        val snapshot = preview_snapshot_of(root, revision = 3)

        assertThat(snapshot.xml).contains("<LinearLayout>")
        assertThat(snapshot.revision).isEqualTo(3)
        assertThat(snapshot.shapes.map { it.uid }).containsExactly(root.uid, root.children[0].uid, root.children[1].uid).inOrder()
        assertThat(snapshot.shapes[0].subtree_size).isEqualTo(3)
        assertThat(snapshot.shapes[1].subtree_size).isEqualTo(1)
    }

    @Test
    fun `snapshots without an explicit revision never share a number`() {
        val root = node("LinearLayout")

        val first = preview_snapshot_of(root)
        val second = preview_snapshot_of(root)

        assertThat(second.revision).isGreaterThan(first.revision)
    }

    /* ---------- 点按、长按、拖动 ---------- */

    private class fake_clock {
        val pending = mutableListOf<Pair<Runnable, Long>>()
        var now = 0L
        fun advance(ms: Long) {
            now += ms
            val due = pending.filter { it.second <= now }
            due.forEach { pending.remove(it); it.first.run() }
        }
    }

    private class fake_drag {
        val starts = mutableListOf<Pair<Float, Float>>()
        val moves = mutableListOf<Pair<Float, Float>>()
        val long_ends = mutableListOf<Pair<Float, Float>>()
        var ends = 0
        var cancelled_ends = 0
    }

    private fun observer(
        clock: fake_clock,
        taps: MutableList<Pair<Float, Float>>,
        longs: MutableList<Pair<Float, Float>>,
        draggable: Boolean = true,
        drag: fake_drag? = null
    ) = tap_observer(
        long_press_timeout_ms = 400L,
        slop_px = 8f,
        drag_slop_px = 12f,
        schedule = { r, delay -> clock.pending += r to (clock.now + delay) },
        cancel = { r -> clock.pending.removeAll { it.first === r } },
        on_tap = { x, y -> taps += x to y },
        on_long_press = { x, y ->
            longs += x to y
            draggable
        },
        on_long_press_end = { x, y -> drag?.let { it.long_ends += x to y } },
        on_drag_start = { x, y -> drag?.let { it.starts += x to y } },
        on_drag_move = { x, y -> drag?.let { it.moves += x to y } },
        on_drag_end = { cancelled -> drag?.let { if (cancelled) it.cancelled_ends++ else it.ends++ } }
    )

    @Test
    fun `a short press without movement is a tap`() {
        val clock = fake_clock()
        val taps = mutableListOf<Pair<Float, Float>>()
        val longs = mutableListOf<Pair<Float, Float>>()
        val o = observer(clock, taps, longs)

        o.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        o.on_event(tap_observer.ACTION_MOVE, 12f, 14f)
        clock.advance(100L)
        o.on_event(tap_observer.ACTION_UP, 12f, 14f)

        assertThat(taps).containsExactly(12f to 14f)
        assertThat(longs).isEmpty()
    }

    @Test
    fun `holding still long enough is a long press and not a tap`() {
        val clock = fake_clock()
        val taps = mutableListOf<Pair<Float, Float>>()
        val longs = mutableListOf<Pair<Float, Float>>()
        val drag = fake_drag()
        val o = observer(clock, taps, longs, drag = drag)

        o.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        clock.advance(400L)
        o.on_event(tap_observer.ACTION_UP, 10f, 10f)

        assertThat(longs).containsExactly(10f to 10f)
        assertThat(taps).isEmpty()
        // 长按之后没拖就松手：这是普通的长按，不是拖动
        assertThat(drag.long_ends).containsExactly(10f to 10f)
        assertThat(drag.starts).isEmpty()
        assertThat(drag.ends).isEqualTo(0)
        assertThat(o.dragging).isFalse()
    }

    @Test
    fun `long press then move drags and release ends the drag`() {
        val clock = fake_clock()
        val taps = mutableListOf<Pair<Float, Float>>()
        val longs = mutableListOf<Pair<Float, Float>>()
        val drag = fake_drag()
        val o = observer(clock, taps, longs, drag = drag)

        o.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        clock.advance(400L)
        assertThat(o.dragging).isFalse()
        // 长按之后手指抖了一下，没超过拖动的门槛
        o.on_event(tap_observer.ACTION_MOVE, 18f, 18f)
        assertThat(o.dragging).isFalse()
        assertThat(drag.starts).isEmpty()
        o.on_event(tap_observer.ACTION_MOVE, 30f, 40f)
        assertThat(o.dragging).isTrue()
        o.on_event(tap_observer.ACTION_MOVE, 40f, 60f)
        o.on_event(tap_observer.ACTION_UP, 45f, 70f)

        assertThat(drag.starts).containsExactly(30f to 40f)
        assertThat(drag.moves).containsExactly(40f to 60f)
        assertThat(drag.ends).isEqualTo(1)
        assertThat(drag.cancelled_ends).isEqualTo(0)
        assertThat(drag.long_ends).isEmpty()
        assertThat(taps).isEmpty()
        assertThat(longs).containsExactly(10f to 10f)
        assertThat(o.dragging).isFalse()
        // 松手之后新手势从头算
        o.on_event(tap_observer.ACTION_DOWN, 50f, 50f)
        o.on_event(tap_observer.ACTION_UP, 50f, 50f)
        assertThat(taps).containsExactly(50f to 50f)
    }

    @Test
    fun `a long press on something that cannot be dragged never starts a drag`() {
        val clock = fake_clock()
        val drag = fake_drag()
        val o = observer(clock, mutableListOf(), mutableListOf(), draggable = false, drag = drag)

        o.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        clock.advance(400L)
        o.on_event(tap_observer.ACTION_MOVE, 80f, 80f)
        o.on_event(tap_observer.ACTION_UP, 90f, 90f)

        assertThat(o.dragging).isFalse()
        assertThat(drag.starts).isEmpty()
        assertThat(drag.ends).isEqualTo(0)
        assertThat(drag.long_ends).isEmpty()
    }

    @Test
    fun `cancelling or resetting during a drag reports a cancelled drag`() {
        val clock = fake_clock()
        val cancelled = fake_drag()
        val o = observer(clock, mutableListOf(), mutableListOf(), drag = cancelled)
        o.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        clock.advance(400L)
        o.on_event(tap_observer.ACTION_MOVE, 40f, 40f)
        o.on_event(tap_observer.ACTION_CANCEL, 40f, 40f)
        assertThat(cancelled.cancelled_ends).isEqualTo(1)
        assertThat(cancelled.ends).isEqualTo(0)
        assertThat(o.dragging).isFalse()

        val reset = fake_drag()
        val o2 = observer(clock, mutableListOf(), mutableListOf(), drag = reset)
        o2.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        clock.advance(400L)
        o2.on_event(tap_observer.ACTION_MOVE, 40f, 40f)
        o2.reset()
        assertThat(reset.cancelled_ends).isEqualTo(1)
        assertThat(o2.dragging).isFalse()
        // 作废之后迟到的抬起不再触发任何回调
        o2.on_event(tap_observer.ACTION_UP, 40f, 40f)
        assertThat(reset.ends).isEqualTo(0)
    }

    @Test
    fun `scrolling is neither a tap nor a long press nor a drag`() {
        val clock = fake_clock()
        val taps = mutableListOf<Pair<Float, Float>>()
        val longs = mutableListOf<Pair<Float, Float>>()
        val drag = fake_drag()
        val o = observer(clock, taps, longs, drag = drag)

        o.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        o.on_event(tap_observer.ACTION_MOVE, 10f, 60f)
        clock.advance(1000L)
        o.on_event(tap_observer.ACTION_MOVE, 10f, 120f)
        o.on_event(tap_observer.ACTION_UP, 10f, 120f)

        assertThat(taps).isEmpty()
        assertThat(longs).isEmpty()
        assertThat(drag.starts).isEmpty()
        assertThat(drag.ends).isEqualTo(0)
    }

    @Test
    fun `moving within the touch slop still counts as a tap`() {
        val clock = fake_clock()
        val taps = mutableListOf<Pair<Float, Float>>()
        val o = observer(clock, taps, mutableListOf())

        o.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        o.on_event(tap_observer.ACTION_MOVE, 14f, 14f)
        o.on_event(tap_observer.ACTION_UP, 14f, 14f)

        assertThat(taps).hasSize(1)
    }

    @Test
    fun `a cancelled gesture produces nothing`() {
        val clock = fake_clock()
        val taps = mutableListOf<Pair<Float, Float>>()
        val longs = mutableListOf<Pair<Float, Float>>()
        val o = observer(clock, taps, longs)
        o.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        o.on_event(tap_observer.ACTION_CANCEL, 10f, 10f)
        clock.advance(1000L)

        assertThat(taps).isEmpty()
        assertThat(longs).isEmpty()
    }

    @Test
    fun `a new press after a long press is tracked fresh`() {
        val clock = fake_clock()
        val taps = mutableListOf<Pair<Float, Float>>()
        val longs = mutableListOf<Pair<Float, Float>>()
        val o = observer(clock, taps, longs)

        o.on_event(tap_observer.ACTION_DOWN, 10f, 10f)
        clock.advance(400L)
        o.on_event(tap_observer.ACTION_UP, 10f, 10f)
        o.on_event(tap_observer.ACTION_DOWN, 50f, 50f)
        o.on_event(tap_observer.ACTION_UP, 50f, 50f)

        assertThat(longs).containsExactly(10f to 10f)
        assertThat(taps).containsExactly(50f to 50f)
    }

    /* ---------- 可以可视化编辑的文件 ---------- */

    private fun make_file(relative_path: String): File {
        val file = File(temp_folder.root, relative_path)
        file.parentFile.mkdirs()
        file.writeText("<LinearLayout/>")
        return file
    }

    @Test
    fun `layout files list layout xml first and leave out hidden and tool directories`() {
        val layout = make_file("layout.xml")
        val note = make_file("floats/note.xml")
        val main = make_file("main.xml")
        make_file("gostudio/sdk.xml")
        make_file("bin/AndroidManifest.xml")
        make_file(".gostudio/preview.xml")
        make_file("deep/a/b/c/d/e/f/too_deep.xml")
        make_file("src/app.go")
        temp_folder.newFolder("images", "empty_dir")

        val files = layout_xml_files_in(temp_folder.root)

        assertWithMessage(files.joinToString { it.path }).that(files)
            .containsExactly(layout, main, note).inOrder()
    }

    @Test
    fun `labels are file names unless two files share one`() {
        val project = temp_folder.root
        val layout = make_file("layout.xml")
        val root_note = make_file("note.xml")
        val float_note = make_file("floats/note.xml")

        val all = listOf(layout, root_note, float_note)

        assertThat(layout_file_label(layout, project, all)).isEqualTo("layout.xml")
        assertThat(layout_file_label(root_note, project, all)).isEqualTo("note.xml")
        assertThat(layout_file_label(float_note, project, all)).isEqualTo("floats/note.xml")
        assertThat(layout_file_label(float_note, project, listOf(layout, float_note))).isEqualTo("note.xml")
    }

    @Test
    fun `the file being edited is always in the list`() {
        val listed = make_file("layout.xml")
        val unlisted = make_file("brand_new.xml")

        val files = with_file(listOf(listed), unlisted)

        assertThat(files).containsExactly(listed, unlisted).inOrder()
        assertThat(with_file(files, unlisted)).isEqualTo(files)
    }

    /* ---------- 输入处理 ---------- */

    @Test
    fun `xml attribute values are escaped so typed text survives a save`() {
        assertThat(escape_xml_attr("a & b")).isEqualTo("a &amp; b")
        assertThat(escape_xml_attr("1 < 2 > 0")).isEqualTo("1 &lt; 2 &gt; 0")
        assertThat(escape_xml_attr("say \"hi\"")).isEqualTo("say &quot;hi&quot;")
        assertThat(escape_xml_attr("第一行\n第二行")).isEqualTo("第一行&#10;第二行")
        assertThat(escape_xml_attr("a\tb")).isEqualTo("a&#9;b")
        assertThat(escape_xml_attr("普通文本")).isEqualTo("普通文本")
    }

    @Test
    fun `serialize escapes every attribute value`() {
        val root = node("TextView", "text" to "A & B \"C\"", children = listOf(node("Button", "text" to "<x>")))

        val xml = serialize(root)

        assertThat(xml).contains("text=\"A &amp; B &quot;C&quot;\"")
        assertThat(xml).contains("text=\"&lt;x&gt;\"")
    }

    @Test
    fun `numeric and id inputs are filtered`() {
        assertThat(filter_numeric_input("1a6.d")).isEqualTo("16.")
        assertThat(filter_id_input("9my id-1")).isEqualTo("myid1")
        assertThat(filter_id_input("我的id")).isEqualTo("id")
        assertThat(dimension_number("16dp")).isEqualTo("16")
        assertThat(dimension_number("22.5sp")).isEqualTo("22.5")
        assertThat(dimension_number("match_parent")).isEmpty()
        assertThat(dimension_number("")).isEmpty()
        assertThat(is_dimension_value("16dp")).isTrue()
        assertThat(is_dimension_value("22.5sp")).isTrue()
        assertThat(is_dimension_value("16")).isFalse()
        assertThat(is_dimension_value("16dpx")).isFalse()
    }

    /* ---------- 属性分组 ---------- */

    @Test
    fun `attributes are grouped with content first and unknown ones last`() {
        val groups = property_groups_for(
            listOf("id", "layout_width", "text", "someCustomThing", "textSize", "visibility")
        )

        assertThat(groups.map { it.title }).containsExactly("内容", "外观", "尺寸与位置", "行为", "其他属性").inOrder()
        assertThat(groups[0].attrs).containsExactly("text")
        assertThat(groups[1].attrs).containsExactly("textSize")
        assertThat(groups[2].attrs).containsExactly("layout_width")
        assertThat(groups[3].attrs).containsExactly("visibility")
        assertThat(groups[4].attrs).containsExactly("someCustomThing")
    }

    @Test
    fun `empty groups are left out`() {
        val groups = property_groups_for(listOf("text", "hint"))

        assertThat(groups.map { it.title }).containsExactly("内容")
    }

    @Test
    fun `input type and line count are editable for text inputs`() {
        val edit = attrs_for("EditText", "LinearLayout")
        val text = attrs_for("TextView", "LinearLayout")
        val button = attrs_for("Button", "LinearLayout")

        assertThat(edit).containsAtLeast("inputType", "lines", "layout_weight")
        assertThat(text).contains("lines")
        assertThat(text).doesNotContain("inputType")
        assertThat(button).doesNotContain("lines")
        assertThat(property_spec_for("inputType").kind).isEqualTo(property_kind.SINGLE_CHOICE)
        assertThat(property_display("inputType", "textPassword")).isEqualTo("密码")
        assertThat(property_display("layout_width", "wrap_content")).isEqualTo("自适应")
        assertThat(property_spec_for("lines").kind).isEqualTo(property_kind.NUMBER)
    }
}
