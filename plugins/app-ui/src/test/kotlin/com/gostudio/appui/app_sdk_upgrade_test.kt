package com.gostudio.appui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class app_sdk_upgrade_test {

    @Test
    fun `the root element gets the switch when it does not have it`() {
        val updated = keep_clear_of_system_bars(
            """<?xml version="1.0" encoding="utf-8"?>
<!-- 登录页 -->
<LinearLayout orientation="vertical" padding="16dp">
    <Button text="a > b"/>
</LinearLayout>
"""
        )

        assertThat(updated).isEqualTo(
            """<?xml version="1.0" encoding="utf-8"?>
<!-- 登录页 -->
<LinearLayout orientation="vertical" padding="16dp" fitsSystemWindows="true">
    <Button text="a > b"/>
</LinearLayout>
"""
        )
    }

    @Test
    fun `a self closing root is handled and the greater-than sign inside an attribute is not the tag end`() {
        assertThat(keep_clear_of_system_bars("<TextView text='a > b'/>"))
            .isEqualTo("<TextView text='a > b' fitsSystemWindows=\"true\"/>")
        assertThat(keep_clear_of_system_bars("<FrameLayout padding=\"8dp\"></FrameLayout>"))
            .isEqualTo("<FrameLayout padding=\"8dp\" fitsSystemWindows=\"true\"></FrameLayout>")
    }

    @Test
    fun `nothing changes when the switch is already there or there is no element`() {
        assertThat(keep_clear_of_system_bars("""<FrameLayout fitsSystemWindows = "false"></FrameLayout>""")).isNull()
        assertThat(keep_clear_of_system_bars("   ")).isNull()
        assertThat(keep_clear_of_system_bars("<!-- 只有注释 -->")).isNull()
    }
}
