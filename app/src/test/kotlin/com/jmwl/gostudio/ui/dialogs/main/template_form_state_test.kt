package com.jmwl.gostudio.ui.dialogs.main

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.form_field_def
import org.junit.Test

class template_form_state_test {

    private val auto_package = form_field_def(
        id = "packageName", title = "包名", type = "text", default = null, placeholder = null,
        required = true, pattern = null, options = emptyList(), auto = "com.gs.{{slug:appName}}"
    )
    private val plain = form_field_def(
        id = "appName", title = "应用名称", type = "text", default = null, placeholder = null,
        required = true, pattern = null, options = emptyList()
    )

    @Test
    fun `带 auto 的字段在用户改过之前跟着来源字段变`() {
        val values = mapOf("appName" to "Todo List")

        val state = form_field_state(auto_package, edited = false, stored = "com.gs.old", default = "") { values[it] }

        assertThat(state).isEqualTo("com.gs.todolist")
    }

    @Test
    fun `带 auto 的字段被用户改过之后保持用户填的值`() {
        val state = form_field_state(auto_package, edited = true, stored = "com.example.mine", default = "") { "Todo List" }

        assertThat(state).isEqualTo("com.example.mine")
    }

    @Test
    fun `来源字段还空着时带 auto 的字段也先空着`() {
        assertThat(form_field_state(auto_package, edited = false, stored = null, default = "") { "" }).isEmpty()
    }

    @Test
    fun `没有 auto 的字段按填写的值、默认值、空串依次取`() {
        assertThat(form_field_state(plain, edited = false, stored = "我的应用", default = "") { null })
            .isEqualTo("我的应用")
        assertThat(form_field_state(plain, edited = true, stored = null, default = "默认名") { null })
            .isEqualTo("默认名")
        assertThat(form_field_state(plain, edited = false, stored = null, default = "") { null }).isEmpty()
    }

    @Test
    fun `应用名称是中文时包名用 app 加稳定短摘要`() {
        val first = form_field_state(auto_package, edited = false, stored = null, default = "") { "我的应用" }
        val again = form_field_state(auto_package, edited = false, stored = null, default = "") { "我的应用" }

        assertThat(first).matches("com\\.gs\\.app[0-9a-f]{5}")
        assertThat(again).isEqualTo(first)
    }
}
