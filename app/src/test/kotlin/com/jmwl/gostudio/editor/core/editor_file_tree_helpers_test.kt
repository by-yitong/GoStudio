package com.jmwl.gostudio.editor.core

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.editor.model.editor_file_node
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class editor_file_tree_helpers_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun node(dir: java.io.File): editor_file_node {
        val children = dir.listFiles().orEmpty().sortedBy { it.name }
        return editor_file_node(
            name = dir.name,
            path = dir.absolutePath,
            is_directory = true,
            depth = 0,
            child_count = children.size,
            file_size = 0L,
            is_loaded = true
        )
    }

    private fun file(dir: java.io.File, name: String): editor_file_node {
        val created = dir.resolve(name).apply { writeText("x") }
        return editor_file_node(
            name = name,
            path = created.absolutePath,
            is_directory = false,
            depth = 0,
            child_count = 0,
            file_size = 1L,
            is_loaded = true
        )
    }

    @Test
    fun `the project folder itself is not listed and its children sit at the top level`() {
        val root = tmp.newFolder("project")
        val src = tmp.newFolder("project", "src")
        val main_go = file(root, "main.go")
        val go_mod = file(root, "go.mod")
        val cache = mapOf(
            root.absolutePath to listOf(node(src), main_go, go_mod),
            src.absolutePath to emptyList()
        )

        val nodes = build_lazy_visible_file_nodes(root, emptySet(), cache)

        assertThat(nodes.map { it.name }).containsExactly("src", "main.go", "go.mod").inOrder()
        assertThat(nodes.map { it.depth }).containsExactly(0, 0, 0)
        assertThat(nodes.all { it.tree_guides.isEmpty() }).isTrue()
        assertThat(nodes.none { it.path == root.absolutePath }).isTrue()
    }

    @Test
    fun `folders inside keep their indentation and guides`() {
        val root = tmp.newFolder("project")
        val src = tmp.newFolder("project", "src")
        val pkg = tmp.newFolder("project", "src", "pkg")
        val util_go = file(pkg, "util.go")
        val main_go = file(src, "main.go")
        val readme = file(root, "README.md")
        val cache = mapOf(
            root.absolutePath to listOf(node(src), readme),
            src.absolutePath to listOf(main_go, node(pkg)),
            pkg.absolutePath to listOf(util_go)
        )

        val open = build_lazy_visible_file_nodes(root, setOf(src.absolutePath, pkg.absolutePath), cache)
        assertThat(open.map { "${it.depth}:${it.name}" }).containsExactly("0:src", "1:main.go", "1:pkg", "2:util.go", "0:README.md").inOrder()
        assertThat(open.map { it.tree_guides }).containsExactly(
            emptyList<Boolean>(), listOf(true), listOf(false), listOf(false, false), emptyList<Boolean>()
        ).inOrder()

        val closed = build_lazy_visible_file_nodes(root, emptySet(), cache)
        assertThat(closed.map { it.name }).containsExactly("src", "README.md").inOrder()
    }

    @Test
    fun `a missing project folder gives an empty tree`() {
        assertThat(build_lazy_visible_file_nodes(tmp.root.resolve("nope"), emptySet(), emptyMap())).isEmpty()
    }
}
