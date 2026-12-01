package com.gostudio.appui.runtime

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object binary_manifest_editor {

    private const val CHUNK_HEADER_SIZE = 8
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103
    private const val TYPE_INT_DEC = 0x10
    private const val MANAGED_PERMISSION_PREFIX = "android.permission."
    private const val UTF8_FLAG = 1 shl 8
    private const val SORTED_FLAG = 1 shl 1

    data class manifest_permission(val name: String, val max_sdk: Int? = null)

    private class string_pool(
        val strings: MutableList<String>,
        val encoded: MutableList<ByteArray>,
        val style_count: Int,
        val flags: Int,
        val styles: ByteArray,
        val has_styles: Boolean
    ) {
        val is_utf8: Boolean get() = (flags and UTF8_FLAG) != 0

        fun index_of(text: String): Int {
            val existing = strings.indexOf(text)
            if (existing >= 0) return existing
            strings += text
            encoded += encode_string(text, is_utf8)
            return encoded.lastIndex
        }
    }

    fun replace_strings(
        manifest_bytes: ByteArray,
        replacements: Map<String, String>,
        prefix_replacements: Map<String, String> = emptyMap(),
        protected_strings: Set<String> = emptySet()
    ): ByteArray {
        if (replacements.isEmpty() && prefix_replacements.isEmpty()) return manifest_bytes
        val (pool, rest_start) = read_pool(manifest_bytes)

        var changed = false
        for (i in pool.strings.indices) {
            val exact = replacements[pool.strings[i]]
            val next = exact ?: prefix_swap(pool.strings[i], prefix_replacements, protected_strings)
            if (next != null && next != pool.strings[i]) {
                pool.encoded[i] = encode_string(next, pool.is_utf8)
                pool.strings[i] = next
                changed = true
            }
        }
        if (!changed) return manifest_bytes
        return assemble(manifest_bytes, pool, manifest_bytes.copyOfRange(rest_start, manifest_bytes.size))
    }

    fun set_permissions(
        manifest_bytes: ByteArray,
        permissions: List<manifest_permission>
    ): ByteArray {
        permissions.forEach { check(permission_name.matches(it.name)) { "权限名不合法: ${it.name}" } }
        val (pool, rest_start) = read_pool(manifest_bytes)

        val kept = mutableListOf<IntRange>()
        var simple_template: ByteArray? = null
        var capped_template: ByteArray? = null
        var insert_at = rest_start
        var pos = rest_start
        while (pos + CHUNK_HEADER_SIZE <= manifest_bytes.size) {
            val type = read_u16(manifest_bytes, pos)
            val header_size = read_u16(manifest_bytes, pos + 2)
            val size = read_u32(manifest_bytes, pos + 4)
            check(size >= CHUNK_HEADER_SIZE && pos + size <= manifest_bytes.size) { "AXML chunk 越界: $pos" }
            val name = if (type == RES_XML_START_ELEMENT_TYPE) {
                pool.strings.getOrNull(read_u32(manifest_bytes, pos + header_size + 4))
            } else null
            if (name == "manifest" && insert_at == rest_start) insert_at = pos + size
            if (name == "uses-permission" && is_managed_permission(manifest_bytes, pos, header_size, pool)) {
                val end = pos + size
                check(read_u16(manifest_bytes, end) == RES_XML_END_ELEMENT_TYPE) { "uses-permission 后面不是结束标签" }
                val pair_end = end + read_u32(manifest_bytes, end + 4)
                val pair = manifest_bytes.copyOfRange(pos, pair_end)
                val attribute_count = read_u16(manifest_bytes, pos + header_size + 12)
                if (attribute_count <= 1) simple_template = pair else capped_template = pair
                insert_at = pair_end
                pos = pair_end
                continue
            }
            kept += pos until (pos + size)
            pos += size
        }

        val added = ByteArrayOutputStream()
        permissions.distinct().forEach { permission ->
            val index = pool.index_of(permission.name)
            val template = (if (permission.max_sdk == null) simple_template else capped_template)
                ?: error("清单里没有可复用的 uses-permission 标签")
            val pair = template.copyOf()
            val ext = read_u16(pair, 2)
            val first = ext + read_u16(pair, ext + 8)
            val attribute_size = read_u16(pair, ext + 10)
            write_u32(pair, first + 8, index)
            write_u32(pair, first + 16, index)
            permission.max_sdk?.let { max_sdk ->
                val second = first + attribute_size
                check((pair[second + 15].toInt() and 0xFF) == TYPE_INT_DEC) { "uses-permission 的 maxSdkVersion 不是整数" }
                write_u32(pair, second + 16, max_sdk)
            }
            added.write(pair)
        }

        val rest = ByteArrayOutputStream()
        var inserted = false
        for (range in kept) {
            if (!inserted && range.first >= insert_at) {
                added.writeTo(rest)
                inserted = true
            }
            rest.write(manifest_bytes, range.first, range.last + 1 - range.first)
        }
        if (!inserted) added.writeTo(rest)
        return assemble(manifest_bytes, pool, rest.toByteArray())
    }

    private val permission_name = Regex("^[A-Za-z0-9_.]+\$")

    private fun is_managed_permission(
        manifest_bytes: ByteArray,
        pos: Int,
        header_size: Int,
        pool: string_pool
    ): Boolean {
        val first = pos + header_size + read_u16(manifest_bytes, pos + header_size + 8)
        val declared = pool.strings.getOrNull(read_u32(manifest_bytes, first + 16))
        return declared != null && declared.startsWith(MANAGED_PERMISSION_PREFIX)
    }

    private fun read_pool(manifest_bytes: ByteArray): Pair<string_pool, Int> {
        val buffer = ByteBuffer.wrap(manifest_bytes).order(ByteOrder.LITTLE_ENDIAN)

        val file_type = buffer.short.toInt() and 0xFFFF
        buffer.short
        val file_size = buffer.int
        check(file_type == 0x0003) { "不是二进制 AndroidManifest.xml" }
        check(file_size == manifest_bytes.size) { "AndroidManifest.xml 文件长度字段与实际不符" }

        val pool_type = buffer.short.toInt() and 0xFFFF
        val pool_header_size = buffer.short.toInt() and 0xFFFF
        val pool_size = buffer.int
        check(pool_type == RES_STRING_POOL_TYPE) { "AXML 第一个 chunk 不是字符串池" }
        check(pool_header_size == 28) { "字符串池 headerSize 不是 28" }

        val string_count = buffer.int
        val style_count = buffer.int
        val flags = buffer.int
        val strings_start = buffer.int
        val styles_start = buffer.int
        val is_utf8 = (flags and UTF8_FLAG) != 0

        val offsets = IntArray(string_count)
        for (i in 0 until string_count) offsets[i] = buffer.int

        val strings_abs = CHUNK_HEADER_SIZE + strings_start
        val styles_abs = if (styles_start != 0) CHUNK_HEADER_SIZE + styles_start else CHUNK_HEADER_SIZE + pool_size
        val data = manifest_bytes.copyOfRange(strings_abs, styles_abs)

        val strings = mutableListOf<String>()
        val encoded = mutableListOf<ByteArray>()
        for (i in 0 until string_count) {
            val start = offsets[i]
            check(start in 0 until data.size) { "字符串偏移越界: $start" }
            val (text, len, _) = read_string(data, start, is_utf8)
            check(start + len <= data.size) { "字符串条目越界: ${start + len} > ${data.size}" }
            strings.add(text)
            encoded.add(data.copyOfRange(start, start + len))
        }

        val styles = if (styles_start != 0) {
            val padded = ByteArrayOutputStream()
            padded.write(manifest_bytes.copyOfRange(styles_abs, CHUNK_HEADER_SIZE + pool_size))
            while (padded.size() % 4 != 0) padded.write(0)
            padded.toByteArray()
        } else ByteArray(0)
        val pool = string_pool(strings, encoded, style_count, flags, styles, styles_start != 0)
        return pool to (CHUNK_HEADER_SIZE + pool_size)
    }

    private fun assemble(manifest_bytes: ByteArray, pool: string_pool, rest: ByteArray): ByteArray {
        val buffer = ByteBuffer.wrap(manifest_bytes).order(ByteOrder.LITTLE_ENDIAN)
        val file_type = buffer.short.toInt() and 0xFFFF
        val file_header_size = buffer.short.toInt() and 0xFFFF

        val new_data = ByteArrayOutputStream()
        val new_offsets = IntArray(pool.encoded.size)
        for (i in pool.encoded.indices) {
            new_offsets[i] = new_data.size()
            new_data.write(pool.encoded[i])
        }
        while (new_data.size() % 4 != 0) new_data.write(0)

        val new_strings_start = 28 + pool.encoded.size * 4
        val new_styles_start = new_strings_start + new_data.size()
        val new_pool_size = new_styles_start + pool.styles.size
        val new_file_size = CHUNK_HEADER_SIZE + new_pool_size + rest.size

        val out = ByteArrayOutputStream()
        fun write_short(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        fun write_int(v: Int) {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF); out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF)
        }
        write_short(file_type)
        write_short(file_header_size)
        write_int(new_file_size)
        write_short(RES_STRING_POOL_TYPE); write_short(28)
        write_int(new_pool_size)
        write_int(pool.encoded.size)
        write_int(pool.style_count)
        write_int(pool.flags and SORTED_FLAG.inv())
        write_int(new_strings_start)
        write_int(if (pool.has_styles) new_styles_start else 0)
        for (offset in new_offsets) write_int(offset)
        new_data.writeTo(out)
        out.write(pool.styles)
        out.write(rest)
        return out.toByteArray()
    }

    private fun prefix_swap(
        text: String,
        prefix_replacements: Map<String, String>,
        protected_strings: Set<String>
    ): String? {
        if (prefix_replacements.isEmpty() || text in protected_strings) return null
        for ((old, new) in prefix_replacements) {
            if (text.startsWith(old)) return new + text.removePrefix(old)
        }
        return null
    }

    fun set_version_code(manifest_bytes: ByteArray, version_code: Int): ByteArray {
        check(version_code in 1..2_000_000_000) { "versionCode 超出范围: $version_code" }
        val out = manifest_bytes.copyOf()
        val buffer = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        val pool = parse_string_pool(buffer) ?: return manifest_bytes

        var pos = CHUNK_HEADER_SIZE
        while (pos + CHUNK_HEADER_SIZE <= out.size) {
            val type = read_u16(out, pos)
            val header_size = read_u16(out, pos + 2)
            val size = read_u32(out, pos + 4)
            if (size <= 0 || pos + size > out.size) break
            if (type == RES_XML_START_ELEMENT_TYPE) {
                val ext = pos + header_size
                val element_name = pool.getOrNull(read_u32(out, ext + 4).toInt()) ?: ""
                if (element_name == "manifest") {
                    patch_version_code_attribute(out, ext, pool, version_code)
                    return out
                }
            }
            pos += size
        }
        return manifest_bytes
    }

    private fun patch_version_code_attribute(out: ByteArray, ext: Int, pool: List<String>, version_code: Int) {
        val attribute_start = read_u16(out, ext + 8)
        val attribute_size = read_u16(out, ext + 10)
        val attribute_count = read_u16(out, ext + 12)
        val attr_base = ext + attribute_start
        for (i in 0 until attribute_count) {
            val attr = attr_base + i * attribute_size
            val name = pool.getOrNull(read_u32(out, attr + 4).toInt()) ?: continue
            if (name != "versionCode") continue
            if ((out[attr + 15].toInt() and 0xFF) == 0x10) {
                write_u32(out, attr + 16, version_code)
            }
        }
    }

    private fun parse_string_pool(buffer: ByteBuffer): List<String>? {
        buffer.position(0)
        val file_type = buffer.short.toInt() and 0xFFFF
        check(file_type == 0x0003) { "不是二进制 AndroidManifest.xml" }
        buffer.short
        buffer.int

        val pool_type = buffer.short.toInt() and 0xFFFF
        val pool_header_size = buffer.short.toInt() and 0xFFFF
        val pool_size = buffer.int
        check(pool_type == RES_STRING_POOL_TYPE) { "AXML 第一个 chunk 不是字符串池" }
        check(pool_header_size == 28) { "字符串池 headerSize 不是 28" }

        val string_count = buffer.int
        val style_count = buffer.int
        val flags = buffer.int
        val strings_start = buffer.int
        buffer.int

        val is_utf8 = (flags and UTF8_FLAG) != 0
        val offsets = IntArray(string_count)
        for (i in 0 until string_count) offsets[i] = buffer.int

        val strings_abs = CHUNK_HEADER_SIZE + strings_start
        val data = ByteArray(pool_size - strings_start)
        System.arraycopy(buffer.array(), strings_abs, data, 0, data.size)

        val strings = mutableListOf<String>()
        for (i in 0 until string_count) {
            val (text, _, _) = read_string(data, offsets[i], is_utf8)
            strings.add(text)
        }
        return strings
    }

    private fun read_u16(data: ByteArray, pos: Int): Int =
        (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)

    private fun read_u32(data: ByteArray, pos: Int): Int =
        (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8) or
            ((data[pos + 2].toInt() and 0xFF) shl 16) or ((data[pos + 3].toInt() and 0xFF) shl 24)

    private fun write_u32(data: ByteArray, pos: Int, value: Int) {
        data[pos] = (value and 0xFF).toByte()
        data[pos + 1] = ((value shr 8) and 0xFF).toByte()
        data[pos + 2] = ((value shr 16) and 0xFF).toByte()
        data[pos + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun read_string(data: ByteArray, pos: Int, utf8: Boolean): Triple<String, Int, Unit> {
        var p = pos
        val text: String
        if (utf8) {
            val (u16len, s1) = read_len8(data, p); p += s1
            val (u8len, s2) = read_len8(data, p); p += s2
            text = String(data, p, u8len, Charsets.UTF_8)
            p += u8len + 1
        } else {
            val (len, s1) = read_len16(data, p); p += s1
            val byte_len = len * 2
            text = String(data, p, byte_len, Charsets.UTF_16LE)
            p += byte_len + 2
        }
        return Triple(text, p - pos, Unit)
    }

    private fun read_len8(data: ByteArray, pos: Int): Pair<Int, Int> {
        val first = data[pos].toInt() and 0xFF
        return if (first and 0x80 != 0) {
            ((first and 0x7F) shl 8) or (data[pos + 1].toInt() and 0xFF) to 2
        } else first to 1
    }

    private fun read_len16(data: ByteArray, pos: Int): Pair<Int, Int> {
        val first = ((data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8))
        return if (first and 0x8000 != 0) {
            ((first and 0x7FFF) shl 16) or (
                (data[pos + 2].toInt() and 0xFF) or ((data[pos + 3].toInt() and 0xFF) shl 8)
            ) to 4
        } else first to 2
    }

    private fun encode_string(text: String, utf8: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        if (utf8) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            write_len8(out, text.length)
            write_len8(out, bytes.size)
            out.write(bytes)
            out.write(0)
        } else {
            write_len16(out, text.length)
            out.write(text.toByteArray(Charsets.UTF_16LE))
            out.write(0); out.write(0)
        }
        return out.toByteArray()
    }

    private fun write_len8(out: ByteArrayOutputStream, v: Int) {
        if (v > 0x7F) { out.write(((v shr 8) or 0x80)); out.write(v and 0xFF) }
        else out.write(v)
    }

    private fun write_len16(out: ByteArrayOutputStream, v: Int) {
        if (v > 0x7FFF) {
            out.write(((v shr 16) and 0x7F) or 0x80)
            out.write(((v shr 16) shr 8) or 0x80)
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
        } else {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
        }
    }
}
