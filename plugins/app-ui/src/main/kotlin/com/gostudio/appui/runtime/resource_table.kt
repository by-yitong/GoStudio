package com.gostudio.appui.runtime

import java.io.File
import java.util.zip.ZipFile

private const val chunk_string_pool = 0x0001
private const val chunk_table = 0x0002
private const val chunk_package = 0x0200
private const val chunk_type = 0x0201
private const val type_flag_sparse = 0x01
private const val type_flag_offset16 = 0x02
private const val entry_flag_complex = 0x01
private const val value_type_string = 0x03
private const val utf8_flag = 0x100L
private const val no_index = 0xFFFFFFFFL
private const val max_entries = 1_000_000

internal object resource_table {

    /** 从 resources.arsc 二进制解析启动图标(mipmap/drawable 下 ic_launcher 与 ic_launcher_round)的 res 文件路径集合。 */
    fun launcher_icon_paths(arsc: ByteArray): Set<String> =
        file_paths_of(arsc, "mipmap", "ic_launcher") +
            file_paths_of(arsc, "mipmap", "ic_launcher_round") +
            file_paths_of(arsc, "drawable", "ic_launcher") +
            file_paths_of(arsc, "drawable", "ic_launcher_round")

    /** 按类型名 + 资源名查 arsc 里对应的 res 文件路径;格式不符或解析异常时返回空集。 */
    fun file_paths_of(arsc: ByteArray, type_name: String, key_name: String): Set<String> =
        runCatching { resource_table_reader(arsc).file_paths(type_name, key_name) }.getOrDefault(emptySet())

    /** 定位 APK 内的启动图标条目名:优先按 resources.arsc 解析,拿不到再按旧版 mipmap 路径约定兜底匹配。 */
    fun launcher_icon_entries(apk: File): Set<String> {
        val arsc = ZipFile(apk).use { zip ->
            zip.getEntry("resources.arsc")?.let { zip.getInputStream(it).readBytes() }
        }
        val from_table = arsc?.let { launcher_icon_paths(it) }.orEmpty()
        if (from_table.isNotEmpty()) return from_table
        return ZipFile(apk).use { zip ->
            zip.entries().asSequence().map { it.name }.filter(::legacy_launcher_icon_name).toSet()
        }
    }

    /** 旧版模板的图标路径约定:res/mipmap-* 下的 ic_launcher(.round).png。 */
    private fun legacy_launcher_icon_name(name: String): Boolean =
        name.startsWith("res/mipmap-") &&
            (name.endsWith("/ic_launcher.png") || name.endsWith("/ic_launcher_round.png"))
}

private class resource_table_reader(private val data: ByteArray) {

    /** 解析入口:校验表块头后读全局字符串池,遍历各 package 块汇总匹配的路径。 */
    fun file_paths(type_name: String, key_name: String): Set<String> {
        if (u16(0) != chunk_table) return emptySet()
        val table_header = u16(2)
        val global_strings = string_pool(table_header)
        val paths = mutableSetOf<String>()
        var offset = table_header
        val end = minOf(u32(4).toInt(), data.size)
        while (offset + 8 <= end) {
            val chunk_size = u32(offset + 4).toInt()
            if (chunk_size < 8) break
            if (u16(offset) == chunk_package) {
                paths += package_paths(offset, global_strings, type_name, key_name)
            }
            offset += chunk_size
        }
        return paths
    }

    /** 遍历单个 package 块内的 type 块:类型名匹配 [type_name] 时收集该类型下 key 匹配的路径。 */
    private fun package_paths(
        start: Int,
        global_strings: List<String>,
        type_name: String,
        key_name: String
    ): Set<String> {
        val header_size = u16(start + 2)
        val type_names = string_pool(start + u32(start + 268).toInt())
        val key_names = string_pool(start + u32(start + 276).toInt())
        val type_id_offset = if (header_size >= 288) u32(start + 284).toInt() else 0
        val paths = mutableSetOf<String>()
        var offset = start + header_size
        val end = minOf(start + u32(start + 4).toInt(), data.size)
        while (offset + 8 <= end) {
            val chunk_size = u32(offset + 4).toInt()
            if (chunk_size < 8) break
            if (u16(offset) == chunk_type) {
                val type_index = u8(offset + 8) + type_id_offset - 1
                if (type_index in type_names.indices && type_names[type_index] == type_name) {
                    paths += type_paths(offset, u16(offset + 2), key_name, key_names, global_strings)
                }
            }
            offset += chunk_size
        }
        return paths
    }

    /** 解析单个 type 块的条目数组(支持 16/32 位偏移),筛出 key 匹配且值为字符串的条目,返回其字符串值即 res 路径。 */
    private fun type_paths(
        start: Int,
        header_size: Int,
        key_name: String,
        key_names: List<String>,
        global_strings: List<String>
    ): Set<String> {
        val flags = u8(start + 9)
        if (flags and type_flag_sparse != 0) return emptySet()
        val entry_count = u32(start + 12).toInt()
        if (entry_count <= 0 || entry_count > max_entries) return emptySet()
        val entries_start = u32(start + 16).toInt()
        val offsets_start = start + header_size
        val paths = mutableSetOf<String>()
        for (index in 0 until entry_count) {
            val entry_offset = if (flags and type_flag_offset16 != 0) {
                val raw = u16(offsets_start + index * 2)
                if (raw == 0xFFFF) continue
                raw.toLong() * 4
            } else {
                u32(offsets_start + index * 4)
            }
            if (entry_offset == no_index) continue
            val entry = start + entries_start + entry_offset.toInt()
            if (u16(entry + 2) and entry_flag_complex != 0) continue
            val key_index = u32(entry + 4).toInt()
            if (key_index !in key_names.indices || key_names[key_index] != key_name) continue
            if (u8(entry + 11) != value_type_string) continue
            val string_index = u32(entry + 12).toInt()
            if (string_index in global_strings.indices) paths += global_strings[string_index]
        }
        return paths
    }

    /** 解析字符串池块,按池头标志区分 UTF-8 与 UTF-16LE 两种编码,逐条读出。 */
    private fun string_pool(start: Int): List<String> {
        if (u16(start) != chunk_string_pool) return emptyList()
        val header_size = u16(start + 2)
        val count = u32(start + 8).toInt()
        val utf8 = u32(start + 16) and utf8_flag != 0L
        val strings_start = u32(start + 20).toInt()
        val offsets_start = start + header_size
        return List(count) { index ->
            val string_start = start + strings_start + u32(offsets_start + index * 4).toInt()
            read_string(string_start, utf8)
        }
    }

    /** 从偏移处读单个字符串:UTF-8 走变长长度头,UTF-16LE 支持 32 位扩展长度。 */
    private fun read_string(start: Int, utf8: Boolean): String {
        var position = start
        if (utf8) {
            val char_length = utf8_length(position)
            position += char_length.second
            val byte_length = utf8_length(position)
            position += byte_length.second
            return String(data, position, byte_length.first, Charsets.UTF_8)
        }
        var length = u16(position)
        position += 2
        if (length and 0x8000 != 0) {
            length = ((length and 0x7fff) shl 16) or u16(position)
            position += 2
        }
        val bytes = ByteArray(length * 2)
        for (index in bytes.indices) bytes[index] = data[position + index]
        return String(bytes, Charsets.UTF_16LE)
    }

    /** 读 UTF-8 变长长度字段,返回 (长度值, 该字段自身占的字节数)。 */
    private fun utf8_length(position: Int): Pair<Int, Int> {
        val first = u8(position)
        return if (first and 0x80 != 0) {
            (((first and 0x7f) shl 8) or u8(position + 1)) to 2
        } else {
            first to 1
        }
    }

    /** 读无符号单字节。 */
    private fun u8(offset: Int): Int = data[offset].toInt() and 0xFF

    /** 小端读无符号 16 位。 */
    private fun u16(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8)

    /** 小端读无符号 32 位。 */
    private fun u32(offset: Int): Long =
        (u16(offset).toLong() or (u16(offset + 2).toLong() shl 16)) and 0xFFFFFFFFL
}
