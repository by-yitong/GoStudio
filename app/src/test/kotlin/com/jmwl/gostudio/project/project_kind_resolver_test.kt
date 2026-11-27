package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.project_kind_def
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class project_kind_resolver_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun kind(
        id: String,
        template: String? = null,
        markers: List<String> = emptyList(),
        actions: Map<String, String> = emptyMap()
    ) = project_kind_def(owner = "builtin", id = id, title = id, template = template, icon = null,
        markers = markers, actions = actions)

    private val kinds = listOf(
        kind("go"),
        kind("web", template = "web-template"),
        kind("flutter", markers = listOf("pubspec.yaml", "lib/main.dart")),
        kind("node", markers = listOf("package.json"), template = null)
    )

    @Test
    fun `template match wins over markers`() {
        val dir = tmp.newFolder()
        File(dir, "pubspec.yaml").writeText("")
        File(dir, "lib").mkdirs()
        File(dir, "lib/main.dart").writeText("")

        val resolved = project_kind_resolver.resolve(dir, "web-template", kinds)

        assertThat(resolved.id).isEqualTo("web")
    }

    @Test
    fun `markers hit only when every marker exists`() {
        val dir = tmp.newFolder()
        File(dir, "pubspec.yaml").writeText("")

        val partial = project_kind_resolver.resolve(dir, null, kinds)
        assertThat(partial.id).isEqualTo("go")

        File(dir, "lib/main.dart").parentFile.mkdirs()
        File(dir, "lib/main.dart").writeText("")
        val full = project_kind_resolver.resolve(dir, null, kinds)
        assertThat(full.id).isEqualTo("flutter")
    }

    @Test
    fun `unmatched projects fall back to go`() {
        val dir = tmp.newFolder()
        val resolved = project_kind_resolver.resolve(dir, "hello", kinds)
        assertThat(resolved.id).isEqualTo("go")
    }

    @Test
    fun `blank config template is ignored`() {
        val dir = tmp.newFolder()
        val resolved = project_kind_resolver.resolve(dir, "  ", kinds)
        assertThat(resolved.id).isEqualTo("go")
    }

    @Test
    fun `empty registry still returns default go kind`() {
        val dir = tmp.newFolder()
        val resolved = project_kind_resolver.resolve(dir, "anything", emptyList())
        assertThat(resolved.id).isEqualTo("go")
        assertThat(resolved.actions).isEmpty()
    }

    @Test
    fun `first registered kind wins for same template`() {
        val dir = tmp.newFolder()
        val duplicated = listOf(kind("a", template = "t"), kind("b", template = "t"))
        assertThat(project_kind_resolver.resolve(dir, "t", duplicated).id).isEqualTo("a")
    }
}
