package com.jmwl.gostudio.designer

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
import com.jmwl.gostudio.runtime.runtime_layout_loader
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.io.File
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 连续修改（打字、按住步进键）时，手停这么久才重新渲染预览。 */
private const val PREVIEW_RELOAD_DELAY_MS = 90L

/** 拖动组件时，手指离中线或容器边缘多近（屏幕上的 dp）就吸上去。 */
private const val SNAP_DISTANCE_DP = 8f

/**
 * 预览区和页面其余部分之间的桥。原生 View 那边把查询入口挂上来，拖拽落点计算从这里调。
 * 预览还没准备好（或者已经被关掉）的时候里面是空的。
 */
internal class preview_bridge {
    /**
     * 页面坐标 → 该点的命中信息。第二个参数是不参与命中的节点（正在被拖动的那个，和它里面的全部节点）。
     * 手指不在预览区里，或者预览没就绪时为 null；在预览区里但落在布局之外时 [preview_hit.uid] 为 null。
     */
    var hit_test: ((Offset, Set<Int>) -> preview_hit?)? = null

    /** 量一个刚从组件栏拖出来的新组件有多大（见 [measure_new_component]）。 */
    var measure_new: ((String) -> carried_item?)? = null

    /** 虚拟屏幕坐标里的矩形 → 页面坐标：拖动浮牌要知道组件落位的框在页面的哪儿，好让开它。 */
    var to_page_rect: ((hit_rect) -> RectF?)? = null

    fun clear() {
        hit_test = null
        measure_new = null
        to_page_rect = null
    }
}

/** 一次渲染出来的布局：对应的树快照，和由它构建出的根视图。 */
internal class loaded_layout(val snapshot: preview_snapshot, val root: View)

/** 选中框、落点提示这些覆盖层要的几何信息。正式运行时由 [designer_preview_host] 提供，桌面预览里可以用一份写死的。 */
internal interface preview_geometry {
    /** 节点在宿主里的框（已经乘过缩放比、算好滚动和挪动）；节点完全看不见时为 null。 */
    fun rect_of(uid: Int): RectF?

    /** 虚拟屏幕坐标里的矩形 → 宿主坐标。 */
    fun to_host_rect(rect: hit_rect): RectF
}

/**
 * 覆盖层的重画计数。预览里的视图滚动、重排不会经过 Compose，所以宿主每帧绘制前把位置报上来：
 * 位置变了才加一，画选中框的那层读到变化才重画。
 */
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

/**
 * 预览宿主：一块等比缩放的「虚拟屏幕」。
 *
 * 布局是按整屏宽度排版的，而右侧预览区比整屏窄。所以把布局放进一块虚拟屏幕
 * （宽 = 整屏宽，高 = 预览区可用高度 ÷ 缩放比），再整体缩小到预览区的宽度：比例、字号、间距都和真机上一致。
 * 宿主自己铺满整个预览区，虚拟屏幕在其中水平居中、顶部留出一条放名字标签，两侧露出来的窄边点到就算「点在布局外」。
 *
 * 布局内容比一屏高、根布局自己又不能滚动（比如一整列竖排的线性布局）时，虚拟屏幕按内容的高度加长，
 * 在预览区里上下拖动就能看到下面的部分（见 [decide_page_scroll]）：手指底下那层滚动容器还能滚时先让它滚，
 * 它滚到头之后预览接着滚。根布局自己就是滚动视图的照旧由它自己滚，虚拟屏幕不加长。
 *
 * 触摸由宿主的 dispatchTouchEvent 统一观察：一个手势里的每个事件都会经过这里，
 * 所以滚动视图照常滚动、拖动条被按住不动，都不影响点选、长按和长按之后拖动的识别。
 * 没有子控件处理触摸时由宿主自己接住（见 [onTouchEvent]），否则这个手势后面的按下、抬起就不再经过宿主了。
 *
 * 属性面板是浮在预览上面的，不参与这里的布局：面板开合时预览一动不动。
 */
internal class designer_preview_host(context: Context) : FrameLayout(context), preview_geometry, preview_metrics {
    private val scaler = FrameLayout(context)
    private val observer: tap_observer
    private val touch_slop_px = ViewConfiguration.get(context).scaledTouchSlop

    /** 内容滚到底之后下面再留的一条空白，最下面的组件不贴着预览区底边。 */
    private val bottom_bleed_px = (12 * resources.displayMetrics.density).toInt()

    private var scale = 1f
    private var design_width_px = 0
    private var top_inset_px = 0

    /** 内容比预览区高、可以上下拖动翻看。排好版之后才有意义，底下的提示文字看它。 */
    var scrollable by mutableStateOf(false)
        private set

    /** 当前显示的布局里 uid → 视图，以及反查表。 */
    private var view_by_uid: Map<Int, View> = emptyMap()
    private var uid_by_view = IdentityHashMap<View, Int>()
    private var container_uids: Set<Int> = emptySet()
    private var shown: loaded_layout? = null

    /** 当前选中的节点：换了一版布局之后，等它排好版再把它滚到可见范围里。 */
    var selected_uid: Int? = null

    /** 上一次请它「让人看见」的节点：选中没变就不重复请（见 [show]）。 */
    private var revealed_uid: Int? = null

    /** 点了一下：uid 为 null 表示点在布局外。 */
    var on_tap: ((preview_hit?) -> Unit)? = null
    /** 长按之后没拖动就松手。 */
    var on_long_press: ((preview_hit) -> Unit)? = null
    /** 长按选中了一个可以拖走的组件（手指还没动）。 */
    var on_pick_up: ((preview_hit) -> Unit)? = null
    /** 长按之后拖动布局里已有的组件（开始拖的那一下也会回调一次）。坐标是宿主坐标。 */
    var on_drag_move: ((Float, Float) -> Unit)? = null
    var on_drag_end: ((Boolean) -> Unit)? = null
    /** 每一帧绘制前回调一次：视图滚动、重排之后，外面画的选中框要跟着动。 */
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
                // 根布局没地方可挪，布局外的空白没什么可拖
                val hit = hit_test(x, y)?.takeIf { it.uid != null && it.uid != root_uid() }
                    ?: return@tap_observer false
                designer_haptic(HapticFeedbackConstants.LONG_PRESS)
                on_pick_up?.invoke(hit)
                true
            },
            on_long_press_end = { x, y -> hit_test(x, y)?.let { on_long_press?.invoke(it) } },
            // 刚开始拖的那一下也算一次移动：浮牌和落点提示立刻出现
            on_drag_start = { x, y -> on_drag_move?.invoke(x, y) },
            on_drag_move = { x, y -> on_drag_move?.invoke(x, y) },
            on_drag_end = { cancelled -> on_drag_end?.invoke(cancelled) }
        )
    }

    /**
     * 设置缩放比、虚拟屏幕宽度和顶部留白（px）。预览区宽到放得下整屏时 [new_scale] 传 1，不缩放。
     */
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

    /** 显示一版布局；和当前显示的是同一版就不动（每次重组都会走到这里，不能回回重建视图）。 */
    fun show(layout: loaded_layout) {
        if (shown?.snapshot?.revision == layout.snapshot.revision) {
            // 版面没变、只是换了选中的节点（比如从组件树里选了一个在屏幕外面的组件）：把它滚进可见范围
            val uid = selected_uid
            if (uid != null && uid != revealed_uid) reveal_if_hidden(uid)
            return
        }
        val scrolls = capture_scroll()
        // 同一个布局重新渲染时，预览滚到了哪儿就留在哪儿（改一个靠下的组件不该跳回最顶上）；
        // 换了一个文件（根节点都不是同一个了）从最顶上开始
        val same_layout = shown?.snapshot?.shapes?.firstOrNull()?.uid == layout.snapshot.shapes.firstOrNull()?.uid
        if (!same_layout) scrollTo(0, 0)
        scaler.removeAllViews()
        (layout.root.parent as? ViewGroup)?.removeView(layout.root)
        scaler.addView(layout.root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        shown = layout

        view_by_uid = bind_preview_views(layout.snapshot, layout.root) { view ->
            if (view is ViewGroup) (0 until view.childCount).map(view::getChildAt) else emptyList()
        }
        uid_by_view = IdentityHashMap<View, Int>().apply { view_by_uid.forEach { (uid, view) -> put(view, uid) } }
        container_uids = layout.snapshot.shapes.filter { it.is_container }.map { it.uid }.toSet()
        // 普通控件在预览里只看来、不操作：点它们只是在设计器里选中
        view_by_uid.forEach { (uid, view) -> if (uid !in container_uids) neutralize_for_preview(view) }

        val to_reveal = selected_uid
        scaler.post {
            if (shown !== layout) return@post
            restore_scroll(scrolls)
            to_reveal?.let { revealed_uid = it; reveal(it) }
        }
    }

    /** 布局被清空时调用：把还在显示的那版撤掉。 */
    fun clear() {
        if (shown == null) return
        scaler.removeAllViews()
        view_by_uid = emptyMap()
        uid_by_view.clear()
        container_uids = emptySet()
        shown = null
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
        // 不限高度量一次，拿到内容真正需要多高。内容不到一屏时虚拟屏幕仍然按一屏高铺满（和以前一样）；
        // 超过一屏就按内容加长，多出来的部分在预览区里上下拖动来看（见 dispatchTouchEvent）。
        val content_height = if (root_scrolls_vertically()) screen_height else {
            scaler.measure(
                MeasureSpec.makeMeasureSpec(inner_width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            )
            scaler.measuredHeight
        }
        val inner_height = maxOf(screen_height, content_height)
        // 内容不到一屏时虚拟屏幕正好铺满预览区，下面不留空白、也不能滚
        taller_than_screen = content_height > screen_height
        scaler.measure(
            MeasureSpec.makeMeasureSpec(inner_width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(inner_height, MeasureSpec.EXACTLY)
        )
        setMeasuredDimension(width, height)
    }

    /** 根布局自己能不能上下滚。能滚的（ScrollView 这类）尺寸就是一屏，内容在里面滚，虚拟屏幕不加长。 */
    private fun root_scrolls_vertically(): Boolean =
        when (scaler.getChildAt(0)) {
            is ScrollView, is NestedScrollView, is AbsListView -> true
            else -> false
        }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        // 虚拟屏幕水平居中，上面留出放名字标签的一条。缩放以它的左上角为支点，所以占位宽度是缩小后的宽度
        val scaled_width = (scaler.measuredWidth * scale + 0.5f).toInt()
        val scaler_left = (measuredWidth - scaled_width) / 2
        scaler.layout(scaler_left, top_inset_px, scaler_left + scaler.measuredWidth, top_inset_px + scaler.measuredHeight)
        // 内容变矮了（删掉组件）之后，原来滚到的位置可能已经超出范围
        if (scrollY > max_scroll_y()) scrollTo(scrollX, max_scroll_y())
        scrollable = can_scroll()
    }

    /** 内容比一屏高，虚拟屏幕被加长过。只有这时预览才能滚（见 [max_scroll_y]）。 */
    private var taller_than_screen = false

    /** 宿主最多能往下滚多少：内容连着底下那条空白一起，刚好露出底边。内容不到一屏时是 0。 */
    private fun max_scroll_y(): Int =
        if (!taller_than_screen) 0
        else (top_inset_px + scaler.measuredHeight * scale + bottom_bleed_px - height).roundToInt().coerceAtLeast(0)

    private fun can_scroll(): Boolean = taller_than_screen && max_scroll_y() > 0

    override fun scrollTo(x: Int, y: Int) {
        super.scrollTo(x, y.coerceIn(0, max_scroll_y()))
    }

    // 滚动条：内容比一屏高时，滚动的那一下右侧有一条细条，松手后自动消失（系统默认行为）。
    // 内容不到一屏时范围和可视高度相等，系统不会画。
    override fun computeVerticalScrollRange(): Int =
        if (!taller_than_screen) height
        else (top_inset_px + scaler.measuredHeight * scale + bottom_bleed_px).roundToInt()

    override fun computeVerticalScrollOffset(): Int = scrollY

    override fun computeVerticalScrollExtent(): Int = height

    /**
     * 子树里的节点想让人看见自己（见 [reveal]）。走到宿主这里说明一路上的滚动容器都没滚，
     * 预览比一屏高时由宿主把它滚进可见范围。矩形是虚拟屏幕的坐标，乘缩放比才是宿主的坐标。
     */
    override fun requestChildRectangleOnScreen(child: View, rect: Rect, immediate: Boolean): Boolean {
        val top = top_inset_px + rect.top * scale - scrollY
        val bottom = top_inset_px + rect.bottom * scale - scrollY
        val view_top = top_inset_px.toFloat()
        val view_bottom = (height - bottom_bleed_px).toFloat()
        val delta = when {
            // 比一屏还高的节点（整个根布局、很高的容器）：露着一条就算看见了。硬把它的底边拖进来等于一下跳到头，
            // 选中它再改一个属性预览就跳。整个在屏幕外面才滚，并且从它的顶上开始看
            bottom - top >= view_bottom - view_top -> if (top > view_bottom) top - view_top else 0f
            bottom > view_bottom -> bottom - view_bottom
            top < view_top -> top - view_top
            else -> 0f
        }
        if (delta == 0f) return false
        scrollBy(0, delta.roundToInt())
        return true
    }

    /** 这个手势在拖动布局里已有的组件：它后面的事件都不再交给子控件。 */
    private var swallowing_gesture = false

    /** 按下时没有任何子控件接住这个手势（见 [onTouchEvent]）：后面的移动本来也不会再交给子控件。 */
    private var host_owns_gesture = false

    /** 这个手势正在滚动预览。 */
    private var page_scrolling = false

    /** 预览能滚、但这个手势不滚预览：横着走的（拖动条、横向滚动视图自己的事）。 */
    private var page_scroll_declined = false
    private var down_x = 0f
    private var down_y = 0f
    private var last_y = 0f

    /** 按下的位置压着的最里层那层竖向滚动容器；没压着滚动容器就是 null。 */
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
                    // 开始拖动已有组件：先让子控件知道这个手势作废（滚动视图别跟着手滚），之后的事件都由宿主接住
                    swallowing_gesture = true
                    cancel_children(event)
                }
                if (swallowing_gesture) return true
                // 长按选中了一个组件、手指还没动够：这时的轻微移动也不给子控件，滚动视图不会先抖一下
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
            // 这个手势在滚预览：移动不再交给子控件
            if (page_scrolling) return true
        }
        return super.dispatchTouchEvent(event)
    }

    /**
     * 手指刚动起来，看看这个手势滚不滚预览（预览比一屏高时才有这一步）：
     * - 横着走的不管：拖动条、横向滚动视图自己的事；
     * - 手指底下那层滚动容器还能往这个方向滚，先让它滚。它滚到头之后手指还在走，再由预览接着滚；
     * - 其余情况预览滚。子控件已经接住这个手势的（拖动条这类一按就跟着动的控件），先让它作废。
     */
    private fun decide_page_scroll(move: MotionEvent) {
        val dx = move.x - down_x
        val dy = move.y - down_y
        if (maxOf(abs(dx), abs(dy)) <= touch_slop_px) return
        if (abs(dx) > abs(dy) || !can_scroll()) {
            page_scroll_declined = true
            return
        }
        val scroller = down_scroller ?: vertical_scroller_at(down_x, down_y)?.also { down_scroller = it }
        // 手指往上走是往下滚（看后面的内容）
        val direction = if (move.y < last_y) 1 else if (move.y > last_y) -1 else 0
        if (scroller != null && direction != 0 && scroller.canScrollVertically(direction)) return
        if (!host_owns_gesture) cancel_children(move)
        page_scrolling = true
    }

    /** 宿主坐标 (x, y) 压着的最里层那层竖向滚动容器（ScrollView 这类）；压着的不是滚动容器返回 null。 */
    private fun vertical_scroller_at(x: Float, y: Float): View? {
        var group = scaler.getChildAt(0) as? ViewGroup ?: return null
        var px = (x - scaler.left) / scale
        var py = (y + scrollY - scaler.top) / scale
        var found: View? = null
        while (true) {
            if (group is ScrollView || group is NestedScrollView || group is AbsListView) found = group
            // 复合控件自带的子视图也照常往下找：数字选择器、日期选择器里面同样有自己的滚动容器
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

    /**
     * 没有子控件处理触摸时由宿主接住。
     * 不接的话，点在普通控件上时按下事件没人处理，这个手势后面的移动、抬起就不会再经过宿主，
     * 结果是点了一下没反应，过一会儿反而触发了长按。
     * 接住的同时记下「这个手势归宿主」，后面的上下拖动就是滚动预览。
     */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) host_owns_gesture = true
        return true
    }

    private fun root_uid(): Int? = scaler.getChildAt(0)?.let(uid_by_view::get)

    /** [view] 在虚拟屏幕坐标里的范围：各级滚动容器的滚动位置都已经算进去。 */
    private fun rect_in_scaler(view: View): hit_rect {
        val rect = Rect()
        view.getDrawingRect(rect)
        scaler.offsetDescendantRectToMyCoords(view, rect)
        return hit_rect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
    }

    /**
     * 宿主坐标处的命中结果。坐标在宿主外面返回 null；在宿主里但没有压着任何组件（布局两侧的窄边、
     * 布局外的空白）时返回 uid 为 null 的结果。
     *
     * @param ignored 不参与命中的节点：正在被拖动的组件和它里面的全部节点。拖动时手指肯定压在它自己身上，
     * 不排除掉的话落点永远是「它自己里面」
     */
    fun hit_test(x: Float, y: Float, ignored: Set<Int> = emptySet()): preview_hit? {
        if (x < 0 || y < 0 || x >= width || y >= height) return null
        // 事件坐标在预览区里，布局坐标还要算上宿主自己滚过的距离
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

    /**
     * 自顶向下找：后加进容器的子视图画在上面，所以倒着找，第一个命中的就是用户看到的最上层。
     * 只往「对应容器节点的视图」里找；复合控件自带的子视图不算。[ignored] 里的节点当作不存在。
     */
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

    /**
     * 节点在宿主里的矩形（已经乘过缩放比、算好居中偏移）。
     * 被滚动容器裁掉的部分不算在内，节点完全看不见时为 null。
     */
    override fun rect_of(uid: Int): RectF? {
        val view = view_by_uid[uid] ?: return null
        if (view.width <= 0 || view.height <= 0) return null
        val rect = Rect()
        view.getDrawingRect(rect)
        scaler.offsetDescendantRectToMyCoords(view, rect)
        // 滚出滚动容器的那一截在屏幕上并不可见，逐级和祖先的范围求交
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
        // 预览自己滚过之后，超出预览区上下边界的那一截同样看不见
        val viewport = RectF(0f, top_inset_px.toFloat(), width.toFloat(), height.toFloat())
        if (!visible.intersect(viewport)) return null
        return visible
    }

    /** 虚拟屏幕坐标里的矩形 → 宿主坐标。 */
    override fun to_host_rect(rect: hit_rect): RectF = RectF(
        scaler.left + rect.left * scale,
        scaler.top + rect.top * scale - scrollY,
        scaler.left + rect.right * scale,
        scaler.top + rect.bottom * scale - scrollY
    )

    /**
     * 让这个节点出现在可见范围里：先请它所在的滚动容器滚（根布局是 ScrollView 这类时），
     * 滚动容器没滚到的部分，预览比一屏高时由宿主自己滚（见 [requestChildRectangleOnScreen]）。
     * 只在换了一版布局之后调用（刚加进来的组件可能在屏幕外）。属性面板的开合不经过这里：
     * 面板是浮在预览上面的，预览自己一动不动。
     */
    fun reveal(uid: Int) {
        val view = view_by_uid[uid] ?: return
        view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), false)
    }

    /** 只是换了选中的节点、版面没变（见 [show]）：它整个在屏幕外面才滚进来看，露着一截的不动，点一下页面不跳。 */
    private fun reveal_if_hidden(uid: Int) {
        revealed_uid = uid
        if (rect_of(uid) == null) reveal(uid)
    }

    /* 帧 / 相对布局按落点定位要的量（见 free_position）。都是虚拟屏幕坐标，各级滚动容器的滚动位置都已经算进去 */

    override val px_per_dp: Float get() = resources.displayMetrics.density

    // 吸附距离按手指在屏幕上挪过的距离算：预览缩小了多少，换成虚拟屏幕上的像素就放大多少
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

    /* 滚动位置：重新渲染之后恢复，不然改一个属性预览就跳回顶部 */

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

/**
 * 让预览里的普通控件不响应操作：不出涟漪、不自己切换、不拿焦点（点了输入框不弹键盘）。
 *
 * 触摸照常往下传，不在这里截断：控件都把触摸吃掉的话，手指落在控件上时外面的滚动视图就滚不动了。
 * 只有「手指一放上去就会跟着动」的控件例外，它们直接吃掉触摸。
 */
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

/**
 * 右侧的实时预览：原生 View 按整屏宽度排版后等比缩小，上面叠一层 Compose 画选中框和拖拽落点。
 *
 * 每次布局变化都重新构建一遍原生视图。重建时旧的那版先留着，新的构建好再换，
 * 所以打字过程中预览不会闪成空白，中间状态的错误值（比如刚敲了一半的「16d」）也不会让预览消失。
 *
 * @param snapshot 当前布局的渲染快照；null 表示布局是空的
 * @param selected 当前选中的节点，用来画选中框和名字标签
 * @param lifted_uid 正被长按拖动的节点：选中框画成「拿起来」的样子
 * @param drop 拖拽悬停时的落点；没在拖是 null
 * @param on_pick_up 长按选中了一个可以拖动的组件
 * @param on_drag_move on_drag_end 长按之后拖动布局里已有的组件；坐标已经换算成页面坐标
 */
@Composable
internal fun designer_preview(
    snapshot: preview_snapshot?,
    project_dir: File,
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
    val colors = app_theme_provider.colors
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
        // 虚拟屏幕的宽度 = 这台手机的整屏宽度；预览区放得下就不缩放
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
                    // 有选中框或落点提示要画的时候，才每帧去查它们的位置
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
                    // 帧 / 相对布局按落点定位要的两样：新组件有多大、落位的框在页面的哪儿
                    bridge.measure_new = { tag -> measure_new_component(view.context, tag, project_dir, screen_px) }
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
                    .onGloballyPositioned { host_origin = it.positionInRoot() }
            )

            // 选中框、名字标签、落点提示：只负责画，不拦触摸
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

/**
 * 预览上面的覆盖层：选中框、选中组件的名字标签、拖拽落点提示。只画，不接收触摸。
 *
 * @param geometry 节点位置从哪儿问；预览还没建出来时为 null（这时什么都不画）
 * @param tick 预览里的视图滚动了、重排了就加一，这层跟着重画
 */
@Composable
internal fun designer_preview_overlay(
    geometry: preview_geometry?,
    selected: d_node?,
    lifted_uid: Int?,
    drop: drop_plan?,
    tick: overlay_tick_state,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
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

        // 名字标签：始终在选中框的外面、顶着上沿（像挂在框上沿的一块小牌），不盖住组件自己的内容。
        // 上面的空当放得下一整块就整个挂在上沿外；放不下（组件紧贴预览顶边）就骑在上沿线上、探出去一半，
        // 这时宁可往上压过预览的顶边一点，也不挪进框里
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
                    .background(accent, RoundedCornerShape(6.dp))
                    .padding(horizontal = 4.dp, vertical = LABEL_VERTICAL_PADDING)
            )
        }
    }
}

/** 名字标签的字号：故意比正文小，只起「告诉你选的是谁」的作用，不抢预览自己的内容。 */
private val LABEL_FONT_SIZE = 8.sp
private val LABEL_LINE_HEIGHT = 10.sp
private val LABEL_VERTICAL_PADDING = 2.dp

private fun load_layout(context: Context, snapshot: preview_snapshot, project_dir: File): loaded_layout {
    val tmp = File.createTempFile("design", ".xml", context.cacheDir)
    try {
        tmp.writeText(snapshot.xml)
        // 预览在后台线程上构建，WebView 这类控件在那里建不出来：让加载器换成占位视图
        val result = runtime_layout_loader(context, for_preview = true).load(tmp, project_dir)
        return loaded_layout(snapshot, result.root)
    } finally {
        tmp.delete()
    }
}

internal fun selection_label_text(node: d_node): String =
    tag_cn(node.tag) + node.id.takeIf { it.isNotBlank() }?.let { "  #$it" }.orEmpty()

/** 选中框：强调色虚线。实心填充会盖住控件自己的背景色，所以只描边；被拿起来拖动时改成实线加一层淡底。 */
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

/**
 * 拖拽悬停时的落点提示，跟着 [drop_plan.hint] 走：
 * - 排列类容器：贴着两个兄弟之间的一条粗线；落点在前 / 中 / 后哪一段，线就只画那一段（表示会靠那一侧对齐）；
 * - 帧 / 相对布局：组件跟着手指走，画出它松手后占的那块地方，吸到中线或边缘上时拉出参考线（见 [draw_free_position]）；
 * - 别的容器：整个容器描一圈；
 * - 布局为空时（新组件会成为根）把整个预览区框起来。
 */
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

/** 排列类容器：两个兄弟之间的插入线。落点那一侧不是默认的一侧时，线只画靠那一侧的三分之一。 */
private fun DrawScope.draw_insertion_line(
    plan: drop_plan,
    container: RectF,
    geometry: preview_geometry,
    accent: Color
) {
    val pad = 4.dp.toPx()
    val gap = 3.dp.toPx()
    val horizontal = plan.along_horizontal
    // 「装满了的滚动视图，放到它后面」这种情况没有兄弟范围，用锚点自己的框
    val anchor = plan.anchor_uid?.let(geometry::rect_of)
    val before = plan.before?.let(geometry::to_host_rect) ?: anchor?.takeIf { plan.after_anchor }
    val after = plan.after?.let(geometry::to_host_rect) ?: anchor?.takeIf { !plan.after_anchor }

    // 沿排列方向：插入线落在这一段里
    val along_start = (if (horizontal) container.left else container.top) + pad
    val along_end = (if (horizontal) container.right else container.bottom) - pad
    // 垂直于排列方向：线本身画在这一段里，按落点分成三段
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
