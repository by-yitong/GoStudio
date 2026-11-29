package com.jmwl.gostudio.plugins.host

internal object next_resume_actions {

    private val lock = Any()
    private val actions = LinkedHashMap<String, () -> Unit>()

    /** 记一个等回到前台再执行的动作,同 key 后写覆盖先写;由 Activity 恢复回调统一触发。 */
    fun run_on_next_resume(key: String, action: () -> Unit) {
        synchronized(lock) { actions[key] = action }
    }

    /** 依次执行并清空当前挂起的全部动作。 */
    fun fire() {
        val pending = synchronized(lock) {
            val snapshot = actions.values.toList()
            actions.clear()
            snapshot
        }
        for (action in pending) action()
    }
}
