package com.gostudio.appui.runtime

import java.util.concurrent.atomic.AtomicBoolean

internal class runtime_lifecycle_gate {

    private val started = AtomicBoolean(false)

    fun mark_started() {
        started.set(true)
    }

    fun should_forward_from_observer(): Boolean = started.get()
}
