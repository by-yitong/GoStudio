package com.jmwl.gostudio.activity

import androidx.lifecycle.Lifecycle
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class project_creation_notice_test {

    @Test
    fun `后台状态下创建结果延后提示`() {
        assertThat(creation_notice_deferred(Lifecycle.State.DESTROYED)).isTrue()
        assertThat(creation_notice_deferred(Lifecycle.State.CREATED)).isTrue()
    }

    @Test
    fun `前台状态下创建结果立即提示`() {
        assertThat(creation_notice_deferred(Lifecycle.State.STARTED)).isFalse()
        assertThat(creation_notice_deferred(Lifecycle.State.RESUMED)).isFalse()
    }
}
