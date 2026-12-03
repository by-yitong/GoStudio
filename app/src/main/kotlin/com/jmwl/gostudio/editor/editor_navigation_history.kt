package com.jmwl.gostudio.editor

data class editor_navigation_location(val file_path: String, val line: Int, val column: Int)

class editor_navigation_history(private val limit: Int = 50) {

    private val entries = ArrayDeque<editor_navigation_location>()

    val can_go_back: Boolean get() = entries.isNotEmpty()

    fun record(location: editor_navigation_location) {
        if (entries.lastOrNull() == location) return
        entries.addLast(location)
        while (entries.size > limit) entries.removeFirst()
    }

    fun back(): editor_navigation_location? = entries.removeLastOrNull()
}
