package com.gostudio.appui.designer

import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.AbsListView
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.gostudio.appui.runtime.runtime_layout_loader
import java.io.File
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.gostudio.appui.designer_colors

private const val PREVIEW_RELOAD_DELAY_MS = 90L

private const val SNAP_DISTANCE_DP = 8f

internal class preview_bridge {
    var hit_test: ((Offset, Set<Int>) -> preview_hit?)? = null

    var measure_new: ((String) -> carried_item?)? = null

    var to_page_rect: ((hit_rect) -> RectF?)? = null

    fun clear() {
        hit_test = null
        measure_new = null
        to_page_rect = null
    }
}

internal class loaded_layout(val snapshot: preview_snapshot, val root: View)

internal fun without_ime(insets: android.view.WindowInsets): android.view.WindowInsets {
    if (android.os.Build.VERSION.SDK_INT < 30) return insets
    val ime = android.view.WindowInsets.Type.ime()
    return android.view.WindowInsets.Builder(insets)
        .setInsets(ime, android.graphics.Insets.NONE)
        .setVisible(ime, false)
        .build()
}

internal interface preview_geometry {
    fun rect_of(uid: Int): RectF?

    fun to_host_rect(rect: hit_rect): RectF
}

internal class overlay_tick_state {
    var tick by mutableIntStateOf(0)
        private set
    private var last_key = ""

    fun update(position_key: String) {
        if (position_key == last_key) return
        last_key = position_key
        tick++
    }
}

internal class designer_preview_host(context: Context) : FrameLayout(context), preview_geometry, preview_metrics {
    private val scaler = FrameLayout(context)
    private val observer: tap_observer
    private val touch_slop_px = ViewConfiguration.get(context).scaledTouchSlop

    private val bottom_bleed_px = (12 * resources.displayMetrics.density).toInt()

    private var scale = 1f
    private var design_width_px = 0
    private var top_inset_px = 0

    var scrollable by mutableStateOf(false)
        private set

    private var view_by_uid: Map<Int, View> = emptyMap()
    private var uid_by_view = IdentityHashMap<View, Int>()
    private var container_uids: Set<Int> = emptySet()
    private var shown: loaded_layout? = null
    private var last_bar_insets: android.view.WindowInsets? = null

    var selected_uid: Int? = null

    private var revealed_uid: Int? = null

    var on_tap: ((preview_hit?) -> Unit)? = null

    var on_long_press: ((preview_hit) -> Unit)? = null

    var on_pick_up: ((preview_hit) -> Unit)? = null

    var on_drag_move: ((Float, Float) -> Unit)? = null
    var on_drag_end: ((Boolean) -> Unit)? = null

    var on_before_draw: (() -> Unit)? = null

    private val pre_draw_listener = ViewTreeObserver.OnPreDrawListener {
        on_before_draw?.invoke()
        true
    }

    init {
        isVerticalScrollBarEnabled = true
        addView(scaler, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        observer = tap_observer(
            long_press_timeout_ms = ViewConfiguration.getLongPressTimeout().toLong(),
            slop_px = slop,
            drag_slop_px = slop * 1.5f,
            schedule = { runnable, delay_ms -> postDelayed(runnable, delay_ms) },
            cancel = { runnable -> removeCallbacks(runnable) },
            on_tap = { x, y -> on_tap?.invoke(hit_test(x, y)) },
            on_long_press = { x, y ->

                val hit = hit_test(x, y)?.takeIf { it.uid != null && it.uid != root_uid() }
                    ?: return@tap_observer false
                designer_haptic(HapticFeedbackConstants.LONG_PRESS)
                on_pick_up?.invoke(hit)
                true
            },
            on_long_press_end = { x, y -> hit_test(x, y)?.let { on_long_press?.invoke(it) } },

            on_drag_start = { x, y -> on_drag_move?.invoke(x, y) },
            on_drag_move = { x, y -> on_drag_move?.invoke(x, y) },
            on_drag_end = { cancelled -> on_drag_end?.invoke(cancelled) }
        )
    }

    fun set_geometry(new_scale: Float, new_design_width_px: Int, new_top_inset_px: Int) {
        if (new_scale == scale && new_design_width_px == design_width_px && new_top_inset_px == top_inset_px) return
        scale = new_scale
        design_width_px = new_design_width_px
        top_inset_px = new_top_inset_px
        scaler.pivotX = 0f
        scaler.pivotY = 0f
        scaler.scaleX = scale
        scaler.scaleY = scale
        requestLayout()
    }

    fun show(layout: loaded_layout) {
        if (shown?.snapshot?.revision == layout.snapshot.revision) {
            val uid = selected_uid
            if (uid != null && uid != revealed_uid) reveal_if_hidden(uid)
            return
        }
        val scrolls = capture_scroll()

        val same_layout = shown?.snapshot?.shapes?.firstOrNull()?.uid == layout.snapshot.shapes.firstOrNull()?.uid
        if (!same_layout) scrollTo(0, 0)
        scaler.removeAllViews()
        (layout.root.parent as? ViewGroup)?.removeView(layout.root)
        scaler.addView(layout.root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        shown = layout
        last_bar_insets?.let { bars ->
            scaler.post { if (shown === layout) scaler.dispatchApplyWindowInsets(bars) }
        }

        view_by_uid = bind_preview_views(layout.snapshot, layout.root) { view ->
            if (view is ViewGroup) (0 until view.childCount).map(view::getChildAt) else emptyList()
        }
        uid_by_view = IdentityHashMap<View, Int>().apply { view_by_uid.forEach { (uid, view) -> put(view, uid) } }
        container_uids = layout.snapshot.shapes.filter { it.is_container }.map { it.uid }.toSet()

        view_by_uid.forEach { (uid, view) -> if (uid !in container_uids) neutralize_for_preview(view) }

        val to_reveal = selected_uid
        scaler.post {
            if (shown !== layout) return@post
            restore_scroll(scrolls)
            to_reveal?.let { revealed_uid = it; reveal(it) }
        }
    }

    fun clear() {
        if (shown == null) return
        scaler.removeAllViews()
        view_by_uid = emptyMap()
        uid_by_view.clear()
        container_uids = emptySet()
        shown = null
    }

    override fun dispatchApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
        val bars = without_ime(insets)
        last_bar_insets = bars
        return super.dispatchApplyWindowInsets(bars)
    }

    fun release() {
        observer.reset()
        on_tap = null
        on_long_press = null
        on_pick_up = null
        on_drag_move = null
        on_drag_end = null
        on_before_draw = null
        scaler.removeAllViews()
        view_by_uid = emptyMap()
        uid_by_view.clear()
        shown = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(pre_draw_listener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(pre_draw_listener)
        observer.reset()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val body_height = (height - top_inset_px).coerceAtLeast(0)
        val inner_width = if (scale < 1f) design_width_px else width
        val screen_height = if (scale < 1f) (body_height / scale + 0.5f).toInt() else body_height

        val content_height = if (root_scrolls_vertically()) screen_height else {
            scaler.measure(
                MeasureSpec.makeMeasureSpec(inner_width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            )
            scaler.measuredHeight
        }
        val inner_height = maxOf(screen_height, content_height)

        taller_than_screen = content_height > screen_height
        scaler.measure(
            MeasureSpec.makeMeasureSpec(inner_width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(inner_height, MeasureSpec.EXACTLY)
        )
        setMeasuredDimension(width, height)
    }

    private fun root_scrolls_vertically(): Boolean =
        when (scaler.getChildAt(0)) {
            is ScrollView, is NestedScrollView, is AbsListView -> true
            else -> false
        }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val scaled_width = (scaler.measuredWidth * scale + 0.5f).toInt()
        val scaler_left = (measuredWidth - scaled_width) / 2
        scaler.layout(scaler_left, top_inset_px, scaler_left + scaler.measuredWidth, top_inset_px + scaler.measuredHeight)

        if (scrollY > max_scroll_y()) scrollTo(scrollX, max_scroll_y())
        scrollable = can_scroll()
    }

    private var taller_than_screen = false

    private fun max_scroll_y(): Int =
        if (!taller_than_screen) 0
        else (top_inset_px + scaler.measuredHeight * scale + bottom_bleed_px - height).roundToInt().coerceAtLeast(0)

    private fun can_scroll(): Boolean = taller_than_screen && max_scroll_y() > 0

    override fun scrollTo(x: Int, y: Int) {
        super.scrollTo(x, y.coerceIn(0, max_scroll_y()))
    }

    override fun computeVerticalScrollRange(): Int =
        if (!taller_than_screen) height
        else (top_inset_px + scaler.measuredHeight * scale + bottom_bleed_px).roundToInt()

    override fun computeVerticalScrollOffset(): Int = scrollY

    override fun computeVerticalScrollExtent(): Int = height

    override fun requestChildRectangleOnScreen(child: View, rect: Rect, immediate: Boolean): Boolean {
        val top = top_inset_px + rect.top * scale - scrollY
        val bottom = top_inset_px + rect.bottom * scale - scrollY
        val view_top = top_inset_px.toFloat()
        val view_bottom = (height - bottom_bleed_px).toFloat()
        val delta = when {
            bottom - top >= view_bottom - view_top -> if (top > view_bottom) top - view_top else 0f
            bottom > view_bottom -> bottom - view_bottom
            top < view_top -> top - view_top
            else -> 0f
        }
        if (delta == 0f) return false
        scrollBy(0, delta.roundToInt())
        return true
    }

    private var swallowing_gesture = false

    private var host_owns_gesture = false

    private var page_scrolling = false

    private var page_scroll_declined = false
    private var down_x = 0f
    private var down_y = 0f
    private var last_y = 0f

    private var down_scroller: View? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            swallowing_gesture = false
            host_owns_gesture = false
            page_scrolling = false
            page_scroll_declined = false
            down_x = event.x
            down_y = event.y
            last_y = event.y
            down_scroller = null
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                observer.on_event(event.actionMasked, event.x, event.y)
                if (observer.dragging && !swallowing_gesture) {
                    swallowing_gesture = true
                    cancel_children(event)
                }
                if (swallowing_gesture) return true

                if (observer.held && event.actionMasked == MotionEvent.ACTION_MOVE) return true
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            if (page_scrolling) {
                scrollBy(0, (last_y - event.y).roundToInt())
            } else if (!page_scroll_declined) {
                decide_page_scroll(event)
            }
            last_y = event.y

            if (page_scrolling) return true
        }
        return super.dispatchTouchEvent(event)
    }

    private fun decide_page_scroll(move: MotionEvent) {
        val dx = move.x - down_x
        val dy = move.y - down_y
        if (maxOf(abs(dx), abs(dy)) <= touch_slop_px) return
        if (abs(dx) > abs(dy) || !can_scroll()) {
            page_scroll_declined = true
            return
        }
        val scroller = down_scroller ?: vertical_scroller_at(down_x, down_y)?.also { down_scroller = it }

        val direction = if (move.y < last_y) 1 else if (move.y > last_y) -1 else 0
        if (scroller != null && direction != 0 && scroller.canScrollVertically(direction)) return
        if (!host_owns_gesture) cancel_children(move)
        page_scrolling = true
    }

    private fun vertical_scroller_at(x: Float, y: Float): View? {
        var group = scaler.getChildAt(0) as? ViewGroup ?: return null
        var px = (x - scaler.left) / scale
        var py = (y + scrollY - scaler.top) / scale
        var found: View? = null
        while (true) {
            if (group is ScrollView || group is NestedScrollView || group is AbsListView) found = group

            val hit = (group.childCount - 1 downTo 0).firstNotNullOfOrNull { index ->
                val child = group.getChildAt(index)
                val cx = px - child.left + group.scrollX
                val cy = py - child.top + group.scrollY
                if (child.visibility == View.GONE || cx < 0 || cy < 0 || cx >= child.width || cy >= child.height) null
                else child to Offset(cx, cy)
            } ?: return found
            group = hit.first as? ViewGroup ?: return found
            px = hit.second.x
            py = hit.second.y
        }
    }

    private fun cancel_children(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) host_owns_gesture = true
        return true
    }

    private fun root_uid(): Int? = scaler.getChildAt(0)?.let(uid_by_view::get)

    private fun rect_in_scaler(view: View): hit_rect {
        val rect = Rect()
        view.getDrawingRect(rect)
        scaler.offsetDescendantRectToMyCoords(view, rect)
        return hit_rect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
    }

    fun hit_test(x: Float, y: Float, ignored: Set<Int> = emptySet()): preview_hit? {
        if (x < 0 || y < 0 || x >= width || y >= height) return null

        val point_x = (x - scaler.left) / scale
        val point_y = (y + scrollY - scaler.top) / scale
        val root_rect = scaler.getChildAt(0)?.let(::rect_in_scaler)
            ?: hit_rect(0f, 0f, scaler.width.toFloat(), scaler.height.toFloat())
        val view = topmost_view_at(scaler, point_x, point_y, ignored)
        if (view == null) {
            return preview_hit(
                uid = null, fx = 0.5f, fy = 0.5f,
                geometry = hit_geometry(0.5f, 0.5f, point_x, point_y, emptyList(), root_rect, metrics = this)
            )
        }

        val rect = rect_in_scaler(view)
        val parent_view = view.parent as? View
        val parent_rect = if (parent_view != null && parent_view !== scaler) rect_in_scaler(parent_view) else rect
        val container_view = if (is_container_view(view)) view else parent_view as? ViewGroup
        val children = if (container_view is ViewGroup) {
            (0 until container_view.childCount)
                .map(container_view::getChildAt)
                .mapNotNull { child -> uid_by_view[child]?.takeIf { it !in ignored }?.let { rect_in_scaler(child) } }
        } else {
            emptyList()
        }
        return preview_hit(
            uid = uid_by_view[view],
            fx = ((point_x - rect.left) / (rect.right - rect.left).coerceAtLeast(1f)).coerceIn(0f, 1f),
            fy = ((point_y - rect.top) / (rect.bottom - rect.top).coerceAtLeast(1f)).coerceIn(0f, 1f),
            geometry = hit_geometry(
                parent_fx = ((point_x - parent_rect.left) / (parent_rect.right - parent_rect.left).coerceAtLeast(1f)).coerceIn(0f, 1f),
                parent_fy = ((point_y - parent_rect.top) / (parent_rect.bottom - parent_rect.top).coerceAtLeast(1f)).coerceIn(0f, 1f),
                x = point_x,
                y = point_y,
                children = children,
                root = root_rect,
                metrics = this
            )
        )
    }

    private fun is_container_view(view: View): Boolean =
        view is ViewGroup && (uid_by_view[view] ?: -1) in container_uids

    private fun topmost_view_at(group: ViewGroup, x: Float, y: Float, ignored: Set<Int>): View? {
        for (index in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(index)
            if (child.visibility == View.GONE || child.width <= 0 || child.height <= 0) continue
            if (uid_by_view[child] in ignored) continue
            val child_x = x - child.left + group.scrollX
            val child_y = y - child.top + group.scrollY
            if (child_x < 0 || child_y < 0 || child_x >= child.width || child_y >= child.height) continue
            if (child is ViewGroup && is_container_view(child)) return topmost_view_at(child, child_x, child_y, ignored) ?: child
            return child
        }
        return null
    }

    override fun rect_of(uid: Int): RectF? {
        val view = view_by_uid[uid] ?: return null
        if (view.width <= 0 || view.height <= 0) return null
        val rect = Rect()
        view.getDrawingRect(rect)
        scaler.offsetDescendantRectToMyCoords(view, rect)

        var ancestor = view.parent
        while (ancestor is View && ancestor !== scaler) {
            val visible = Rect()
            ancestor.getDrawingRect(visible)
            scaler.offsetDescendantRectToMyCoords(ancestor, visible)
            if (!rect.intersect(visible)) return null
            ancestor = ancestor.parent
        }
        if (rect.isEmpty) return null
        val visible = RectF(
            scaler.left + rect.left * scale,
            scaler.top + rect.top * scale - scrollY,
            scaler.left + rect.right * scale,
            scaler.top + rect.bottom * scale - scrollY
        )

        val viewport = RectF(0f, top_inset_px.toFloat(), width.toFloat(), height.toFloat())
        if (!visible.intersect(viewport)) return null
        return visible
    }

    override fun to_host_rect(rect: hit_rect): RectF = RectF(
        scaler.left + rect.left * scale,
        scaler.top + rect.top * scale - scrollY,
        scaler.left + rect.right * scale,
        scaler.top + rect.bottom * scale - scrollY
    )

    fun reveal(uid: Int) {
        val view = view_by_uid[uid] ?: return
        view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), false)
    }

    private fun reveal_if_hidden(uid: Int) {
        revealed_uid = uid
        if (rect_of(uid) == null) reveal(uid)
    }

    override val px_per_dp: Float get() = resources.displayMetrics.density

    override val snap_distance_px: Float
        get() = SNAP_DISTANCE_DP * resources.displayMetrics.density / scale

    override fun node_rect(uid: Int): hit_rect? =
        view_by_uid[uid]?.takeIf { it.width > 0 && it.height > 0 }?.let(::rect_in_scaler)

    override fun container_of(uid: Int?): container_box? {
        val view = if (uid == null) scaler.getChildAt(0) ?: return null else view_by_uid[uid] ?: return null
        return container_box(
            rect = rect_in_scaler(view),
            padding_left = view.paddingLeft.toFloat(),
            padding_top = view.paddingTop.toFloat(),
            padding_right = view.paddingRight.toFloat(),
            padding_bottom = view.paddingBottom.toFloat()
        )
    }

    private class scroll_position(val x: Int, val y: Int, val first: Int, val top: Int)

    private fun capture_scroll(): Map<Int, scroll_position> {
        val result = mutableMapOf<Int, scroll_position>()
        view_by_uid.forEach { (uid, view) ->
            when (view) {
                is ScrollView -> result[uid] = scroll_position(view.scrollX, view.scrollY, 0, 0)
                is HorizontalScrollView -> result[uid] = scroll_position(view.scrollX, view.scrollY, 0, 0)
                is NestedScrollView -> result[uid] = scroll_position(view.scrollX, view.scrollY, 0, 0)
                is AbsListView -> result[uid] =
                    scroll_position(0, 0, view.firstVisiblePosition, view.getChildAt(0)?.top ?: 0)
            }
        }
        return result
    }

    private fun restore_scroll(positions: Map<Int, scroll_position>) {
        positions.forEach { (uid, position) ->
            when (val view = view_by_uid[uid]) {
                is ScrollView -> view.scrollTo(position.x, position.y)
                is HorizontalScrollView -> view.scrollTo(position.x, position.y)
                is NestedScrollView -> view.scrollTo(position.x, position.y)
                is AbsListView -> view.setSelectionFromTop(position.first, position.top)
            }
        }
    }
}

private fun neutralize_for_preview(view: View) {
    view.isFocusable = false
    view.isFocusableInTouchMode = false
    view.isClickable = false
    view.isLongClickable = false
    if (view is android.widget.EditText) {
        view.inputType = android.text.InputType.TYPE_NULL
        view.keyListener = null
    }
    if (view is android.widget.AbsSeekBar || view is android.widget.AbsSpinner ||
        view is android.widget.NumberPicker || view is android.widget.DatePicker ||
        view is android.widget.TimePicker || view is android.webkit.WebView
    ) {
        view.setOnTouchListener { _, _ -> true }
    }
}

@Composable
internal fun designer_preview(
    snapshot: preview_snapshot?,
    project_dir: File,
    uids: designer_uids,
    selected: d_node?,
    lifted_uid: Int?,
    drop: drop_plan?,
    bridge: preview_bridge,
    on_tap: (preview_hit?) -> Unit,
    on_long_press: (preview_hit) -> Unit,
    on_pick_up: (preview_hit) -> Unit,
    on_drag_move: (Offset) -> Unit,
    on_drag_end: (cancelled: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = designer_colors()
    val density = LocalDensity.current
    val device_background = colors.card_bg.toArgb()
    var loaded by remember { mutableStateOf<loaded_layout?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var host by remember { mutableStateOf<designer_preview_host?>(null) }
    var host_origin by remember { mutableStateOf(Offset.Zero) }
    val overlay_tick = remember { overlay_tick_state() }

    LaunchedEffect(snapshot) {
        if (snapshot == null) {
            loaded = null
            error = null
            return@LaunchedEffect
        }
        delay(PREVIEW_RELOAD_DELAY_MS)
        val result = withContext(Dispatchers.IO) { runCatching { load_layout(context, snapshot, project_dir) } }
        result.fold(
            onSuccess = { loaded = it; error = null },
            onFailure = { error = it.message ?: "未知错误" }
        )
    }

    val selected_uid = selected?.uid

    BoxWithConstraints(modifier.fillMaxSize()) {
        val screen_px = context.resources.displayMetrics.widthPixels
        val scale = (with(density) { maxWidth.toPx() } / screen_px).coerceAtMost(1f)
        val top_inset_px = with(density) { PREVIEW_TOP_INSET.roundToPx() }

        Box(Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx ->
                    designer_preview_host(ctx).also { created ->
                        created.setBackgroundColor(device_background)
                        host = created
                    }
                },
                update = { view ->
                    view.set_geometry(scale, screen_px, top_inset_px)
                    view.selected_uid = selected_uid
                    val current = loaded
                    if (current == null) view.clear() else view.show(current)
                    view.on_tap = on_tap
                    view.on_long_press = on_long_press
                    view.on_pick_up = on_pick_up
                    view.on_drag_move = { x, y -> on_drag_move(Offset(host_origin.x + x, host_origin.y + y)) }
                    view.on_drag_end = on_drag_end

                    if (selected == null && drop == null) {
                        view.on_before_draw = null
                    } else {
                        view.on_before_draw = {
                            val key = buildString {
                                selected?.uid?.let { append(view.rect_of(it)) }
                                drop?.let { plan ->
                                    plan.container_uid?.let { append(view.rect_of(it)) }
                                    plan.before?.let { append(view.to_host_rect(it)) }
                                    plan.after?.let { append(view.to_host_rect(it)) }
                                }
                            }
                            overlay_tick.update(key)
                        }
                    }
                    bridge.hit_test = { page, ignored ->
                        view.hit_test(page.x - host_origin.x, page.y - host_origin.y, ignored)
                    }

                    bridge.measure_new = { tag -> measure_new_component(view.context, tag, project_dir, screen_px, uids) }
                    bridge.to_page_rect = { rect ->
                        val in_host = view.to_host_rect(rect)
                        RectF(
                            host_origin.x + in_host.left,
                            host_origin.y + in_host.top,
                            host_origin.x + in_host.right,
                            host_origin.y + in_host.bottom
                        )
                    }
                },
                onRelease = { view ->
                    bridge.clear()
                    host = null
                    view.release()
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .onGloballyPositioned { host_origin = it.positionInRoot() }
            )

            designer_preview_overlay(
                geometry = host,
                selected = selected,
                lifted_uid = lifted_uid,
                drop = drop,
                tick = overlay_tick,
                modifier = Modifier.fillMaxSize()
            )

            if (snapshot == null) {
                Text(
                    text = "布局是空的\n从左边拖一个布局进来，或者点「布局」页签直接添加",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = colors.editor_hint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else if (selected == null && loaded != null) {
                Text(
                    text = if (host?.scrollable == true) {
                        "点按选中 · 长按后拖动可移动\n内容比一屏高，上下拖动翻看"
                    } else {
                        "点按选中 · 长按后拖动可移动"
                    },
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    textAlign = TextAlign.Center,
                    color = colors.editor_hint,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.editor_bg.copy(alpha = 0.86f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            error?.let { message ->
                Text(
                    text = "预览暂时无法更新：$message",
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = colors.danger,
                    maxLines = 2,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp)
                        .padding(horizontal = 8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clipToBounds()
                        .background(colors.editor_bg.copy(alpha = 0.94f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
internal fun designer_preview_overlay(
    geometry: preview_geometry?,
    selected: d_node?,
    lifted_uid: Int?,
    drop: drop_plan?,
    tick: overlay_tick_state,
    modifier: Modifier = Modifier
) {
    val colors = designer_colors()
    val density = LocalDensity.current
    val accent = colors.editor_icon

    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            tick.tick
            val positions = geometry ?: return@Canvas
            selected?.let { node ->
                positions.rect_of(node.uid)?.let { rect ->
                    draw_selection(rect, accent, lifted = node.uid == lifted_uid)
                }
            }
            drop?.let { plan -> draw_drop_target(plan, positions, accent) }
        }

        val selected_node = selected
        if (selected_node != null) {
            val label_height_px = with(density) {
                LABEL_VERTICAL_PADDING.roundToPx() * 2 + LABEL_LINE_HEIGHT.roundToPx()
            }
            Text(
                text = selection_label_text(selected_node),
                fontSize = LABEL_FONT_SIZE,
                lineHeight = LABEL_LINE_HEIGHT,
                fontWeight = FontWeight.SemiBold,
                color = colors.card_bg,
                maxLines = 1,
                modifier = Modifier
                    .offset {
                        tick.tick
                        val rect = geometry?.rect_of(selected_node.uid)
                            ?: return@offset IntOffset(-10_000, -10_000)
                        val top = if (rect.top >= label_height_px) {
                            rect.top - label_height_px
                        } else {
                            rect.top - label_height_px / 2f
                        }
                        IntOffset(rect.left.roundToInt(), top.roundToInt())
                    }
                    .background(accent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 4.dp, vertical = LABEL_VERTICAL_PADDING)
            )
        }
    }
}

private val LABEL_FONT_SIZE = 8.sp
private val LABEL_LINE_HEIGHT = 10.sp
private val LABEL_VERTICAL_PADDING = 2.dp

private fun load_layout(context: Context, snapshot: preview_snapshot, project_dir: File): loaded_layout {
    val tmp = File.createTempFile("design", ".xml", context.cacheDir)
    try {
        tmp.writeText(snapshot.xml)

        val result = runtime_layout_loader(context, for_preview = true).load(tmp, project_dir)
        return loaded_layout(snapshot, result.root)
    } finally {
        tmp.delete()
    }
}

internal fun selection_label_text(node: d_node): String =
    tag_cn(node.tag) + node.id.takeIf { it.isNotBlank() }?.let { "  #$it" }.orEmpty()

private fun DrawScope.draw_selection(rect: RectF, accent: Color, lifted: Boolean) {
    val corner = CornerRadius(3.dp.toPx(), 3.dp.toPx())
    val top_left = Offset(rect.left, rect.top)
    val size = Size(rect.width(), rect.height())
    if (lifted) {
        drawRoundRect(accent.copy(alpha = 0.14f), top_left, size, corner)
        drawRoundRect(accent, top_left, size, corner, style = Stroke(1.5.dp.toPx()))
        return
    }
    drawRoundRect(
        color = accent,
        topLeft = top_left,
        size = size,
        cornerRadius = corner,
        style = Stroke(
            width = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()))
        )
    )
}

private fun DrawScope.draw_drop_target(plan: drop_plan, geometry: preview_geometry, accent: Color) {
    if (plan.container_uid == null) {
        val inset = 2.dp.toPx()
        draw_container_highlight(RectF(inset, inset, size.width - inset, size.height - inset), accent)
        return
    }
    val container = geometry.rect_of(plan.container_uid) ?: return
    when (plan.hint) {
        drop_hint.LINE -> draw_insertion_line(plan, container, geometry, accent)
        drop_hint.POSITION -> draw_free_position(plan, container, geometry, accent)
        drop_hint.CONTAINER -> draw_container_highlight(container, accent)
    }
}

private fun DrawScope.draw_container_highlight(rect: RectF, accent: Color) {
    val top_left = Offset(rect.left, rect.top)
    val rect_size = Size(rect.width(), rect.height())
    val corner = CornerRadius(6.dp.toPx(), 6.dp.toPx())
    drawRoundRect(color = accent.copy(alpha = 0.10f), topLeft = top_left, size = rect_size, cornerRadius = corner)
    drawRoundRect(
        color = accent,
        topLeft = top_left,
        size = rect_size,
        cornerRadius = corner,
        style = Stroke(
            width = 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))
        )
    )
}

private fun DrawScope.draw_insertion_line(
    plan: drop_plan,
    container: RectF,
    geometry: preview_geometry,
    accent: Color
) {
    val pad = 4.dp.toPx()
    val gap = 3.dp.toPx()
    val horizontal = plan.along_horizontal

    val anchor = plan.anchor_uid?.let(geometry::rect_of)
    val before = plan.before?.let(geometry::to_host_rect) ?: anchor?.takeIf { plan.after_anchor }
    val after = plan.after?.let(geometry::to_host_rect) ?: anchor?.takeIf { !plan.after_anchor }

    val along_start = (if (horizontal) container.left else container.top) + pad
    val along_end = (if (horizontal) container.right else container.bottom) - pad

    val across_start = (if (horizontal) container.top else container.left) + pad
    val across_end = (if (horizontal) container.bottom else container.right) - pad
    if (along_end <= along_start || across_end <= across_start) return
    val across = across_end - across_start
    val (line_start, line_end) = when (plan.cross_third) {
        1 -> (across_start + across / 3f) to (across_end - across / 3f)
        2 -> (across_end - across / 3f) to across_end
        else -> across_start to across_end
    }

    val before_edge = before?.let { if (horizontal) it.right else it.bottom }
    val after_edge = after?.let { if (horizontal) it.left else it.top }
    val position = when {
        before_edge != null && after_edge != null -> (before_edge + after_edge) / 2f
        before_edge != null -> before_edge + gap
        after_edge != null -> after_edge - gap
        else -> along_start
    }.coerceIn(along_start, along_end)

    val width = 3.dp.toPx()
    if (horizontal) {
        drawLine(accent, Offset(position, line_start), Offset(position, line_end), width, StrokeCap.Round)
    } else {
        drawLine(accent, Offset(line_start, position), Offset(line_end, position), width, StrokeCap.Round)
    }
}
