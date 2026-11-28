package com.jmwl.gostudio.project

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.InputStream
import kotlin.math.roundToInt

internal const val project_icon_pixels = 192
internal const val orientation_normal = 1
private const val exif_scan_bytes = 64 * 1024
private const val jpeg_marker_start_of_scan = 0xDA
private const val jpeg_marker_app1 = 0xE1
private const val exif_orientation_tag = 0x0112

internal fun write_square_icon_png(resolver: ContentResolver, uri_text: String, target: File): Boolean {
    return runCatching {
        val decoded = decode_oriented(resolver, Uri.parse(uri_text), project_icon_pixels) ?: return false
        val (width, height) = scaled_size(decoded.width, decoded.height, project_icon_pixels)
        val scaled = if (width == decoded.width && height == decoded.height) decoded
        else Bitmap.createScaledBitmap(decoded, width, height, true)
        val crop = square_crop_bounds(scaled.width, scaled.height)
        val square = Bitmap.createBitmap(scaled, crop[0], crop[1], crop[2], crop[3])
        write_png_atomically(square, target)
    }.getOrDefault(false)
}

internal fun decode_oriented(resolver: ContentResolver, uri: Uri, short_side: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(resolver, uri)
        return runCatching {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val (width, height) = scaled_size(info.size.width, info.size.height, short_side)
                decoder.setTargetSize(width, height)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
    }
    val orientation = resolver.openInputStream(uri)?.use { stream ->
        jpeg_exif_orientation(read_head(stream, exif_scan_bytes))
    } ?: orientation_normal
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample_size_for(maxOf(bounds.outWidth, bounds.outHeight), short_side)
    }
    val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: return null
    val degrees = exif_rotation_degrees(orientation)
    if (degrees == 0) return decoded
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
}

internal fun scaled_size(width: Int, height: Int, short_side: Int): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return short_side to short_side
    val ratio = short_side.toFloat() / minOf(width, height)
    return (width * ratio).roundToInt().coerceAtLeast(1) to (height * ratio).roundToInt().coerceAtLeast(1)
}

internal fun square_crop_bounds(width: Int, height: Int): IntArray {
    val side = minOf(width, height)
    return intArrayOf((width - side) / 2, (height - side) / 2, side, side)
}

internal fun sample_size_for(max_dimension: Int, min_side: Int): Int {
    var sample = 1
    while (max_dimension / (sample * 2) >= min_side) sample *= 2
    return sample
}

internal fun exif_rotation_degrees(orientation: Int): Int = when (orientation) {
    3 -> 180
    5, 6 -> 90
    7, 8 -> 270
    else -> 0
}

internal fun jpeg_exif_orientation(bytes: ByteArray): Int {
    if (bytes.size < 4 || u8(bytes, 0) != 0xFF || u8(bytes, 1) != 0xD8) return orientation_normal
    var position = 2
    while (position + 4 <= bytes.size) {
        if (u8(bytes, position) != 0xFF) return orientation_normal
        val marker = u8(bytes, position + 1)
        if (marker == 0xFF) {
            position += 1
            continue
        }
        if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) {
            position += 2
            continue
        }
        if (marker == jpeg_marker_start_of_scan) return orientation_normal
        val length = u16_be(bytes, position + 2)
        if (length < 2) return orientation_normal
        val payload = position + 4
        if (marker == jpeg_marker_app1 && payload + 6 <= bytes.size &&
            String(bytes, payload, 4, Charsets.US_ASCII) == "Exif"
        ) {
            return tiff_orientation(bytes, payload + 6)
        }
        position += 2 + length
    }
    return orientation_normal
}

private fun tiff_orientation(bytes: ByteArray, start: Int): Int {
    if (start + 8 > bytes.size) return orientation_normal
    val first = u8(bytes, start)
    val second = u8(bytes, start + 1)
    val little = first == 'I'.code && second == 'I'.code
    if (!little && !(first == 'M'.code && second == 'M'.code)) return orientation_normal
    fun u16(at: Int): Int = if (little) u8(bytes, at) or (u8(bytes, at + 1) shl 8)
    else (u8(bytes, at) shl 8) or u8(bytes, at + 1)
    fun u32(at: Int): Long = (0 until 4).fold(0L) { value, index ->
        val shift = if (little) index * 8 else (3 - index) * 8
        value or (u8(bytes, at + index).toLong() shl shift)
    }
    if (u16(start + 2) != 0x2A) return orientation_normal
    val directory = start + u32(start + 4).toInt()
    if (directory < start || directory + 2 > bytes.size) return orientation_normal
    val count = u16(directory)
    for (index in 0 until count) {
        val entry = directory + 2 + index * 12
        if (entry + 12 > bytes.size) return orientation_normal
        if (u16(entry) == exif_orientation_tag) return u16(entry + 8).takeIf { it in 1..8 } ?: orientation_normal
    }
    return orientation_normal
}

private fun read_head(stream: InputStream, limit: Int): ByteArray {
    val buffer = ByteArray(limit)
    var filled = 0
    while (filled < limit) {
        val read = stream.read(buffer, filled, limit - filled)
        if (read <= 0) break
        filled += read
    }
    return buffer.copyOf(filled)
}

private fun write_png_atomically(bitmap: Bitmap, target: File): Boolean {
    target.parentFile?.mkdirs()
    val temp = File(target.parentFile, "${target.name}.tmp")
    val written = temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    if (written && temp.renameTo(target)) return true
    temp.delete()
    return false
}

private fun u8(bytes: ByteArray, offset: Int): Int = bytes[offset].toInt() and 0xFF

private fun u16_be(bytes: ByteArray, offset: Int): Int = (u8(bytes, offset) shl 8) or u8(bytes, offset + 1)
