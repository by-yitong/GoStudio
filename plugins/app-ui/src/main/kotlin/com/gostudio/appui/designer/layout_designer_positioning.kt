package com.gostudio.appui.designer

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
import com.gostudio.appui.runtime.runtime_layout_loader
import java.io.File

internal fun measure_new_component(
    context: Context,
    tag: String,
    project_dir: File,
    width_px: Int,
    uids: designer_uids
): carried_item? =
    runCatching {
        val node = new_node(tag, null, uids, sized_when_empty = true)

        MARGIN_ATTRS.forEach(node.attrs::remove)
        val xml = "<FrameLayout layout_width=\"match_parent\" layout_height=\"wrap_content\">\n${serialize(node)}</FrameLayout>\n"
        val tmp = File.createTempFile("measure", ".xml", context.cacheDir)
        try {
            tmp.writeText(xml)
            val root = runtime_layout_loader(context, for_preview = true).load(tmp, project_dir).root as ViewGroup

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
