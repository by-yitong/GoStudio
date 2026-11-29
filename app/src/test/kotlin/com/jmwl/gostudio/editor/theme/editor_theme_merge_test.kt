package com.jmwl.gostudio.editor.theme

import com.google.common.truth.Truth.assertThat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File

/**
 * 编辑器主题补默认规则回归：用户主题文件是首次启动时从默认主题拷贝的副本，
 * 之后默认主题新增的语法规则（如 XML 标签名）必须补进已有安装的主题，
 * 同时不能动用户自己改过的颜色。
 */
class editor_theme_merge_test {

    private fun rule(name: String, scope: String, foreground: String) = JSONObject()
        .put("name", name)
        .put("scope", JSONArray(listOf(scope)))
        .put("settings", JSONObject().put("foreground", foreground))

    private fun theme_of(vararg rules: JSONObject) = JSONObject().put("tokenColors", JSONArray(rules.toList()))

    private fun names(theme: JSONObject): List<String> {
        val tokens = theme.getJSONArray("tokenColors")
        return (0 until tokens.length()).map { tokens.getJSONObject(it).optString("name") }
    }

    private fun foreground_of(theme: JSONObject, name: String): String? {
        val tokens = theme.getJSONArray("tokenColors")
        for (index in 0 until tokens.length()) {
            val rule = tokens.getJSONObject(index)
            if (rule.optString("name") == name) return rule.getJSONObject("settings").optString("foreground")
        }
        return null
    }

    @Test
    fun `appends default rules missing from the user theme`() {
        val user = theme_of(rule("关键字", "keyword", "#FF0000"))
        val defaults = theme_of(rule("关键字", "keyword", "#FF8F73"), rule("XML 标签名", "entity.name.tag", "#82AAFF"))

        assertThat(merge_missing_default_token_colors(user, defaults)).isTrue()

        assertThat(names(user)).containsExactly("关键字", "XML 标签名").inOrder()
        assertThat(foreground_of(user, "XML 标签名")).isEqualTo("#82AAFF")
    }

    @Test
    fun `keeps the user colors of rules that already exist`() {
        val user = theme_of(rule("关键字", "keyword", "#FF0000"), rule("XML 标签名", "entity.name.tag", "#ABCDEF"))
        val defaults = theme_of(rule("关键字", "keyword", "#FF8F73"), rule("XML 标签名", "entity.name.tag", "#82AAFF"))

        assertThat(merge_missing_default_token_colors(user, defaults)).isFalse()

        assertThat(foreground_of(user, "关键字")).isEqualTo("#FF0000")
        assertThat(foreground_of(user, "XML 标签名")).isEqualTo("#ABCDEF")
    }

    @Test
    fun `merging twice changes nothing`() {
        val defaults = theme_of(rule("关键字", "keyword", "#FF8F73"), rule("XML 标签名", "entity.name.tag", "#82AAFF"))
        val user = theme_of(rule("关键字", "keyword", "#FF0000"))

        merge_missing_default_token_colors(user, defaults)
        val once = user.toString()

        assertThat(merge_missing_default_token_colors(user, defaults)).isFalse()
        assertThat(user.toString()).isEqualTo(once)
    }

    @Test
    fun `theme without token colors is left alone`() {
        val defaults = theme_of(rule("关键字", "keyword", "#FF8F73"))

        assertThat(merge_missing_default_token_colors(JSONObject(), defaults)).isFalse()
        assertThat(merge_missing_default_token_colors(JSONObject(), JSONObject())).isFalse()
    }

    @Test
    fun `shipped default themes have uniquely named rules including the xml tag rule`() {
        for (file_name in listOf("gostudio.json", "gostudio_light.json")) {
            val names = names(JSONObject(File("src/main/assets/textmate/themes/$file_name").readText()))

            // 规则靠 name 与用户主题对账，重名或缺名都会让补规则失效
            assertThat(names.filter { it.isBlank() }).isEmpty()
            assertThat(names.distinct()).hasSize(names.size)
            assertThat(names).contains("XML 标签名")
        }
    }

    @Test
    fun `upgrading from the previous default theme adds the xml tag color and keeps customizations`() {
        val file_name = "gostudio.json"
        val defaults = JSONObject(File("src/main/assets/textmate/themes/$file_name").readText())
        // 模拟升级前的安装：主题是旧默认主题的副本，用户只改过「关键字」的颜色
        val user = JSONObject(defaults.toString())
        val tokens = user.getJSONArray("tokenColors")
        val removed = (0 until tokens.length()).first { tokens.getJSONObject(it).optString("name") == "XML 标签名" }
        tokens.remove(removed)
        (0 until tokens.length()).forEach { index ->
            if (tokens.getJSONObject(index).optString("name") == "关键字") {
                tokens.getJSONObject(index).getJSONObject("settings").put("foreground", "#FF0000")
            }
        }

        assertThat(merge_missing_default_token_colors(user, defaults)).isTrue()

        assertThat(names(user)).containsExactlyElementsIn(names(defaults))
        assertThat(foreground_of(user, "关键字")).isEqualTo("#FF0000")
        assertThat(foreground_of(user, "XML 标签名"))
            .isEqualTo(foreground_of(defaults, "XML 标签名"))
    }
}
