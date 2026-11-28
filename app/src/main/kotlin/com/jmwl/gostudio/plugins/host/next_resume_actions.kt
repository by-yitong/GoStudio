package com.jmwl.gostudio.plugins.host

internal object next_resume_actions {

    private val lock = Any()
    private val actions = LinkedHashMap<String, () -> Unit>()

    fun run_on_next_resume(key: String, action: () -> Unit) {
        synchronized(lock) { actions[key] = action }
    }

    fun fire() {
        val pending = synchronized(lock) {
            val snapshot = actions.values.toList()
            actions.clear()
            snapshot
        }
        for (action in pending) action()
    }
}
