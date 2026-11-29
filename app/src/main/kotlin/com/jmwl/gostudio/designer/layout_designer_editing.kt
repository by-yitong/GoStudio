package com.jmwl.gostudio.designer

import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * 布局设计器的纯逻辑：不碰 Compose 和 View，可以在 JVM 单元测试里直接跑。
 * 树模型、控件清单、属性类型见 layout_designer_activity.kt。
 */

/* ---------- 节点查找与增删 ---------- */

internal fun find_by_uid(root: d_node?, uid: Int?): d_node? {
    if (root == null || uid == null) return null
    if (root.uid == uid) return root
    root.children.forEach { child -> find_by_uid(child, uid)?.let { return it } }
    return null
}

/** 这个节点和它里面全部节点的编号。拖动一个布局时整棵子树都要从命中检测里排除。 */
internal fun subtree_uids(node: d_node): Set<Int> {
    val result = mutableSetOf<Int>()
    fun walk(current: d_node) {
        result += current.uid
        current.children.forEach(::walk)
    }
    walk(node)
    return result
}

/** 新建一个组件节点，带上该类型的默认属性；root 为空时 id 从 1 开始编号。 */
internal fun new_node(tag: String, root: d_node?): d_node =
    d_node(tag, default_attrs(tag, root ?: d_node("")))

/**
 * 把 [node] 放进布局并返回新的根：
 * - 布局本来是空的：[node] 成为根；
 * - [container] 为空或不是容器：放到根的末尾（这时候不看 [index]）；
 * - 否则插到 [container] 的第 [index] 位，越界时夹到首尾。
 */
internal fun insert_node(current_root: d_node?, node: d_node, container: d_node?, index: Int): d_node {
    if (current_root == null) return node
    val parent = container?.takeIf { it.is_container } ?: current_root
    val at = if (parent === container) index.coerceIn(0, parent.children.size) else parent.children.size
    parent.children.add(at, node)
    node.parent = parent
    return current_root
}

/* ---------- 拖拽落点：几何信息 ---------- */

/** 虚拟屏幕坐标里的一个矩形（px，还没乘预览的缩放比）。 */
internal class hit_rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** 宽高为 0（gone 的组件）：不占位置，画不出插入线。 */
    val is_empty get() = right <= left || bottom <= top
    val center_x get() = (left + right) / 2f
    val center_y get() = (top + bottom) / 2f
}

/**
 * 落点处的几何信息，都是虚拟屏幕坐标（px）。点选用不到，拖拽落点要按位置算时才用。
 *
 * @property parent_fx parent_fy 落点在最上层节点的父容器里的相对位置（0..1）；最上层节点就是根时等于它自身的位置
 * @property x y 落点坐标
 * @property children 目标容器（最上层节点是容器就是它，否则是它的父容器）的各个子节点的范围，按子节点顺序。
 * 正在被拖动的那个节点不在里面，所以它的长度 = 容器里除它以外的子组件数。
 * @property root 根布局的范围
 */
internal class hit_geometry(
    val parent_fx: Float,
    val parent_fy: Float,
    val x: Float,
    val y: Float,
    val children: List<hit_rect>,
    val root: hit_rect
)

/**
 * 预览里某个位置的命中结果：最上层的节点（[uid]，null 表示落在布局外面），以及这个位置在它内部的上/下、左/右比例（0..1）。
 * [geometry] 只有预览宿主会填，桌面预览里可以为空。
 */
internal class preview_hit(val uid: Int?, val fx: Float, val fy: Float, val geometry: hit_geometry? = null)

/* ---------- 拖拽落点：推断放哪 ---------- */

/** 只能放一个子组件的容器：里面已经有内容时不能再往里加。 */
private val SINGLE_CHILD_CONTAINERS = setOf("ScrollView", "HorizontalScrollView", "NestedScrollView")

/** 子组件沿一条轴依次排的容器：拖到哪个位置，就按位置插到第几个。 */
private val FLOWING_CONTAINERS = setOf("LinearLayout", "RadioGroup", "TableLayout", "TableRow")

/** 容器里的子组件是不是横着排的：决定「放在前面还是后面」是左右还是上下。 */
internal fun flows_horizontally(parent: d_node): Boolean = when (parent.tag) {
    "TableRow" -> true
    "LinearLayout", "RadioGroup" -> parent.attrs["orientation"] == "horizontal"
    else -> false
}

/** 落点提示画成什么样。 */
internal enum class drop_hint {
    /** 排列类容器：贴着兄弟组件画一条插入线。 */
    LINE,

    /** 帧 / 相对布局：落点所在的那一格九宫格高亮。 */
    REGION,

    /** 其他容器：整个容器描一圈。 */
    CONTAINER
}

/**
 * 一次拖拽的放置位置。
 *
 * @param container_uid 放进哪个容器；null 表示布局是空的，新组件直接成为根
 * @param index 在容器子组件里的位置（正在拖动的那个节点不计入）
 * @param total 容器里原有的子组件数（同样不含正在拖动的节点）
 * @param anchor_uid 落点压着的那个兄弟组件（只用来写提示文字）
 * @param after_anchor true = 插在它后面（下方 / 右侧），false = 前面
 * @param placement 按落点该给组件设的属性：帧布局里的 layout_gravity、相对布局的贴边规则、
 * 线性布局里垂直于排列方向的对齐。为空表示用默认位置
 * @param region_row region_column 帧 / 相对布局里落点所在的九宫格格子（0..2）
 * @param cross_third 排列类容器里，落点在垂直于排列方向的那一轴上落在前 / 中 / 后哪一段（0..2）
 * @param along_horizontal 排列类容器是横着排的（插入线画竖线）
 * @param before after 插入线两侧的兄弟组件范围；插在最前 / 最后时对应的一侧为 null
 */
internal class drop_plan(
    val container_uid: Int?,
    val index: Int,
    val total: Int = index,
    val anchor_uid: Int? = null,
    val after_anchor: Boolean = false,
    val hint: drop_hint = drop_hint.CONTAINER,
    val placement: Map<String, String> = emptyMap(),
    val region_row: Int = 0,
    val region_column: Int = 0,
    val cross_third: Int = 0,
    val along_horizontal: Boolean = false,
    val before: hit_rect? = null,
    val after: hit_rect? = null
)

/**
 * 推断把组件拖到某个位置后应该放在哪。
 *
 * 位置是有意义的：拖在线性布局顶部的空白处就插到最前面，拖到帧布局的右下角就贴右下角，
 * 拖到按钮的下半边就排在它后面。只有拖到布局外面、且根布局装不下位置信息时才是简单地加到末尾。
 *
 * @param hit 预览里的命中结果；不在预览区里时为 null（放不了）
 * @param moving_uid 正在拖动的是布局里已有的节点时传它的编号：它自己不参与落点推断，
 * 算出来的位置是「把它拿走之后」的位置
 */
internal fun drop_plan_for(root: d_node?, hit: preview_hit?, moving_uid: Int? = null): drop_plan? {
    if (hit == null) return null
    if (root == null) return drop_plan(container_uid = null, index = 0)

    val leaf = find_by_uid(root, hit.uid)
    val geometry = hit.geometry
    if (leaf == null) return outside_plan(root, geometry, moving_uid)

    if (leaf.is_container) {
        if (leaf.tag in SINGLE_CHILD_CONTAINERS && leaf.children.any { it.uid != moving_uid }) {
            return place_after(leaf, moving_uid)
        }
        return into(leaf, hit.fx, hit.fy, geometry, anchor = null, anchor_fx = 0f, anchor_fy = 0f, moving_uid)
    }

    val parent = leaf.parent ?: return null
    if (parent.tag in SINGLE_CHILD_CONTAINERS) return place_after(parent, moving_uid)
    val parent_fx = geometry?.parent_fx ?: hit.fx
    val parent_fy = geometry?.parent_fy ?: hit.fy
    return into(parent, parent_fx, parent_fy, geometry, leaf, hit.fx, hit.fy, moving_uid)
}

/** 落在布局外面的空白上：默认加到根的末尾；拖在根布局的最前面（上面 / 左边）就插到最前面。 */
private fun outside_plan(root: d_node, geometry: hit_geometry?, moving_uid: Int?): drop_plan? {
    if (!root.is_container) return null
    val others = root.children.count { it.uid != moving_uid }
    // 滚动视图这类只放一个子组件的容器，里面已经有内容时外面这块空白放不了
    if (root.tag in SINGLE_CHILD_CONTAINERS && others > 0) return null
    if (geometry == null || root.tag !in FLOWING_CONTAINERS) return drop_plan(root.uid, others, total = others)
    val before_layout = if (flows_horizontally(root)) geometry.x < geometry.root.left else geometry.y < geometry.root.top
    return drop_plan(
        container_uid = root.uid,
        index = if (before_layout) 0 else others,
        total = others,
        hint = drop_hint.LINE,
        along_horizontal = flows_horizontally(root)
    )
}

/**
 * 放进容器 [container]：[container_fx] [container_fy] 是落点在它里面的相对位置。
 * [anchor] 是落点压着的那个直接子组件（落在容器自己的空白上时为 null），fx / fy 是落点在它内部的位置。
 */
private fun into(
    container: d_node,
    container_fx: Float,
    container_fy: Float,
    geometry: hit_geometry?,
    anchor: d_node?,
    anchor_fx: Float,
    anchor_fy: Float,
    moving_uid: Int?
): drop_plan {
    val others = container.children.count { it.uid != moving_uid }
    val direct_child = anchor?.takeIf { it.parent === container }
    val horizontal = flows_horizontally(container)
    val placement = placement_for(container, container_fx, container_fy)

    if (container.tag !in FLOWING_CONTAINERS) {
        val positioned = container.tag == "FrameLayout" || container.tag == "RelativeLayout"
        return drop_plan(
            container_uid = container.uid,
            index = others,
            total = others,
            anchor_uid = direct_child?.uid,
            hint = if (positioned) drop_hint.REGION else drop_hint.CONTAINER,
            placement = if (positioned) placement else emptyMap(),
            region_row = third(container_fy),
            region_column = third(container_fx)
        )
    }

    val children = geometry?.children.orEmpty()
    val index = when {
        geometry != null -> insertion_index(children, geometry.x, geometry.y, horizontal)
        // 没有几何信息（桌面预览、单测）：退回按落点在兄弟组件的上/下半边判断
        direct_child != null -> {
            val after = if (horizontal) anchor_fx >= 0.5f else anchor_fy >= 0.5f
            container.children.takeWhile { it !== direct_child }.count { it.uid != moving_uid } + (if (after) 1 else 0)
        }
        else -> others
    }
    // 正在拖动的节点不算，所以 anchor 的序号也按「去掉它之后」数
    val anchor_index = direct_child
        ?.let { anchor -> container.children.takeWhile { it !== anchor }.count { it.uid != moving_uid } }
        ?: -1
    val (before, after) = line_neighbours(children, index)
    return drop_plan(
        container_uid = container.uid,
        index = index,
        total = others,
        anchor_uid = direct_child?.uid,
        after_anchor = anchor_index >= 0 && index > anchor_index,
        hint = drop_hint.LINE,
        placement = placement,
        cross_third = if (placement.isEmpty()) 0 else 2,
        along_horizontal = horizontal,
        before = before,
        after = after
    )
}

/**
 * 落点在排列类容器里该插到第几个：数一数中线在落点前面的子组件有几个。
 *
 * 看不见的子组件（gone）没有位置，让它跟着看得见的兄弟走：后面还有看得见的就跟着后面那个
 * （新组件插到它后面时它不会被甩下），排到最后了就跟着前面那个。
 */
internal fun insertion_index(children: List<hit_rect>, x: Float, y: Float, horizontal: Boolean): Int {
    val passed = BooleanArray(children.size)
    // 先按「前面那个看得见的兄弟」定，排在最后的看不见的子组件就用这个结果
    var previous = false
    children.forEachIndexed { index, rect ->
        if (!rect.is_empty) previous = if (horizontal) rect.center_x <= x else rect.center_y <= y
        passed[index] = previous
    }
    // 再从后往前改一遍：后面还有看得见的兄弟的，改成跟着后面那个
    var next: Boolean? = null
    for (index in children.indices.reversed()) {
        if (children[index].is_empty) {
            next?.let { passed[index] = it }
        } else {
            next = passed[index]
        }
    }
    return passed.count { it }
}

/** 插入线两侧看得见的兄弟：第 [index] 位之前最近的一个、第 [index] 位起最近的一个。 */
private fun line_neighbours(children: List<hit_rect>, index: Int): Pair<hit_rect?, hit_rect?> {
    var before: hit_rect? = null
    var after: hit_rect? = null
    children.forEachIndexed { position, rect ->
        if (rect.is_empty) return@forEachIndexed
        if (position < index) before = rect else if (after == null) after = rect
    }
    return before to after
}

/** 单子节点容器已经装满：退到它外面，放在它后面。它自己就是根时没地方放。 */
private fun place_after(node: d_node, moving_uid: Int?): drop_plan? {
    val outer = node.parent ?: return null
    val index = outer.children.indexOf(node)
    if (index < 0) return null
    val others = outer.children.count { it.uid != moving_uid }
    val horizontal = flows_horizontally(outer)
    return drop_plan(
        container_uid = outer.uid,
        index = index + 1,
        total = others,
        anchor_uid = node.uid,
        after_anchor = true,
        hint = if (outer.tag in FLOWING_CONTAINERS) drop_hint.LINE else drop_hint.CONTAINER,
        along_horizontal = horizontal
    )
}

/* ---------- 拖拽落点：位置换算成属性 ---------- */

/** 相对布局里决定子组件位置的几个布尔属性。 */
internal val RELATIVE_RULE_ATTRS = listOf(
    "layout_centerInParent", "layout_centerHorizontal", "layout_centerVertical",
    "layout_alignParentTop", "layout_alignParentBottom", "layout_alignParentLeft", "layout_alignParentRight"
)

/** layout_weight 只对线性布局一族有意义。 */
private val WEIGHT_CONTAINERS = setOf("LinearLayout", "RadioGroup", "TableLayout", "TableRow")

/** 运行时会给子组件的 layout_gravity 生效的父容器。 */
private val GRAVITY_CONTAINERS = setOf("LinearLayout", "RadioGroup", "FrameLayout", "TableLayout")

/** 相对位置分成三段：不到 1/3 是前，超过 2/3 是后，中间是中。返回 0 / 1 / 2。 */
internal fun third(fraction: Float): Int = when {
    fraction < 1f / 3f -> 0
    fraction > 2f / 3f -> 2
    else -> 1
}

/** 帧布局里的 layout_gravity：左上（默认）返回 null，两个方向都居中简写成 center。 */
internal fun frame_gravity(vertical: Int, horizontal: Int): String? {
    val vertical_part = when (vertical) {
        1 -> "center_vertical"
        2 -> "bottom"
        else -> null
    }
    val horizontal_part = when (horizontal) {
        1 -> "center_horizontal"
        2 -> "right"
        else -> null
    }
    if (vertical_part == null && horizontal_part == null) return null
    if (vertical_part == "center_vertical" && horizontal_part == "center_horizontal") return "center"
    return listOfNotNull(vertical_part, horizontal_part).joinToString("|")
}

/** 相对布局里的贴边规则：落点在哪一格，就贴哪两条边（左上是默认位置，不用设）。 */
internal fun relative_rules(vertical: Int, horizontal: Int): Map<String, String> {
    if (vertical == 1 && horizontal == 1) return mapOf("layout_centerInParent" to "true")
    val rules = mutableMapOf<String, String>()
    when (vertical) {
        1 -> rules["layout_centerVertical"] = "true"
        2 -> rules["layout_alignParentBottom"] = "true"
    }
    when (horizontal) {
        1 -> rules["layout_centerHorizontal"] = "true"
        2 -> rules["layout_alignParentRight"] = "true"
    }
    return rules
}

/**
 * 落点在容器里的位置该换算成哪些属性。
 * 帧 / 相对布局里两个方向都有意义（九宫格）；线性布局只看垂直于排列方向的那一轴，而且只有拖到靠另一边的那一条才设；
 * 别的容器里位置由别的东西决定（网格的格子、表格的列），不设。
 */
internal fun placement_for(container: d_node, fx: Float, fy: Float): Map<String, String> {
    val vertical = third(fy)
    val horizontal = third(fx)
    return when (container.tag) {
        "FrameLayout" -> frame_gravity(vertical, horizontal)?.let { mapOf("layout_gravity" to it) } ?: emptyMap()
        "RelativeLayout" -> relative_rules(vertical, horizontal)
        "LinearLayout", "RadioGroup" -> {
            // 只认「明显拖到了另一头」：竖排时拖到右侧那一条设成靠右，横排时拖到下面那一条设成靠下。
            // 往列表正中间放是最常见的动作，不该因此被改成居中——想要别的对齐去属性面板里设
            val cross = if (flows_horizontally(container)) {
                if (fy > 2f / 3f) "bottom" else null
            } else {
                if (fx > 2f / 3f) "right" else null
            }
            cross?.let { mapOf("layout_gravity" to it) } ?: emptyMap()
        }
        else -> emptyMap()
    }
}

/** 九宫格格子的中文名，用在拖动时的提示里。 */
internal fun region_name(row: Int, column: Int): String = when (row to column) {
    0 to 0 -> "左上"
    0 to 1 -> "上方居中"
    0 to 2 -> "右上"
    1 to 0 -> "左侧居中"
    1 to 1 -> "居中"
    1 to 2 -> "右侧居中"
    2 to 0 -> "左下"
    2 to 1 -> "下方居中"
    else -> "右下"
}

/** 从 layout_gravity 的值里读出它在两个方向上各属于前 / 中 / 后哪一段。 */
internal fun gravity_region(value: String?): Pair<Int, Int> {
    val parts = value.orEmpty().split("|", ",", " ").map { it.trim() }.filter { it.isNotEmpty() }
    val vertical = when {
        "bottom" in parts -> 2
        "center_vertical" in parts || "center" in parts -> 1
        else -> 0
    }
    val horizontal = when {
        "right" in parts || "end" in parts -> 2
        "center_horizontal" in parts || "center" in parts -> 1
        else -> 0
    }
    return vertical to horizontal
}

/** 拖到某个位置时跟在手指旁的提示；返回 null 表示这里不能放。 */
internal fun describe_drop(root: d_node?, plan: drop_plan?): String? {
    if (plan == null) return null
    if (plan.container_uid == null) return "松手：设为根布局"
    val container = find_by_uid(root, plan.container_uid) ?: return null
    val container_name = tag_cn(container.tag)
    when (plan.hint) {
        drop_hint.REGION -> return "松手：放到「$container_name」${region_name(plan.region_row, plan.region_column)}"
        drop_hint.CONTAINER -> return "松手：放进「$container_name」"
        drop_hint.LINE -> Unit
    }
    val alignment = plan.placement["layout_gravity"]?.let { value ->
        when (value) {
            "center_horizontal" -> "水平居中"
            "right" -> "靠右"
            "center_vertical" -> "垂直居中"
            "bottom" -> "靠下"
            else -> null
        }
    }
    val suffix = alignment?.let { "，$it" } ?: ""
    val anchor = plan.anchor_uid?.let { find_by_uid(root, it) }
    if (anchor != null && anchor.parent === container) {
        val side = when {
            !flows_horizontally(container) && plan.after_anchor -> "下方"
            !flows_horizontally(container) -> "上方"
            plan.after_anchor -> "右侧"
            else -> "左侧"
        }
        return "松手：放在「${tag_cn(anchor.tag)}」$side$suffix"
    }
    return when {
        plan.index == 0 -> "松手：放到「$container_name」最前面$suffix"
        plan.index >= plan.total -> "松手：加到「$container_name」末尾$suffix"
        else -> "松手：放到「$container_name」第 ${plan.index + 1} 位$suffix"
    }
}

/* ---------- 放置位置换算成属性 ---------- */

private fun d_node.set_or_remove(attr: String, value: String?) {
    if (value == null) attrs.remove(attr) else attrs[attr] = value
}

/**
 * 把布局里已有的节点 [uid] 挪到 [plan] 指定的位置（换容器、换顺序、换对齐）。原地修改，调用方负责之后发布新树。
 *
 * 返回 false 表示没有任何变化（在原地放下），这时候不要记撤销历史。
 * 换了容器时，原来容器特有的属性会跟着清掉（线性布局的权重拿到帧布局里没有意义）；
 * 同一个容器里只是挪了挪顺序时，落点那一侧和它现在的一致就保留原来的写法，不无故改属性。
 */
internal fun relocate_node(root: d_node, uid: Int, plan: drop_plan): Boolean {
    val node = find_by_uid(root, uid) ?: return false
    val container = plan.container_uid?.let { find_by_uid(root, it) }?.takeIf { it.is_container } ?: return false
    // 不能放进自己或自己的子布局
    if (node === container || is_descendant(container, node)) return false

    val old_parent = node.parent
    val old_index = old_parent?.children?.indexOf(node) ?: -1
    val same_parent = old_parent === container
    val attrs_before = node.attrs.toMap()

    old_parent?.children?.remove(node)
    val at = plan.index.coerceIn(0, container.children.size)
    container.children.add(at, node)
    node.parent = container

    if (!same_parent) drop_attrs_invalid_for(node, container.tag)
    apply_placement(node, container, plan.placement, same_parent)

    return !same_parent || at != old_index || node.attrs != attrs_before
}

internal fun is_descendant(node: d_node, of: d_node): Boolean {
    var current = node.parent
    while (current != null) {
        if (current === of) return true
        current = current.parent
    }
    return false
}

/** 换了容器：把在新容器里不生效的属性清掉，免得留下误导人的写法。 */
private fun drop_attrs_invalid_for(node: d_node, container_tag: String) {
    if (container_tag !in WEIGHT_CONTAINERS) node.attrs.remove("layout_weight")
    if (container_tag != "RelativeLayout") node.attrs.keys.removeAll { it in RELATIVE_RULE_ATTRS }
    if (container_tag !in GRAVITY_CONTAINERS) node.attrs.remove("layout_gravity")
    if (container_tag != "GridLayout") {
        node.attrs.keys.removeAll { it == "layout_row" || it == "layout_rowSpan" || it == "layout_columnSpan" }
        if (container_tag != "TableRow") node.attrs.remove("layout_column")
    }
}

/**
 * 按落点给 [node] 设位置属性。
 *
 * @param same_parent 还在原来的容器里：这时只有落点那一侧和它现在的位置不一样才改，
 * 这样上下挪动顺序不会顺手把它改成别的对齐
 */
private fun apply_placement(node: d_node, container: d_node, placement: Map<String, String>, same_parent: Boolean) {
    when (container.tag) {
        "FrameLayout" -> {
            val wanted = placement["layout_gravity"]
            if (same_parent && gravity_region(wanted) == gravity_region(node.attrs["layout_gravity"])) return
            node.set_or_remove("layout_gravity", wanted)
        }
        "RelativeLayout" -> {
            val rules = placement.filterKeys { it in RELATIVE_RULE_ATTRS }
            if (same_parent && node.attrs.filterKeys { it in RELATIVE_RULE_ATTRS } == rules) return
            node.attrs.keys.removeAll { it in RELATIVE_RULE_ATTRS }
            node.attrs.putAll(rules)
        }
        "LinearLayout", "RadioGroup" -> {
            val wanted = placement["layout_gravity"]
            // 线性布局只看垂直于排列方向的那一轴：竖排看左右，横排看上下。比较时也只比这一轴
            val (wanted_vertical, wanted_horizontal) = gravity_region(wanted)
            val (current_vertical, current_horizontal) = gravity_region(node.attrs["layout_gravity"])
            val unchanged = if (flows_horizontally(container)) {
                wanted_vertical == current_vertical
            } else {
                wanted_horizontal == current_horizontal
            }
            if (same_parent && unchanged) return
            node.set_or_remove("layout_gravity", wanted)
        }
    }
}

/* ---------- 撤销 / 重做 ---------- */

/**
 * 撤销历史：每一步存一份树的深拷贝和当时的选中节点（uid 不变，所以撤销后选中的还是那个组件）。
 *
 * 连着改同一个地方只算一步：[record] 带上 [merge_key]（比如「某节点某属性」），和上一步相同就替换掉
 * 上一步的快照，而不是再压一步。这样在文本框里连打十个字，撤销一次就退回打字之前。
 */
internal class designer_history(initial: d_node?, initial_selection: Int?) {
    private class entry(val tree: d_node?, val selected_uid: Int?)

    private val entries = mutableListOf(entry(initial?.deep_copy(), initial_selection))
    private var index = 0
    private var last_merge_key: String? = null

    val can_undo: Boolean get() = index > 0
    val can_redo: Boolean get() = index < entries.lastIndex

    /** 一次修改之后调用。tree 会被拷一份存起来，调用方之后继续改自己的树不会影响历史。 */
    fun record(tree: d_node?, selected_uid: Int?, merge_key: String? = null) {
        val snapshot = entry(tree?.deep_copy(), selected_uid)
        if (merge_key != null && merge_key == last_merge_key) {
            entries[index] = snapshot
            return
        }
        while (entries.size > index + 1) entries.removeAt(entries.lastIndex)
        entries.add(snapshot)
        index = entries.lastIndex
        last_merge_key = merge_key
    }

    internal class restore(val tree: d_node?, val selected_uid: Int?)

    fun undo(): restore? {
        if (!can_undo) return null
        index--
        last_merge_key = null
        return entries[index].let { restore(it.tree?.deep_copy(), it.selected_uid) }
    }

    fun redo(): restore? {
        if (!can_redo) return null
        index++
        last_merge_key = null
        return entries[index].let { restore(it.tree?.deep_copy(), it.selected_uid) }
    }
}

/* ---------- 预览渲染用的树快照 ---------- */

/** 快照版本号全局递增：切换文件后每个文件的计数都从头开始，光靠单个文件的计数会和预览里正在显示的那一版撞号。 */
private val snapshot_revision = AtomicInteger()

/**
 * 交给预览去渲染的一份树：XML 原文，加上按文档顺序排好的节点形状。
 * 形状用来把渲染出来的 View 和节点一一对上——不走 id，没有 id 的组件也能点选。
 */
internal class preview_snapshot(
    val xml: String,
    val shapes: List<node_shape>,
    val revision: Int
) {
    class node_shape(val uid: Int, val is_container: Boolean, val child_count: Int, val subtree_size: Int)
}

internal fun preview_snapshot_of(root: d_node, revision: Int = snapshot_revision.incrementAndGet()): preview_snapshot {
    val shapes = mutableListOf<preview_snapshot.node_shape>()
    fun walk(node: d_node): Int {
        val before = shapes.size
        var subtree = 1
        node.children.forEach { subtree += walk(it) }
        shapes.add(before, preview_snapshot.node_shape(node.uid, node.is_container, node.children.size, subtree))
        return subtree
    }
    walk(root)
    return preview_snapshot(serialize(root), shapes, revision)
}

/**
 * 把节点（文档顺序）和渲染出来的视图按层级一一对上，返回 uid → 视图。
 *
 * 只沿着「容器节点 ↔ 容器视图」往下走：复合控件内部自带的子视图（数字选择器里的输入框之类）不参与。
 * 某个容器的子视图数和子节点数对不上时，它下面的节点一律不对上——宁可点不到，也不能点错。
 *
 * @param children_of 取一个视图的直接子视图
 */
internal fun <V> bind_preview_views(
    snapshot: preview_snapshot,
    root_view: V,
    children_of: (V) -> List<V>
): Map<Int, V> {
    val result = HashMap<Int, V>()
    fun bind(view_index: Int, view: V): Int {
        val shape = snapshot.shapes[view_index]
        result[shape.uid] = view
        var next = view_index + 1
        val children = children_of(view)
        if (shape.is_container && children.size == shape.child_count) {
            for (child in children) next = bind(next, child)
        } else {
            next += shape.subtree_size - 1
        }
        return next
    }
    bind(0, root_view)
    return result
}

/* ---------- 点按、长按、拖动的识别 ---------- */

/**
 * 识别预览上的「点一下」「长按」和「长按之后拖动」。滚动不算点按。
 *
 * 手势事件由预览宿主的 dispatchTouchEvent 统一转交：即使被子控件消费了也看得到，
 * 所以滚动视图能照常滚动，同时照样能点选。定时器通过 [schedule] / [cancel] 注入，测试时不需要 Looper。
 *
 * 长按到了先问 [on_long_press]：按住的东西能拖走（返回 true）就进入待拖状态，之后手指移动超过
 * [drag_slop_px] 开始拖动；一直没动就松手，是普通的长按（[on_long_press_end]）。
 *
 * @param slop_px 手指移动超过这个距离就不算点按了
 * @param drag_slop_px 长按之后移动超过这个距离才算开始拖动：比 [slop_px] 大一些，长按时手的轻微抖动不会把组件拖走
 */
internal class tap_observer(
    private val long_press_timeout_ms: Long,
    private val slop_px: Float,
    private val drag_slop_px: Float,
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val on_tap: (x: Float, y: Float) -> Unit,
    private val on_long_press: (x: Float, y: Float) -> Boolean,
    private val on_long_press_end: (x: Float, y: Float) -> Unit = { _, _ -> },
    private val on_drag_start: (x: Float, y: Float) -> Unit = { _, _ -> },
    private val on_drag_move: (x: Float, y: Float) -> Unit = { _, _ -> },
    private val on_drag_end: (cancelled: Boolean) -> Unit = { _ -> }
) {
    private enum class phase {
        /** 没有手指在屏上。 */
        NONE,

        /** 按下了，还没到长按的时间。 */
        PRESSED,

        /** 长按到了，按住的东西可以拖走，等手指移动。 */
        HELD,

        /** 正在拖动。 */
        DRAGGING,

        /** 这个手势已经不可能是点按或拖动了（滚动中、长按在不能拖的东西上），只等它结束。 */
        DEAD
    }

    private var state = phase.NONE
    private var down_x = 0f
    private var down_y = 0f
    private val fire_long_press = Runnable {
        if (state == phase.PRESSED) {
            state = if (on_long_press(down_x, down_y)) phase.HELD else phase.DEAD
        }
    }

    /** 正在拖动（长按之后手指移动了，还没松开）。 */
    val dragging: Boolean get() = state == phase.DRAGGING

    /** 长按选中了一个可以拖走的东西，手指还没动够：接下来一动就是拖动。 */
    val held: Boolean get() = state == phase.HELD

    /** [action] 取值同 MotionEvent：0 = 按下，1 = 抬起，2 = 移动，3 = 取消。只转交第一个手指的事件。 */
    fun on_event(action: Int, x: Float, y: Float) {
        when (action) {
            ACTION_DOWN -> {
                state = phase.PRESSED
                down_x = x
                down_y = y
                schedule(fire_long_press, long_press_timeout_ms)
            }
            ACTION_MOVE -> when (state) {
                phase.PRESSED -> if (squared_distance(x, y) > slop_px * slop_px) cancel_gesture()
                phase.HELD -> if (squared_distance(x, y) > drag_slop_px * drag_slop_px) {
                    state = phase.DRAGGING
                    on_drag_start(x, y)
                }
                phase.DRAGGING -> on_drag_move(x, y)
                else -> Unit
            }
            ACTION_UP -> {
                cancel(fire_long_press)
                when (state) {
                    phase.PRESSED -> on_tap(x, y)
                    phase.HELD -> on_long_press_end(x, y)
                    phase.DRAGGING -> on_drag_end(false)
                    else -> Unit
                }
                state = phase.NONE
            }
            else -> {
                cancel(fire_long_press)
                if (state == phase.DRAGGING) on_drag_end(true)
                state = phase.NONE
            }
        }
    }

    private fun squared_distance(x: Float, y: Float): Float {
        val dx = x - down_x
        val dy = y - down_y
        return dx * dx + dy * dy
    }

    private fun cancel_gesture() {
        cancel(fire_long_press)
        state = phase.DEAD
    }

    /** 宿主不再接收手势（被移除）时调用：作废进行中的手势，别让一个迟到的长按再触发。 */
    fun reset() {
        cancel(fire_long_press)
        if (state == phase.DRAGGING) on_drag_end(true)
        state = phase.NONE
    }

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
    }
}

/* ---------- 可以可视化编辑的文件 ---------- */

/** 列文件时跳过的子目录：SDK、构建产物、第三方依赖，里面不会有用户自己的界面布局。 */
private val SKIPPED_LAYOUT_DIRS = setOf("gostudio", "bin", "vendor")

/**
 * 项目里可以可视化编辑的 xml 布局文件：根目录的排在前面（layout.xml 第一），子目录里的排在后面。
 * 隐藏目录不进（.git、.gostudio 之类）。
 */
internal fun layout_xml_files_in(project_dir: File): List<File> {
    val top_level = project_dir.listFiles { file -> file.isFile && file.name.endsWith(".xml", ignoreCase = true) }
        ?.sortedWith(compareByDescending<File> { it.name == "layout.xml" }.thenBy { it.name.lowercase() })
        .orEmpty()
    val nested = mutableListOf<File>()

    fun walk(dir: File, depth: Int) {
        if (depth > 4) return
        val sub_dirs = dir.listFiles { file -> file.isDirectory }
            ?.filter { !it.name.startsWith(".") && it.name !in SKIPPED_LAYOUT_DIRS }
            ?.sortedBy { it.name.lowercase() }
            ?: return
        sub_dirs.forEach { sub_dir ->
            sub_dir.listFiles { file -> file.isFile && file.name.endsWith(".xml", ignoreCase = true) }
                ?.sortedBy { it.name.lowercase() }
                ?.let { nested += it }
            walk(sub_dir, depth + 1)
        }
    }
    walk(project_dir, 0)
    return top_level + nested
}

/** 列表补上 [extra]（当前正在编辑的文件可能还没被列进来）。 */
internal fun with_file(files: List<File>, extra: File): List<File> =
    if (files.any { it.absolutePath == extra.absolutePath }) files else files + extra

/**
 * 标签上显示的名字：一般就是文件名；几个目录里有同名文件时（根目录一个 note.xml、floats 里一个）显示相对路径。
 */
internal fun layout_file_label(file: File, project_dir: File, all: List<File>): String {
    if (all.count { it.name == file.name } < 2) return file.name
    return runCatching {
        project_dir.canonicalFile.toPath().relativize(file.canonicalFile.toPath()).toString()
    }.getOrDefault(file.name)
}

/* ---------- 属性值的输入处理 ---------- */

/** 尺寸 / 数值输入框只认数字和小数点。 */
internal fun filter_numeric_input(text: String): String = text.filter { it.isDigit() || it == '.' }

/**
 * ID 是要在 Go 代码里当标识符用的（app.Button("btn") 生成的字段名由它来）：
 * 只留 ASCII 字母、数字、下划线，开头不能是数字。
 */
internal fun filter_id_input(text: String): String =
    text.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }
        .dropWhile { it.isDigit() }
        .take(40)

/** 从尺寸值里取出数字部分给输入框显示：「16dp」→「16」，没设置或不是数字 → 空串。 */
internal fun dimension_number(value: String): String = filter_numeric_input(value.takeWhile { !it.isLetter() })

private val dimension_value = Regex("^-?\\d+(\\.\\d+)?(dp|sp|px)$")

/** 尺寸值是不是「数字 + 单位」的完整写法。 */
internal fun is_dimension_value(value: String): Boolean = dimension_value.matches(value)
