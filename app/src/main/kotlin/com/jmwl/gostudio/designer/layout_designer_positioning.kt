package com.jmwl.gostudio.designer

import android.content.Context
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.jmwl.gostudio.runtime.runtime_layout_loader
import java.io.File

/**
 * 帧 / 相对布局按落点定位时离不开 View 和 Compose 的两样东西（怎么把落点换算成属性在 layout_designer_editing.kt 里）：
 * 量一个新组件有多大，以及在预览上把落位画出来。
 */

/**
 * 量一个刚从组件栏拖出来的新组件自然有多大（虚拟屏幕像素）。
 *
 * 按整屏宽度（[width_px]）把它排一遍再量：结果就是它放进一个满宽的帧布局时的大小。拖到更窄的容器里会被压窄一点，
 * 落位时按容器的实际大小截断（见 [free_position]）。
 *
 * 在主线程上同步做：一次只建一个控件，量完就扔。拖动一开始就知道它多大，拖动过程中画出来的框、松手之后的位置
 * 才对得上，不用先放下去再挪一次。
 *
 * @return 大小，以及手指捏着它的正中间（从组件栏拖出来的组件是捏在中间的）。建不出来时为 null，落位退化成只看一个点
 */
internal fun measure_new_component(context: Context, tag: String, project_dir: File, width_px: Int): carried_item? =
    runCatching {
        val node = new_node(tag, null)
        // 默认带的上边距是给线性布局准备的，这里只量组件本身
        MARGIN_ATTRS.forEach(node.attrs::remove)
        val xml = "<FrameLayout layout_width=\"match_parent\" layout_height=\"wrap_content\">\n${serialize(node)}</FrameLayout>\n"
        val tmp = File.createTempFile("measure", ".xml", context.cacheDir)
        try {
            tmp.writeText(xml)
            val root = runtime_layout_loader(context, for_preview = true).load(tmp, project_dir).root as ViewGroup
            // 高度先不设限，量出来的是内容需要的高度；填满高度的那一轴另算（见 [carried_item.fill_height]）
            val unlimited = context.resources.displayMetrics.heightPixels * 4
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width_px, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(unlimited, View.MeasureSpec.AT_MOST)
            )
            val child = root.getChildAt(0)
            val width = child.measuredWidth.toFloat()
            val height = child.measuredHeight.toFloat()
            carried_item(
                width = width,
                height = height,
                fill_width = node.attrs["layout_width"] == "match_parent",
                fill_height = node.attrs["layout_height"] == "match_parent",
                grab_x = width / 2f,
                grab_y = height / 2f
            )
        } finally {
            tmp.delete()
        }
    }.getOrNull()

/**
 * 拖动时帧 / 相对布局里的落点提示（[drop_hint.POSITION]）：
 * 容器描一圈细虚线；吸到中线或边缘上时把那条参考线拉出来；松手后组件占的那块地方画成一个框，
 * 吸上了是实线，没吸上是虚线。只画，不接收触摸。
 *
 * @param container 目标容器在预览区里的范围
 * @param geometry 把虚拟屏幕坐标换成预览区坐标
 */
internal fun DrawScope.draw_free_position(
    plan: drop_plan,
    container: RectF,
    geometry: preview_geometry,
    accent: Color
) {
    drawRoundRect(
        color = accent.copy(alpha = 0.6f),
        topLeft = Offset(container.left, container.top),
        size = Size(container.width(), container.height()),
        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
        style = Stroke(
            width = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))
        )
    )

    // 参考线：贯穿整个容器，手指挡住中间一段也看得到两头
    val line_width = 1.5.dp.toPx()
    plan.guide_x?.let { x ->
        val at = geometry.to_host_rect(hit_rect(x, container.top, x, container.bottom)).left
        drawLine(accent, Offset(at, container.top), Offset(at, container.bottom), strokeWidth = line_width)
    }
    plan.guide_y?.let { y ->
        val at = geometry.to_host_rect(hit_rect(container.left, y, container.right, y)).top
        drawLine(accent, Offset(container.left, at), Offset(container.right, at), strokeWidth = line_width)
    }

    val frame = plan.frame?.let(geometry::to_host_rect) ?: return
    if (frame.width() <= 0f || frame.height() <= 0f) return
    val snapped = plan.row_snapped || plan.column_snapped
    val top_left = Offset(frame.left, frame.top)
    val size = Size(frame.width(), frame.height())
    val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
    drawRoundRect(accent.copy(alpha = if (snapped) 0.24f else 0.10f), top_left, size, corner)
    drawRoundRect(
        color = accent,
        topLeft = top_left,
        size = size,
        cornerRadius = corner,
        style = if (snapped) {
            Stroke(2.dp.toPx())
        } else {
            Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
        }
    )
}
