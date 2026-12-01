package com.gostudio.appui.runtime

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun little_endian(bytes: ByteArray): ByteBuffer =
    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

internal fun permission_entries(manifest: ByteArray): List<Pair<String, Int?>> {
    val strings = pool_strings(manifest)
    val buffer = little_endian(manifest)
    fun u16(pos: Int) = buffer.getShort(pos).toInt() and 0xFFFF
    fun u32(pos: Int) = buffer.getInt(pos)
    val entries = mutableListOf<Pair<String, Int?>>()
    var pos = 8 + u32(12)
    while (pos < manifest.size) {
        val type = u16(pos)
        val header_size = u16(pos + 2)
        val size = u32(pos + 4)
        val name = if (type == 0x0102) strings.getOrNull(u32(pos + header_size + 4)) else null
        if (name == "uses-permission") {
            val attribute_start = u16(pos + header_size + 8)
            val attribute_size = u16(pos + header_size + 10)
            val attribute_count = u16(pos + header_size + 12)
            val first = pos + header_size + attribute_start
            val second = first + attribute_size
            val max_sdk = if (attribute_count > 1 && (manifest[second + 15].toInt() and 0xFF) == 0x10) u32(second + 16) else null
            entries += strings[u32(first + 16)] to max_sdk
        }
        pos += size
    }
    return entries
}

internal fun managed_permissions(manifest: ByteArray): List<Pair<String, Int?>> =
    permission_entries(manifest).filter { it.first.startsWith("android.permission.") }

internal fun pool_strings(manifest: ByteArray): List<String> {
    val buffer = little_endian(manifest)
    buffer.position(8)
    buffer.short
    buffer.short
    buffer.int
    val string_count = buffer.int
    buffer.int
    val flags = buffer.int
    val strings_start = buffer.int
    buffer.int
    val is_utf8 = (flags and (1 shl 8)) != 0
    val offsets = IntArray(string_count) { buffer.int }

    val strings = mutableListOf<String>()
    for (offset in offsets) {
        var p = 8 + strings_start + offset
        val text: String = if (is_utf8) {
            val u16len = read_len8(manifest, p).also { p += it.second }.first
            val u8len = read_len8(manifest, p).also { p += it.second }.first
            String(manifest, p, u8len, Charsets.UTF_8)
        } else {
            val len = read_len16(manifest, p).also { p += it.second }.first
            String(manifest, p, len * 2, Charsets.UTF_16LE)
        }
        strings.add(text)
    }
    return strings
}

private fun read_len8(data: ByteArray, pos: Int): Pair<Int, Int> {
    val first = data[pos].toInt() and 0xFF
    return if (first and 0x80 != 0) {
        ((first and 0x7F) shl 8) or (data[pos + 1].toInt() and 0xFF) to 2
    } else first to 1
}

private fun read_len16(data: ByteArray, pos: Int): Pair<Int, Int> {
    val first = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
    return if (first and 0x8000 != 0) {
        ((first and 0x7FFF) shl 16) or (
            (data[pos + 2].toInt() and 0xFF) or ((data[pos + 3].toInt() and 0xFF) shl 8)
            ) to 4
    } else first to 2
}
