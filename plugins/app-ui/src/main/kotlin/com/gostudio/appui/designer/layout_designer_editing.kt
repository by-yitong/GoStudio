package com.gostudio.appui.designer

import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

internal fun find_by_uid(root: d_node?, uid: Int?): d_node? {
    if (root == null || uid == null) return null
    if (root.uid == uid) return root
    root.children.forEach { child -> find_by_uid(child, uid)?.let { return it } }
    return null
}

internal fun subtree_uids(node: d_node): Set<Int> {
    val result = mutableSetOf<Int>()
    fun walk(current: d_node) {
        result += current.uid
        current.children.forEach(::walk)
    }
    walk(node)
    return result
}

internal fun new_node(
    tag: String,
    root: d_node?,
    uids: designer_uids,
    sized_when_empty: Boolean = root != null,
    horizontal_parent: Boolean = false
): d_node =
    d_node(
        tag,
        default_attrs(tag, root ?: d_node("", uid = uids.next()), sized_when_empty, horizontal_parent),
        uid = uids.next()
    )

internal fun release_empty_container_size(container: d_node) {
    if (container.children.isNotEmpty()) return
    if (container.attrs["layout_width"] == EMPTY_CONTAINER_WIDTH) container.attrs["layout_width"] = "wrap_content"
    if (container.attrs["layout_height"] == EMPTY_CONTAINER_HEIGHT) container.attrs["layout_height"] = "wrap_content"
}

internal class add_target(val container: d_node?, val index: Int)

internal fun add_target_for(selected: d_node?): add_target {
    val current = selected ?: return add_target(null, Int.MAX_VALUE)
    if (!current.is_container) {
        val parent = current.parent ?: return add_target(null, Int.MAX_VALUE)
        return add_target(parent, parent.children.indexOf(current) + 1)
    }
    if (current.tag in SINGLE_CHILD_CONTAINERS && current.children.size == 1 && current.children[0].is_container) {
        return add_target(current.children[0], Int.MAX_VALUE)
    }
    return add_target(current, Int.MAX_VALUE)
}

internal fun insert_node(current_root: d_node?, node: d_node, container: d_node?, index: Int): d_node {
    if (current_root == null) return node
    val parent = container?.takeIf { it.is_container } ?: current_root
    val at = if (parent === container) index.coerceIn(0, parent.children.size) else parent.children.size
    release_empty_container_size(parent)
    parent.children.add(at, node)
    node.parent = parent
    return current_root
}

internal class hit_rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val is_empty get() = right <= left || bottom <= top
    val center_x get() = (left + right) / 2f
    val center_y get() = (top + bottom) / 2f
}

internal class hit_geometry(
    val parent_fx: Float,
    val parent_fy: Float,
    val x: Float,
    val y: Float,
    val children: List<hit_rect>,
    val root: hit_rect,
    val metrics: preview_metrics? = null
)

internal class preview_hit(val uid: Int?, val fx: Float, val fy: Float, val geometry: hit_geometry? = null)

internal class container_box(
    val rect: hit_rect,
    val padding_left: Float,
    val padding_top: Float,
    val padding_right: Float,
    val padding_bottom: Float
) {
    val content get() = hit_rect(
        rect.left + padding_left,
        rect.top + padding_top,
        rect.right - padding_right,
        rect.bottom - padding_bottom
    )
}

internal interface preview_metrics {
    val px_per_dp: Float

    val snap_distance_px: Float

    fun node_rect(uid: Int): hit_rect?

    fun container_of(uid: Int?): container_box?
}

internal class carried_item(
    val width: Float,
    val height: Float,
    val fill_width: Boolean,
    val fill_height: Boolean,
    val grab_x: Float,
    val grab_y: Float
)

internal val SINGLE_CHILD_CONTAINERS = setOf("ScrollView", "HorizontalScrollView", "NestedScrollView", "TextInputLayout")

private val FLOWING_CONTAINERS = setOf("LinearLayout", "RadioGroup", "TableLayout", "TableRow")

internal val POSITIONED_CONTAINERS = setOf("FrameLayout", "RelativeLayout", "CardView")

internal fun flows_horizontally(parent: d_node): Boolean = when (parent.tag) {
    "TableRow" -> true
    "LinearLayout", "RadioGroup" -> parent.attrs["orientation"] == "horizontal"
    else -> false
}

internal enum class drop_hint {
    LINE,

    POSITION,

    CONTAINER
}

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

private fun outside_plan(
    root: d_node,
    geometry: hit_geometry?,
    moving_uid: Int?,
    moving_node: d_node?,
    carried: carried_item?
): drop_plan? {
    if (!root.is_container) return null
    val others = root.children.count { it.uid != moving_uid }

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

        direct_child != null -> {
            val after = if (horizontal) anchor_fx >= 0.5f else anchor_fy >= 0.5f
            container.children.takeWhile { it !== direct_child }.count { it.uid != moving_uid } + (if (after) 1 else 0)
        }
        else -> others
    }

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

internal fun insertion_index(children: List<hit_rect>, x: Float, y: Float, horizontal: Boolean): Int {
    val passed = BooleanArray(children.size)

    var previous = false
    children.forEachIndexed { index, rect ->
        if (!rect.is_empty) previous = if (horizontal) rect.center_x <= x else rect.center_y <= y
        passed[index] = previous
    }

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

private fun line_neighbours(children: List<hit_rect>, index: Int): Pair<hit_rect?, hit_rect?> {
    var before: hit_rect? = null
    var after: hit_rect? = null
    children.forEachIndexed { position, rect ->
        if (rect.is_empty) return@forEachIndexed
        if (position < index) before = rect else if (after == null) after = rect
    }
    return before to after
}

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

internal val RELATIVE_RULE_ATTRS = listOf(
    "layout_centerInParent", "layout_centerHorizontal", "layout_centerVertical",
    "layout_alignParentTop", "layout_alignParentBottom", "layout_alignParentLeft", "layout_alignParentRight"
)

private val WEIGHT_CONTAINERS = setOf("LinearLayout", "RadioGroup", "TableLayout", "TableRow")

private val GRAVITY_CONTAINERS = setOf("LinearLayout", "RadioGroup", "FrameLayout", "CardView", "TableLayout", "Toolbar", "DrawerLayout")

internal fun third(fraction: Float): Int = when {
    fraction < 1f / 3f -> 0
    fraction > 2f / 3f -> 2
    else -> 1
}

internal val MARGIN_ATTRS = listOf(
    "layout_margin", "layout_marginLeft", "layout_marginTop", "layout_marginRight", "layout_marginBottom",
    "layout_marginStart", "layout_marginEnd"
)

internal fun placement_for(container: d_node, fx: Float, fy: Float): Map<String, String> = when (container.tag) {
    "LinearLayout", "RadioGroup" -> {
        val cross = if (flows_horizontally(container)) {
            if (fy > 2f / 3f) "bottom" else null
        } else {
            if (fx > 2f / 3f) "right" else null
        }
        cross?.let { mapOf("layout_gravity" to it) } ?: emptyMap()
    }
    else -> emptyMap()
}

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

        val gravity = when {
            parts.isEmpty() -> null
            parts == listOf("center_vertical", "center_horizontal") -> "center"
            else -> parts.joinToString("|")
        }
        gravity?.let { attrs["layout_gravity"] = it }
    }
    put_margins(attrs, start = "layout_marginLeft", end = "layout_marginRight", across)
    put_margins(attrs, start = "layout_marginTop", end = "layout_marginBottom", down)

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

private class axis_spot(
    val start: Float,
    val size: Float,

    val anchor: Int,

    val offset_dp: Int,
    val snapped: Boolean,

    val fixed: Boolean,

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

    if (wraps) {
        val start = (finger - grab).coerceAtLeast(low)
        return axis_spot(start, size, 0, (start - low).to_dp(px_per_dp), false, fixed = false, guide_line = null)
    }

    if (size >= room) return axis_spot(low, room, 0, 0, false, fixed = true, guide_line = null)

    val fit = (finger - grab).coerceIn(low, high - size)

    val spots = floatArrayOf(low, center - size / 2f, high - size)
    val nearest = (0..2).minByOrNull { abs(fit - spots[it]) }!!
    if (abs(fit - spots[nearest]) <= snap_px) {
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

    if (anchor == 1 && !center_takes_margin) {
        anchor = 0
        offset_px = fit - low
    }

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

private fun Float.to_dp(px_per_dp: Float, round_down: Boolean = false): Int {
    val dp = this / px_per_dp

    return if (round_down) floor(dp + 1e-4f).toInt() else dp.roundToInt()
}

private fun put_margins(attrs: MutableMap<String, String>, start: String, end: String, spot: axis_spot) {
    val dp = spot.offset_dp
    when (spot.anchor) {
        0, 1 -> if (dp > 0) attrs[start] = "${dp}dp" else if (dp < 0) attrs[end] = "${-dp}dp"
        else -> if (dp > 0) attrs[end] = "${dp}dp"
    }
}

private fun wraps_on_axis(container: d_node, horizontal: Boolean): Boolean {
    val size = container.attrs[if (horizontal) "layout_width" else "layout_height"]
    return if (size == null) container.parent != null else size == "wrap_content"
}

private fun kept_index(container: d_node, moving_node: d_node?, others: Int): Int =
    if (moving_node?.parent === container) container.children.takeWhile { it !== moving_node }.count() else others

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

internal fun describe_position(placement: Map<String, String>, row: Int, column: Int): String {
    fun dp(name: String) = placement[name]?.removeSuffix("dp")?.toIntOrNull() ?: 0
    val across = when (column) {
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

private fun d_node.set_or_remove(attr: String, value: String?) {
    if (value == null) attrs.remove(attr) else attrs[attr] = value
}

internal fun relocate_node(root: d_node, uid: Int, plan: drop_plan): Boolean {
    val node = find_by_uid(root, uid) ?: return false
    val container = plan.container_uid?.let { find_by_uid(root, it) }?.takeIf { it.is_container } ?: return false

    if (node === container || is_descendant(container, node)) return false

    val old_parent = node.parent
    if (old_parent !== container) release_empty_container_size(container)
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

private fun drop_attrs_invalid_for(node: d_node, container_tag: String) {
    if (container_tag !in WEIGHT_CONTAINERS) node.attrs.remove("layout_weight")
    if (container_tag != "RelativeLayout") node.attrs.keys.removeAll { it in RELATIVE_RULE_ATTRS }
    if (container_tag !in GRAVITY_CONTAINERS) node.attrs.remove("layout_gravity")
    if (container_tag != "GridLayout") {
        node.attrs.keys.removeAll { it == "layout_row" || it == "layout_rowSpan" || it == "layout_columnSpan" }
        if (container_tag != "TableRow") node.attrs.remove("layout_column")
    }
}

private fun apply_placement(node: d_node, container: d_node, plan: drop_plan, same_parent: Boolean) {
    when (container.tag) {
        "FrameLayout", "RelativeLayout" -> if (plan.hint == drop_hint.POSITION) apply_free_position(node, plan.placement)
        "LinearLayout", "RadioGroup" -> {
            val wanted = plan.placement["layout_gravity"]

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

internal fun apply_free_position(node: d_node, placement: Map<String, String>) {
    MARGIN_ATTRS.forEach(node.attrs::remove)
    node.attrs.remove("layout_gravity")
    node.attrs.keys.removeAll { it in RELATIVE_RULE_ATTRS }
    node.attrs.putAll(placement)
}

internal class designer_history(initial: d_node?, initial_selection: Int?) {
    private class entry(val tree: d_node?, val selected_uid: Int?)

    private val entries = mutableListOf(entry(initial?.deep_copy(), initial_selection))
    private var index = 0
    private var last_merge_key: String? = null

    val can_undo: Boolean get() = index > 0
    val can_redo: Boolean get() = index < entries.lastIndex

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

internal class preview_snapshot(
    val xml: String,
    val shapes: List<node_shape>,
    val revision: Int
) {
    class node_shape(val uid: Int, val is_container: Boolean, val child_count: Int, val subtree_size: Int)
}

internal fun preview_snapshot_of(root: d_node, revision: Int): preview_snapshot {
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
        NONE,

        PRESSED,

        HELD,

        DRAGGING,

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

    val dragging: Boolean get() = state == phase.DRAGGING

    val held: Boolean get() = state == phase.HELD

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
    "StatusBarSpacer" to "zhuangtailanzhanwei ztlzw",
    "NavigationBarSpacer" to "daohanglanzhanwei dhlzw",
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

internal fun palette_matches(tag: String, query: String): Boolean {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return true
    val kind = if (tag in LAYOUT_TAGS) "布局 layout" else "组件 widget"
    val haystack = listOf(tag, tag_cn(tag), PALETTE_PINYIN[tag] ?: "", kind, LAYOUT_HINTS[tag] ?: "")
    return haystack.any { it.lowercase().contains(needle) }
}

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

private val SKIPPED_LAYOUT_DIRS = setOf("gostudio", "bin", "vendor")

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

internal fun with_file(files: List<File>, extra: File): List<File> =
    if (files.any { it.absolutePath == extra.absolutePath }) files else files + extra

internal fun layout_file_label(file: File, project_dir: File, all: List<File>): String {
    if (all.count { it.name == file.name } < 2) return file.name
    return runCatching {
        project_dir.canonicalFile.toPath().relativize(file.canonicalFile.toPath()).toString()
    }.getOrDefault(file.name)
}

internal fun filter_numeric_input(text: String): String = text.filter { it.isDigit() || it == '.' }

internal fun filter_id_input(text: String): String =
    text.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }
        .dropWhile { it.isDigit() }
        .take(40)

internal fun dimension_number(value: String): String = filter_numeric_input(value.takeWhile { !it.isLetter() })

private val dimension_value = Regex("^-?\\d+(\\.\\d+)?(dp|sp|px)$")

internal fun is_dimension_value(value: String): Boolean = dimension_value.matches(value)
