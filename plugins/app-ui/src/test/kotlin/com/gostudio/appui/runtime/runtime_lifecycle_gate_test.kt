package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class runtime_lifecycle_gate_test {

    @Test
    fun `observer events are suppressed until start completes`() {
        val gate = runtime_lifecycle_gate()
        assertThat(gate.should_forward_from_observer()).isFalse()
        gate.mark_started()
        assertThat(gate.should_forward_from_observer()).isTrue()
    }
}
