package com.jmwl.gostudio.plugins.host

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object editor_build_state {

    private val _building = MutableStateFlow(false)
    val building: StateFlow<Boolean> = _building

    fun begin() {
        _building.value = true
    }

    fun end() {
        _building.value = false
    }
}
