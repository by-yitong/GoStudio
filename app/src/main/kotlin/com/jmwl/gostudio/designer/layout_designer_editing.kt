package com.jmwl.gostudio.designer

import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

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
 * @property metrics 预览宿主才提供的量（容器的内边距、节点自己的范围、密度），帧 / 相对布局按落点换算边距要用。
 * 桌面预览和没带几何信息的单测里为 null，这时帧布局只能知道放进了哪个容器
 */
internal class hit_geometry(
    val parent_fx: Float,
    val parent_fy: Float,
    val x: Float,
    val y: Float,
    val children: List<hit_rect>,
    val root: hit_rect,
    val metrics: preview_metrics? = null
)

/**
 * 预览里某个位置的命中结果：最上层的节点（[uid]，null 表示落在布局外面），以及这个位置在它内部的上/下、左/右比例（0..1）。
 * [geometry] 只有预览宿主会填，桌面预览里可以为空。
 */
internal class preview_hit(val uid: Int?, val fx: Float, val fy: Float, val geometry: hit_geometry? = null)

/* ---------- 帧 / 相对布局：按落点自由放置 ---------- */

/**
 * 一个容器在虚拟屏幕里的范围和它自己的内边距（px）。子组件的边距是从内边距以里量的。
 */
internal class container_box(
    val rect: hit_rect,
    val padding_left: Float,
    val padding_top: Float,
    val padding_right: Float,
    val padding_bottom: Float
) {
    /** 内边距以里的那一块：子组件能放的范围。 */
    val content get() = hit_rect(
        rect.left + padding_left,
        rect.top + padding_top,
        rect.right - padding_right,
        rect.bottom - padding_bottom
    )
}

/**
 * 预览宿主才拿得到的量：把落点换算成边距时要用。单测里传一份记好了数的，桌面预览里为 null。
 */
internal interface preview_metrics {
    /** 1dp 等于多少虚拟屏幕像素。边距写进 XML 用 dp，落点量出来的是像素。 */
    val px_per_dp: Float

    /** 手指离中线或边缘多近（虚拟屏幕像素）就吸上去。 */
    val snap_distance_px: Float

    /** 节点自己的完整范围（虚拟屏幕坐标，不被滚动容器裁掉）；这个节点现在看不见时为 null。 */
    fun node_rect(uid: Int): hit_rect?

    /** 容器（[uid] 为 null 是根布局）的范围和内边距。 */
    fun container_of(uid: Int?): container_box?
}

/**
 * 正拖着的东西：刚从组件栏拖出来的新组件，或者预览里被拿起来的那个节点。都是虚拟屏幕像素。
 *
 * @param width height 它自然的大小
 * @param fill_width fill_height 这条轴上是不是填满父容器（match_parent）：是的话这条轴上没有位置可调
 * @param grab_x grab_y 手指捏在它左上角的哪儿；从组件栏拖出来的是捏在正中间
 */
internal class carried_item(
    val width: Float,
    val height: Float,
    val fill_width: Boolean,
    val fill_height: Boolean,
    val grab_x: Float,
    val grab_y: Float
)

/* ---------- 拖拽落点：推断放哪 ---------- */

/** 只能放一个子组件的容器：里面已经有内容时不能再往里加。 */
private val SINGLE_CHILD_CONTAINERS = setOf("ScrollView", "HorizontalScrollView", "NestedScrollView", "TextInputLayout")

/** 子组件沿一条轴依次排的容器：拖到哪个位置，就按位置插到第几个。 */
private val FLOWING_CONTAINERS = setOf("LinearLayout", "RadioGroup", "TableLayout", "TableRow")

/** 子组件可以放在任意位置上的容器：落点换算成「对齐 + 边距」（见 [free_position]）。 */
internal val POSITIONED_CONTAINERS = setOf("FrameLayout", "RelativeLayout", "CardView")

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

    /** 帧 / 相对布局：组件跟着手指走，画一个松手后它占的那块地方的框；吸到中线或边缘上时把参考线拉出来。 */
    POSITION,

    /** 其他容器（或者帧布局里拿不到位置信息时）：整个容器描一圈。 */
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
 * @param placement 按落点该给组件设的属性：帧 / 相对布局里的对齐加边距、线性布局里垂直于排列方向的对齐。
 * 为空表示用默认位置
 * @param region_row region_column 帧 / 相对布局里两个方向上各靠哪一头（0 是上 / 左，1 是中间，2 是下 / 右）
 * @param frame 帧 / 相对布局里松手后组件占的那块地方（虚拟屏幕坐标）
 * @param row_snapped column_snapped 这个方向是不是吸到了中线或边缘上
 * @param guide_x guide_y 吸附时参考线的位置（虚拟屏幕坐标），没吸附是 null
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
    val frame: hit_rect? = null,
    val row_snapped: Boolean = false,
    val column_snapped: Boolean = false,
    val guide_x: Float? = null,
    val guide_y: Float? = null,
    val cross_third: Int = 0,
    val along_horizontal: Boolean = false,
    val before: hit_rect? = null,
    val after: hit_rect? = null
)

/**
 * 推断把组件拖到某个位置后应该放在哪。
 *
 * 位置是有意义的：拖在线性布局顶部的空白处就插到最前面，拖到帧布局里手指所指的地方就落在那儿
 * （靠近中线或边缘时会吸上去），拖到按钮的下半边就排在它后面。只有拖到布局外面、且根布局装不下位置信息时才是简单地加到末尾。
 *
 * @param hit 预览里的命中结果；不在预览区里时为 null（放不了）
 * @param moving_uid 正在拖动的是布局里已有的节点时传它的编号：它自己不参与落点推断，
 * 算出来的位置是「把它拿走之后」的位置
 * @param carried 正拖着的东西有多大、手指捏在它哪儿。帧 / 相对布局里按落点定位时要用；没传就当成一个点
 */
internal fun drop_plan_for(
    root: d_node?,
    hit: preview_hit?,
    moving_uid: Int? = null,
    carried: carried_item? = null
): drop_plan? {
    if (hit == null) return null
    if (root == null) return drop_plan(container_uid = null, index = 0)

    val leaf = find_by_uid(root, hit.uid)
    val geometry = hit.geometry
    val moving_node = moving_uid?.let { find_by_uid(root, it) }
    if (leaf == null) return outside_plan(root, geometry, moving_uid, moving_node, carried)

    if (leaf.is_container) {
        if (leaf.tag in SINGLE_CHILD_CONTAINERS && leaf.children.any { it.uid != moving_uid }) {
            return place_after(leaf, moving_uid)
        }
        return into(leaf, hit.fx, hit.fy, geometry, anchor = null, anchor_fx = 0f, anchor_fy = 0f, moving_uid, moving_node, carried)
    }

    val parent = leaf.parent ?: return null
    if (parent.tag in SINGLE_CHILD_CONTAINERS) return place_after(parent, moving_uid)
    val parent_fx = geometry?.parent_fx ?: hit.fx
    val parent_fy = geometry?.parent_fy ?: hit.fy
    return into(parent, parent_fx, parent_fy, geometry, leaf, hit.fx, hit.fy, moving_uid, moving_node, carried)
}

/**
 * 落在布局外面的空白上：默认加到根的末尾；拖在根布局的最前面（上面 / 左边）就插到最前面。
 * 根布局是帧 / 相对布局时照样按位置放：落在它外面的那一点贴回最近的边上。
 */
private fun outside_plan(
    root: d_node,
    geometry: hit_geometry?,
    moving_uid: Int?,
    moving_node: d_node?,
    carried: carried_item?
): drop_plan? {
    if (!root.is_container) return null
    val others = root.children.count { it.uid != moving_uid }
    // 滚动视图这类只放一个子组件的容器，里面已经有内容时外面这块空白放不了
    if (root.tag in SINGLE_CHILD_CONTAINERS && others > 0) return null
    val metrics = geometry?.metrics
    if (root.tag in POSITIONED_CONTAINERS && geometry != null && metrics != null) {
        metrics.container_of(null)?.let { box ->
            return positioned_plan(root, geometry, box, moving_uid, moving_node, carried)
        }
    }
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
    moving_uid: Int?,
    moving_node: d_node?,
    carried: carried_item?
): drop_plan {
    val others = container.children.count { it.uid != moving_uid }
    val direct_child = anchor?.takeIf { it.parent === container }

    if (container.tag !in FLOWING_CONTAINERS) {
        val metrics = geometry?.metrics
        if (container.tag in POSITIONED_CONTAINERS && geometry != null && metrics != null) {
            metrics.container_of(container.uid)?.let { box ->
                return positioned_plan(container, geometry, box, moving_uid, moving_node, carried)
            }
        }
        return drop_plan(
            container_uid = container.uid,
            index = kept_index(container, moving_node, others),
            total = others,
            anchor_uid = direct_child?.uid
        )
    }

    val horizontal = flows_horizontally(container)
    val placement = placement_for(container, container_fx, container_fy)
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

/** 帧 / 相对布局里的落点：位置交给 [free_position] 换算成属性，拖动时照着它画框和参考线。 */
private fun positioned_plan(
    container: d_node,
    geometry: hit_geometry,
    box: container_box,
    moving_uid: Int?,
    moving_node: d_node?,
    carried: carried_item?
): drop_plan {
    val others = container.children.count { it.uid != moving_uid }
    val metrics = geometry.metrics ?: return drop_plan(container.uid, others, total = others)
    val position = free_position(
        container, moving_node, box, geometry.x, geometry.y, carried, metrics.px_per_dp, metrics.snap_distance_px
    )
    return drop_plan(
        container_uid = container.uid,
        index = kept_index(container, moving_node, others),
        total = others,
        hint = drop_hint.POSITION,
        placement = position.attrs,
        region_row = position.row,
        region_column = position.column,
        frame = position.rect,
        row_snapped = position.row_snapped,
        column_snapped = position.column_snapped,
        guide_x = position.guide_x,
        guide_y = position.guide_y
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
private val GRAVITY_CONTAINERS = setOf("LinearLayout", "RadioGroup", "FrameLayout", "CardView", "TableLayout", "Toolbar", "DrawerLayout")

/** 相对位置分成三段：不到 1/3 是前，超过 2/3 是后，中间是中。返回 0 / 1 / 2。 */
internal fun third(fraction: Float): Int = when {
    fraction < 1f / 3f -> 0
    fraction > 2f / 3f -> 2
    else -> 1
}

/** 决定一个组件在父容器里位置的边距属性：layout_margin 是四边同值的简写，layout_marginStart / End 是左右边距的另一种写法。 */
internal val MARGIN_ATTRS = listOf(
    "layout_margin", "layout_marginLeft", "layout_marginTop", "layout_marginRight", "layout_marginBottom",
    "layout_marginStart", "layout_marginEnd"
)

/**
 * 落点在容器里的位置该换算成哪些属性。
 * 线性布局只看垂直于排列方向的那一轴，而且只有拖到靠另一边的那一条才设；
 * 帧 / 相对布局不在这里算（见 [free_position]：要带上容器的内边距和组件的大小才定得下来）；
 * 别的容器里位置由别的东西决定（网格的格子、表格的列），不设。
 */
internal fun placement_for(container: d_node, fx: Float, fy: Float): Map<String, String> = when (container.tag) {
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

/**
 * 帧 / 相对布局里一次落位的结果。
 *
 * @param attrs 要写给组件的位置属性：对齐（layout_gravity，或者相对布局的贴边规则）加边距，只含用得上的
 * @param rect 松手后组件占的那块地方（虚拟屏幕坐标）
 * @param row column 上下、左右各靠哪一头：0 是上 / 左，1 是中间，2 是下 / 右
 * @param row_snapped column_snapped 这个方向是不是吸到了中线或边缘上
 * @param guide_x guide_y 吸附时参考线所在的位置（虚拟屏幕坐标），没吸附是 null
 */
internal class free_placement(
    val attrs: Map<String, String>,
    val rect: hit_rect,
    val row: Int,
    val column: Int,
    val row_snapped: Boolean,
    val column_snapped: Boolean,
    val guide_x: Float?,
    val guide_y: Float?
)

/**
 * 把帧 / 相对布局里的一个落点换算成组件的位置。位置不是九宫格里挑一格，手指停在哪儿组件就在哪儿。
 *
 * 组件跟着手指走：手指（[x] [y]，虚拟屏幕坐标）捏着它的 [carried] 上的哪个点，松手后那个点还在手指底下。
 * 这个位置写成「靠哪一头 + 离那一头多远」：
 * - 组件的中线落在容器的内边距以里的前 / 中 / 后哪一段，就靠那一头。靠上、靠左是默认位置，不写属性；
 * - 离中线或边缘不到 [snap_px] 就吸上去：对得整整齐齐，正好居中、正好贴边时连边距都不用写；
 * - 边距取整到 1dp，取整之后不会让组件伸出容器。拖到容器外面的那一点贴回最近的边上。
 *
 * 容器自己某一轴是自适应大小时（刚拖进来的帧布局就是），那一轴上居中、贴另一头都没有意义，
 * 只从起始边量过去；组件比容器还大也不撑开它，照常加，容器会被撑大。
 *
 * @param node 正在被拖的已有组件，拖新组件时为 null。它填满的那条轴上没有位置可调，另一头原有的边距原样留着
 *   （填满宽度、右边留一截的那种写法不能被一次拖动抹掉）
 * @param px_per_dp 1dp 等于多少虚拟屏幕像素
 */
internal fun free_position(
    container: d_node,
    node: d_node?,
    box: container_box,
    x: Float,
    y: Float,
    carried: carried_item?,
    px_per_dp: Float,
    snap_px: Float
): free_placement {
    val content = box.content
    val relative = container.tag == "RelativeLayout"
    // 帧布局的居中是内边距以里那一块的正中；相对布局是整个布局的正中，不扣内边距
    val center_x = if (relative) box.rect.center_x else content.center_x
    val center_y = if (relative) box.rect.center_y else content.center_y
    val across = place_axis(
        finger = x, grab = carried?.grab_x ?: 0f, natural = carried?.width ?: 0f,
        fills = carried?.fill_width == true, wraps = wraps_on_axis(container, horizontal = true),
        low = content.left, high = content.right, center = center_x, center_takes_margin = !relative,
        px_per_dp = px_per_dp, snap_px = snap_px
    )
    val down = place_axis(
        finger = y, grab = carried?.grab_y ?: 0f, natural = carried?.height ?: 0f,
        fills = carried?.fill_height == true, wraps = wraps_on_axis(container, horizontal = false),
        low = content.top, high = content.bottom, center = center_y, center_takes_margin = !relative,
        px_per_dp = px_per_dp, snap_px = snap_px
    )

    val attrs = LinkedHashMap<String, String>()
    if (relative) {
        when {
            across.anchor == 1 && down.anchor == 1 -> attrs["layout_centerInParent"] = "true"
            across.anchor == 1 -> attrs["layout_centerHorizontal"] = "true"
            down.anchor == 1 -> attrs["layout_centerVertical"] = "true"
        }
        if (across.anchor == 2) attrs["layout_alignParentRight"] = "true"
        if (down.anchor == 2) attrs["layout_alignParentBottom"] = "true"
    } else {
        val parts = listOfNotNull(
            when (down.anchor) {
                1 -> "center_vertical"
                2 -> "bottom"
                else -> null
            },
            when (across.anchor) {
                1 -> "center_horizontal"
                2 -> "right"
                else -> null
            }
        )
        // 两个方向都居中简写成 center，别的组合用竖线连起来
        val gravity = when {
            parts.isEmpty() -> null
            parts == listOf("center_vertical", "center_horizontal") -> "center"
            else -> parts.joinToString("|")
        }
        gravity?.let { attrs["layout_gravity"] = it }
    }
    put_margins(attrs, start = "layout_marginLeft", end = "layout_marginRight", across)
    put_margins(attrs, start = "layout_marginTop", end = "layout_marginBottom", down)
    // 填满的那条轴挪不了：另一头原有的边距原样留着
    val kept = node?.attrs
    if (across.fixed) kept?.get("layout_marginRight")?.let { attrs["layout_marginRight"] = it }
    if (down.fixed) kept?.get("layout_marginBottom")?.let { attrs["layout_marginBottom"] = it }

    return free_placement(
        attrs = attrs,
        rect = hit_rect(across.start, down.start, across.start + across.size, down.start + down.size),
        row = down.anchor,
        column = across.anchor,
        row_snapped = down.snapped,
        column_snapped = across.snapped,
        guide_x = across.guide_line,
        guide_y = down.guide_line
    )
}

/** 一条轴上的落位。前 = 上 / 左，后 = 下 / 右。 */
private class axis_spot(
    /** 松手后组件在这一轴上从哪儿开始、多长（px）。 */
    val start: Float,
    val size: Float,
    /** 0 起始边，1 中间，2 末尾边。 */
    val anchor: Int,
    /** 离锚点多远（整数 dp），往末尾边的方向为正。 */
    val offset_dp: Int,
    val snapped: Boolean,
    /** 组件在这一轴上填满父容器：没有位置可调。 */
    val fixed: Boolean,
    /** 吸附时参考线的位置；没吸附、或者这一轴上挪不了时为 null。 */
    val guide_line: Float?
)

private fun place_axis(
    finger: Float,
    grab: Float,
    natural: Float,
    fills: Boolean,
    wraps: Boolean,
    low: Float,
    high: Float,
    center: Float,
    center_takes_margin: Boolean,
    px_per_dp: Float,
    snap_px: Float
): axis_spot {
    val room = (high - low).coerceAtLeast(0f)
    if (fills) return axis_spot(low, room, 0, 0, false, fixed = true, guide_line = null)
    val size = natural.coerceIn(0f, room)
    // 自适应的容器：只能从起始边量过去，放得比它现在还大也照加（容器会被撑大）
    if (wraps) {
        val start = (finger - grab).coerceAtLeast(low)
        return axis_spot(start, size, 0, (start - low).to_dp(px_per_dp), false, fixed = false, guide_line = null)
    }
    // 组件和容器一样大（或者还不知道它多大）：贴着起始边，没什么可定位的
    if (size >= room) return axis_spot(low, room, 0, 0, false, fixed = true, guide_line = null)

    val fit = (finger - grab).coerceIn(low, high - size)
    // 三个锚点各自对应的位置：贴起始边、中线对齐、贴末尾边
    val spots = floatArrayOf(low, center - size / 2f, high - size)
    val nearest = (0..2).minByOrNull { abs(fit - spots[it]) }!!
    if (abs(fit - spots[nearest]) <= snap_px) {
        // 参考线是容器自己的那条线（起始边、中线、末尾边），不是组件的边
        val line = when (nearest) {
            0 -> low
            1 -> center
            else -> high
        }
        return axis_spot(spots[nearest], size, nearest, 0, snapped = true, fixed = false, guide_line = line)
    }

    var anchor = third((fit + size / 2f - low) / room)
    var offset_px = when (anchor) {
        0 -> fit - low
        1 -> fit - spots[1]
        else -> spots[2] - fit
    }
    // 相对布局里居中的组件不吃边距：没正好落在中线上，就改成从起始边量过去
    if (anchor == 1 && !center_takes_margin) {
        anchor = 0
        offset_px = fit - low
    }
    // 取整之后不能伸出容器：边距最多到「容器比组件多出来多少」为止，居中的话两头都要留
    val spare_dp = (room - size).to_dp(px_per_dp, round_down = true)
    val cap = if (anchor == 1) spare_dp / 2 else spare_dp
    val offset_dp = offset_px.to_dp(px_per_dp).coerceIn(if (anchor == 1) -cap else 0, cap)
    val start = when (anchor) {
        0 -> low + offset_dp * px_per_dp
        1 -> spots[1] + offset_dp * px_per_dp
        else -> spots[2] - offset_dp * px_per_dp
    }
    return axis_spot(start, size, anchor, offset_dp, snapped = false, fixed = false, guide_line = null)
}

/** px 换成 dp。默认四舍五入到整数；[round_down] 时只舍不入（取整之后不能比原来还多）。 */
private fun Float.to_dp(px_per_dp: Float, round_down: Boolean = false): Int {
    val dp = this / px_per_dp
    // 留一点余量：换算中丢掉的小数不能让正好整数的边距被舍掉 1dp
    return if (round_down) floor(dp + 1e-4f).toInt() else dp.roundToInt()
}

/** 把一条轴上的落位写成边距：靠哪一头，边距就算到哪一头。 */
private fun put_margins(attrs: MutableMap<String, String>, start: String, end: String, spot: axis_spot) {
    val dp = spot.offset_dp
    when (spot.anchor) {
        // 居中偏一点：往末尾边偏用起始边的边距，往起始边偏用末尾边的边距
        0, 1 -> if (dp > 0) attrs[start] = "${dp}dp" else if (dp < 0) attrs[end] = "${-dp}dp"
        else -> if (dp > 0) attrs[end] = "${dp}dp"
    }
}

/** 容器在这一轴上是不是自适应大小：没写尺寸时根布局是填满，其余默认自适应。 */
private fun wraps_on_axis(container: d_node, horizontal: Boolean): Boolean {
    val size = container.attrs[if (horizontal) "layout_width" else "layout_height"]
    return if (size == null) container.parent != null else size == "wrap_content"
}

/**
 * 不按顺序排列的容器里，正在拖的组件排第几：它原来就在这个容器里时还排在原位，否则加到最后。
 * 帧布局里叠放的先后只该由上移 / 下移来改，挪一下位置不该把它顶到最上层。
 */
private fun kept_index(container: d_node, moving_node: d_node?, others: Int): Int =
    if (moving_node?.parent === container) container.children.takeWhile { it !== moving_node }.count() else others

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
        drop_hint.POSITION ->
            return "松手：放到「$container_name」${describe_position(plan.placement, plan.region_row, plan.region_column)}"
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

/**
 * 自由落位的提示文字：靠哪一头、离多远，和写进 XML 的属性一一对应（[row] [column] 见 [free_placement]）。
 * 正好居中、正好贴边时说出来，让人知道这次不用再去属性面板里对齐。
 */
internal fun describe_position(placement: Map<String, String>, row: Int, column: Int): String {
    fun dp(name: String) = placement[name]?.removeSuffix("dp")?.toIntOrNull() ?: 0
    val across = when (column) {
        // 居中偏一点：起始边的边距把它往后推，末尾边的边距把它往前拉
        1 -> when {
            dp("layout_marginLeft") > 0 -> "居中右偏 ${dp("layout_marginLeft")}dp"
            dp("layout_marginRight") > 0 -> "居中左偏 ${dp("layout_marginRight")}dp"
            else -> "水平居中"
        }
        2 -> dp("layout_marginRight").let { if (it > 0) "距右 ${it}dp" else "贴右" }
        else -> dp("layout_marginLeft").let { if (it > 0) "距左 ${it}dp" else "贴左" }
    }
    val down = when (row) {
        1 -> when {
            dp("layout_marginTop") > 0 -> "居中下偏 ${dp("layout_marginTop")}dp"
            dp("layout_marginBottom") > 0 -> "居中上偏 ${dp("layout_marginBottom")}dp"
            else -> "垂直居中"
        }
        2 -> dp("layout_marginBottom").let { if (it > 0) "距下 ${it}dp" else "贴下" }
        else -> dp("layout_marginTop").let { if (it > 0) "距上 ${it}dp" else "贴上" }
    }
    return when {
        across == "水平居中" && down == "垂直居中" -> "居中"
        across == "贴左" && down == "贴上" -> "左上角"
        across == "贴右" && down == "贴上" -> "右上角"
        across == "贴左" && down == "贴下" -> "左下角"
        across == "贴右" && down == "贴下" -> "右下角"
        else -> "$across、$down"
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
    apply_placement(node, container, plan, same_parent)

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
 * @param same_parent 还在原来的容器里：排列类容器这时只有落点那一侧和它现在的位置不一样才改，
 * 这样上下挪动顺序不会顺手把它改成别的对齐
 */
private fun apply_placement(node: d_node, container: d_node, plan: drop_plan, same_parent: Boolean) {
    when (container.tag) {
        // 帧 / 相对布局：落点已经换算成「对齐 + 边距」，整个位置照它重写
        "FrameLayout", "RelativeLayout" -> if (plan.hint == drop_hint.POSITION) apply_free_position(node, plan.placement)
        "LinearLayout", "RadioGroup" -> {
            val wanted = plan.placement["layout_gravity"]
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

/**
 * 把按落点算出来的位置（[free_position] 的结果）写给 [node]。
 * 新位置把四边的边距和对齐都定下来了，所以原来写的全部作废，只留 [placement] 里的：
 * 新组件默认带的上边距、以前的对齐都不能留着和落点打架，layout_margin 这种四边同值的简写也要拆掉，
 * 不然它和单独的边距谁生效看属性顺序。
 * 从组件栏拖新组件、拖动已有的组件共用。
 */
internal fun apply_free_position(node: d_node, placement: Map<String, String>) {
    MARGIN_ATTRS.forEach(node.attrs::remove)
    node.attrs.remove("layout_gravity")
    node.attrs.keys.removeAll { it in RELATIVE_RULE_ATTRS }
    node.attrs.putAll(placement)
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

/* ---------- 组件栏的搜索 ---------- */

/**
 * 组件栏搜索用的拼音：每种组件的全拼，后面跟首字母。中文名和类名本来就能搜，配上拼音之后
 * 输入法停在拼音状态、不切换也能搜（anniu、an 都能搜到按钮）。
 */
internal val PALETTE_PINYIN = mapOf(
    "TextView" to "wenben wb",
    "EditText" to "shurukuang srk",
    "AutoCompleteTextView" to "zidongbuchen zdbc",
    "Button" to "anniu an",
    "ImageView" to "tupian tp",
    "ImageButton" to "tupianniu tpn",
    "CheckBox" to "fuxuankuang fxk",
    "RadioButton" to "danxuankuang dxk",
    "Switch" to "kaiguan kg",
    "ToggleButton" to "kaiguanniu kgn",
    "Chip" to "biaoqianpian bqp",
    "FloatingActionButton" to "xuanfuanniu xfan",
    "MaterialDivider" to "fengexian fgx",
    "ProgressBar" to "jindutiao jdt",
    "SeekBar" to "tuodongtiao tdt",
    "RatingBar" to "pingfentiao pft",
    "Spinner" to "xialakuang xlk",
    "ListView" to "liebiao lb",
    "GridView" to "wanggeliebiao wglb",
    "DatePicker" to "riqixuanzeqi rqxzq",
    "TimePicker" to "shijianxuanzeqi sjxzq",
    "CalendarView" to "rili rl",
    "NumberPicker" to "shuzixuanzeqi szxzq",
    "VideoView" to "shipin sp",
    "WebView" to "wangye wy",
    "Chronometer" to "jishiqi jsq",
    "TextClock" to "wenbenshizhong wbsz",
    "View" to "zhanweishitu zwst",
    "Space" to "kongbaizhanwei kbzw",
    "LinearLayout" to "xianxingbuju xxbj",
    "FrameLayout" to "zhenbujv zhenbuju zbj",
    "RelativeLayout" to "xiangduibuju xdbj",
    "CardView" to "kapian kp",
    "GridLayout" to "wanggebujv wanggebuju wgbj",
    "TableLayout" to "biaogebuju bgbj",
    "TableRow" to "biaogehang bgh",
    "RadioGroup" to "danxuanzu dxz",
    "ChipGroup" to "biaoqianzu bqz",
    "ScrollView" to "gundongshitu gdst",
    "HorizontalScrollView" to "hengxianggundong hxgd",
    "NestedScrollView" to "qiantaogundong qtgd",
    "TextInputLayout" to "shurukuangrongqi srkrq",
    "ViewFlipper" to "fanyebuju fybj",
    "Toolbar" to "gongjulan gjl",
    "DrawerLayout" to "cehuachoushu chcs"
)

/**
 * 组件栏里搜不搜得到这个组件：类名、中文名、拼音、布局页签里那句说明，任意一个包含关键字就算；
 * 再加上它是「布局」还是「组件」（搜这两个词就等于列出对应页签里的全部）。
 * 大小写不敏感；关键字是空的或者只有空格时全都算。
 */
internal fun palette_matches(tag: String, query: String): Boolean {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return true
    val kind = if (tag in LAYOUT_TAGS) "布局 layout" else "组件 widget"
    val haystack = listOf(tag, tag_cn(tag), PALETTE_PINYIN[tag] ?: "", kind, LAYOUT_HINTS[tag] ?: "")
    return haystack.any { it.lowercase().contains(needle) }
}

/**
 * 搜索结果怎么排：名字、类名或者拼音正好以关键字开头的排最前（搜 an 时「按钮」在最上面），
 * 名字里带关键字的其次，拼音中间沾上边的最后。同一档里保持清单原来的先后。
 */
internal fun palette_rank(tag: String, query: String): Int {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return 0
    val name = tag_cn(tag).lowercase()
    val words = (PALETTE_PINYIN[tag] ?: "").lowercase().split(" ")
    return when {
        name.startsWith(needle) || tag.lowercase().startsWith(needle) || words.any { it.startsWith(needle) } -> 0
        name.contains(needle) -> 1
        else -> 2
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
