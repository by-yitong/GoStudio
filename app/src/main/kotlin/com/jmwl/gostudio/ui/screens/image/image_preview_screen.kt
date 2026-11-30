package com.jmwl.gostudio.ui.screens.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun image_preview_screen(file: File, on_back: () -> Unit) {
    val colors = app_theme_provider.colors
    val state = produceState<image_preview_state>(image_preview_state.loading, file) {
        value = withContext(Dispatchers.IO) { load_image(file) }
    }
    val current_state = state.value
    val bitmap = (current_state as? image_preview_state.ready)?.bitmap
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var box_size by remember { mutableStateOf(IntSize.Zero) }
    val displayed_size = remember(bitmap, box_size) {
        bitmap?.let { fit_size(it.width, it.height, box_size) }
    }

    fun clamp_offset(value: Offset, zoom: Float): Offset {
        val size = displayed_size ?: return Offset.Zero
        val max_x = ((size.width * zoom - box_size.width) / 2f).coerceAtLeast(0f)
        val max_y = ((size.height * zoom - box_size.height) / 2f).coerceAtLeast(0f)
        return Offset(value.x.coerceIn(-max_x, max_x), value.y.coerceIn(-max_y, max_y))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.editor_bg)
            .onSizeChanged { box_size = it }
            .pointerInput(displayed_size) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val next_zoom = (scale * zoom).coerceIn(1f, 8f)
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val moved = offset + pan - (centroid - center - offset) * (next_zoom / scale - 1)
                    scale = next_zoom
                    offset = if (next_zoom <= 1f) Offset.Zero else clamp_offset(moved, next_zoom)
                }
            }
            .pointerInput(displayed_size) {
                detectTapGestures(
                    onDoubleTap = { tap ->
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            scale = 2.5f
                            offset = clamp_offset((tap - center) * -1.5f, 2.5f)
                        }
                    }
                )
            }
    ) {
        when (val current = current_state) {
            image_preview_state.loading -> CircularProgressIndicator(
                color = colors.title_highlight,
                modifier = Modifier.align(Alignment.Center)
            )
            is image_preview_state.failed -> Text(
                text = current.message,
                color = colors.subtitle,
                fontSize = 14.sp,
                modifier = Modifier.align(Alignment.Center)
            )
            is image_preview_state.ready -> Image(
                bitmap = current.bitmap.asImageBitmap(),
                contentDescription = file.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.gradient_start.copy(alpha = 0.94f))
                .statusBarsPadding()
                .padding(end = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = on_back) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = colors.top_button_icon
                )
            }
            Text(
                text = file.name,
                color = colors.title_large,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            bitmap?.let {
                Text("${it.width} × ${it.height}", color = colors.subtitle, fontSize = 12.sp)
            }
        }
    }
}

private sealed interface image_preview_state {
    data object loading : image_preview_state
    data class ready(val bitmap: Bitmap) : image_preview_state
    data class failed(val message: String) : image_preview_state
}

private fun fit_size(width: Int, height: Int, box: IntSize): IntSize {
    if (box.width == 0 || box.height == 0) return IntSize.Zero
    val zoom = min(box.width.toFloat() / width, box.height.toFloat() / height)
    return IntSize((width * zoom).roundToInt(), (height * zoom).roundToInt())
}

private fun load_image(file: File): image_preview_state = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        image_preview_state.failed("无法解码这张图片")
    } else {
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeFile(file.path, options)
        if (bitmap == null) image_preview_state.failed("无法解码这张图片") else image_preview_state.ready(bitmap)
    }
} catch (_: OutOfMemoryError) {
    image_preview_state.failed("图片太大，内存不足")
} catch (e: Exception) {
    image_preview_state.failed(e.message ?: "无法打开图片")
}
