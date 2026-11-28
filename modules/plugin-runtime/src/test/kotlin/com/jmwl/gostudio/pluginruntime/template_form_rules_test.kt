package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class template_form_rules_test {

    private val go_template = project_template_def("builtin", "hello", "Hello", "Extension", "", emptyList(), null, emptyList(), emptyMap())
    private val free_name_template = go_template.copy(project_name_field = "appName")

    @Test
    fun `slug 只留英文字母和数字并转小写`() {
        assertThat(template_form_rules.slug("Todo List")).isEqualTo("todolist")
        assertThat(template_form_rules.slug("应用 v2")).isEqualTo("v2")
        assertThat(template_form_rules.slug("my_site")).isEqualTo("my_site")
        assertThat(template_form_rules.slug("_site")).isEqualTo("app_site")
        assertThat(template_form_rules.slug("  ")).matches("app[0-9a-f]{5}")
    }

    @Test
    fun `slug 数字开头时加 app 前缀`() {
        assertThat(template_form_rules.slug("123")).isEqualTo("app123")
        assertThat(template_form_rules.slug("2 Do Things")).isEqualTo("app2dothings")
    }

    @Test
    fun `slug 没有英文字母数字时用 app 加稳定短摘要`() {
        val first = template_form_rules.slug("我的应用")
        val again = template_form_rules.slug("我的应用")
        val other = template_form_rules.slug("记事本")

        assertThat(first).matches("app[0-9a-f]{5}")
        assertThat(again).isEqualTo(first)
        assertThat(other).isNotEqualTo(first)
    }

    @Test
    fun `slug 结果不超过 40 个字符`() {
        assertThat(template_form_rules.slug("a".repeat(80))).hasLength(40)
    }

    @Test
    fun `evaluate 把字段值和 slug 填进规则`() {
        val values = mapOf("appName" to "我的应用", "version" to "2")

        val result = template_form_rules.evaluate("com.gs.{{slug:appName}}-v{{version}}") { values[it] }

        assertThat(result).isEqualTo("com.gs.appec299-v2")
    }

    @Test
    fun `来源字段都还空着时 auto 结果留空，让占位文字显示出来`() {
        assertThat(template_form_rules.evaluate("com.gs.{{slug:appName}}") { "" }).isEmpty()
        assertThat(template_form_rules.evaluate("com.gs.{{slug:appName}}") { null }).isEmpty()
        assertThat(template_form_rules.evaluate("com.gs.{{slug:appName}}") { "  " }).isEmpty()
        assertThat(template_form_rules.evaluate("com.gs.app") { null }).isEqualTo("com.gs.app")
        assertThat(template_form_rules.evaluate("{{a}}{{b}}") { if (it == "b") "x" else "" }).isEqualTo("x")
    }

    @Test
    fun `has_malformed_placeholder 认出没写完整的占位符`() {
        assertThat(template_form_rules.has_malformed_placeholder("com.gs.{{slug:appName}}")).isFalse()
        assertThat(template_form_rules.has_malformed_placeholder("{{a}}/{{slug:b}}")).isFalse()
        assertThat(template_form_rules.has_malformed_placeholder("com.gs.app")).isFalse()
        assertThat(template_form_rules.has_malformed_placeholder("com.gs.{{slug:")).isTrue()
        assertThat(template_form_rules.has_malformed_placeholder("{{ appName }}")).isTrue()
        assertThat(template_form_rules.has_malformed_placeholder("x}}")).isTrue()
    }

    @Test
    fun `references 列出规则里用到的字段`() {
        assertThat(template_form_rules.references("{{slug:a}}/{{b}} {{slug:a}}")).containsExactly("a", "b")
        assertThat(template_form_rules.references("com.gs.app")).isEmpty()
    }

    @Test
    fun `is_safe_relative_path 只放行项目目录内的普通相对路径`() {
        assertThat(template_form_rules.is_safe_relative_path("icon.png")).isTrue()
        assertThat(template_form_rules.is_safe_relative_path("images/icon.png")).isTrue()
        assertThat(template_form_rules.is_safe_relative_path("/icon.png")).isFalse()
        assertThat(template_form_rules.is_safe_relative_path("../icon.png")).isFalse()
        assertThat(template_form_rules.is_safe_relative_path("a/../icon.png")).isFalse()
        assertThat(template_form_rules.is_safe_relative_path("images\\icon.png")).isFalse()
        assertThat(template_form_rules.is_safe_relative_path("")).isFalse()
        assertThat(template_form_rules.is_safe_relative_path(null)).isFalse()
    }

    @Test
    fun `Go 模板的项目名仍按标识符校验`() {
        assertThat(template_form_rules.project_name_error("my_project", go_template)).isNull()
        assertThat(template_form_rules.project_name_error("1abc", go_template)).contains("不能以数字开头")
        assertThat(template_form_rules.project_name_error("我的应用", go_template)).isNotNull()
    }

    @Test
    fun `声明了 projectNameField 的模板按目录名校验`() {
        assertThat(template_form_rules.project_name_error("我的应用", free_name_template)).isNull()
        assertThat(template_form_rules.project_name_error(" Todo List ", free_name_template)).isNull()
        assertThat(template_form_rules.project_name_error("a/b", free_name_template)).isNotNull()
        assertThat(template_form_rules.project_name_error("a\\b", free_name_template)).isNotNull()
        assertThat(template_form_rules.project_name_error("a:b", free_name_template)).isNotNull()
        assertThat(template_form_rules.project_name_error("a\nb", free_name_template)).isNotNull()
        assertThat(template_form_rules.project_name_error(".", free_name_template)).isNotNull()
        assertThat(template_form_rules.project_name_error("..", free_name_template)).isNotNull()
        assertThat(template_form_rules.project_name_error("   ", free_name_template)).isEqualTo("名称不能为空")
        assertThat(template_form_rules.project_name_error("名".repeat(65), free_name_template)).isNotNull()
        assertThat(template_form_rules.project_name_error("名".repeat(64), free_name_template)).isNull()
    }
}
