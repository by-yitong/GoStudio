package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class runtime_web_view_test {

    @Test
    fun `intent 链接带浏览器回退地址时取回退地址`() {
        val url = "intent://example.com/page?a=1#Intent;scheme=https;package=com.android.chrome;" +
            "S.browser_fallback_url=https%3A%2F%2Fexample.com%2Fpage%3Fa%3D1;end"
        assertThat(browser_fallback_url(url)).isEqualTo("https://example.com/page?a=1")
    }

    @Test
    fun `回退地址里的中文和加号原样还原`() {
        val url = "intent://x#Intent;S.browser_fallback_url=https%3A%2F%2Fexample.com%2F%E6%90%9C%E7%B4%A2+q;end"
        assertThat(browser_fallback_url(url)).isEqualTo("https://example.com/搜索+q")
    }

    @Test
    fun `没有回退地址或回退地址不是网页时不跳，百分号写坏了按原样留着`() {
        assertThat(browser_fallback_url("intent://x#Intent;scheme=https;end")).isNull()
        assertThat(browser_fallback_url("intent://x#Intent;S.browser_fallback_url=market%3A%2F%2Fdetails;end")).isNull()
        assertThat(browser_fallback_url("intent://x#Intent;S.browser_fallback_url=https%3A%2F%2Fex%ZZ;end"))
            .isEqualTo("https://ex%ZZ")
    }

    @Test
    fun `网页地址留在组件里，其余协议不交给系统`() {
        assertThat(stays_in_web_view("https")).isTrue()
        assertThat(stays_in_web_view("HTTPS")).isTrue()
        assertThat(stays_in_web_view("about")).isTrue()
        assertThat(stays_in_web_view(null)).isTrue()
        assertThat(stays_in_web_view("intent")).isFalse()
        assertThat(stays_in_web_view("market")).isFalse()
        assertThat(stays_in_web_view("weixin")).isFalse()
    }
}
