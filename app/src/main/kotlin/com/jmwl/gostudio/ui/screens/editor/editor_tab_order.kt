package com.jmwl.gostudio.ui.screens.editor

internal class tab_drag(val order: List<String>, val offset: Float)

internal fun tab_drag_shift(order: List<String>, widths: List<Int>, moving: String, offset: Float, spacing: Int): tab_drag {
    val current = order.toMutableList()
    val current_widths = widths.toMutableList()
    var current_offset = offset
    while (true) {
        val index = current.indexOf(moving)
        if (index < 0) break
        val width = current_widths[index]
        val center = current_offset + width / 2f
        val left_width = current_widths.getOrNull(index - 1) ?: 0
        val right_width = current_widths.getOrNull(index + 1) ?: 0
        when {
            index > 0 && center < -spacing - left_width / 2f -> {
                swap_at(current, index, index - 1)
                swap_at(current_widths, index, index - 1)
                current_offset += left_width + spacing
            }
            index < current.lastIndex && center > width + spacing + right_width / 2f -> {
                swap_at(current, index, index + 1)
                swap_at(current_widths, index, index + 1)
                current_offset -= right_width + spacing
            }
            else -> break
        }
    }
    return tab_drag(current.toList(), current_offset)
}

private fun <T> swap_at(list: MutableList<T>, first: Int, second: Int) {
    val value = list[first]
    list[first] = list[second]
    list[second] = value
}

internal fun tab_slot_x(order: List<String>, widths: Map<String, Int>, path: String, spacing: Int, start: Int): Float =
    (order.takeWhile { it != path }.sumOf { (widths[it] ?: 0) + spacing } + start).toFloat()

internal fun <T> order_tabs_like(tabs: List<T>, file_paths: List<String>, path_of: (T) -> String): List<T>? {
    val wanted = file_paths.filter { path -> tabs.any { path_of(it) == path } }.distinct()
    if (wanted.size != tabs.size) return null
    val by_path = tabs.associateBy(path_of)
    val reordered = wanted.mapNotNull { by_path[it] }
    return if (reordered == tabs) null else reordered
}
