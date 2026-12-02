package com.jmwl.gostudio.plugins.host

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.menu_context
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class builtin_editor_commands_menu_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Before
    fun setUp() {
        plugin_host.reset()
        editor_project_state.update(this, null)
        plugin_host.install_runtime(tmp.newFolder("plugins"), tmp.newFolder("data"), tmp.newFolder("cache"), ContextWrapper(null))
        builtin_editor_commands.register()
    }

    @After
    fun tearDown() {
        plugin_host.reset()
        editor_project_state.update(this, null)
    }

    private fun menu_ids(): List<String> =
        plugin_host.runtime.registry.menu("editor.more", menu_context(project_kind = "app-ui-project")).map { it.id }

    @Test
    fun `项目根有 go_mod 时构建测试 tidy 可见且不看项目类型`() {
        val project = tmp.newFolder("go-project")
        File(project, "go.mod").writeText("module demo\n")
        editor_project_state.update(this, project)

        assertThat(menu_ids()).containsAtLeast("build", "test", "tidy")
    }

    @Test
    fun `项目类型自带构建时不再多出一个 go build`() {
        val project = tmp.newFolder("app-project")
        File(project, "go.mod").writeText("module demo\n")
        editor_project_state.update(this, project, plugin_build = true)

        val ids = menu_ids()

        assertThat(ids).doesNotContain("build")
        assertThat(ids).containsAtLeast("test", "tidy")

        editor_project_state.clear(this)
        editor_project_state.update(this, project)
        assertThat(menu_ids()).contains("build")
    }

    @Test
    fun `项目根没有 go_mod 时三条都不出现`() {
        val project = tmp.newFolder("plain-project")
        editor_project_state.update(this, project)

        val ids = menu_ids()

        assertThat(ids).doesNotContain("build")
        assertThat(ids).doesNotContain("test")
        assertThat(ids).doesNotContain("tidy")
        assertThat(ids).contains("open-project-config")
    }

    @Test
    fun `任务运行中三条都隐藏`() {
        val project = tmp.newFolder("go-project-running")
        File(project, "go.mod").writeText("module demo\n")
        editor_project_state.update(this, project)
        editor_build_state.begin()
        try {
            assertThat(menu_ids()).doesNotContain("build")
            assertThat(menu_ids()).doesNotContain("test")
            assertThat(menu_ids()).doesNotContain("tidy")
        } finally {
            editor_build_state.end()
        }
        assertThat(menu_ids()).containsAtLeast("build", "test", "tidy")
    }

    @Test
    fun `is_go_project 按 go_mod 判定`() {
        val with_mod = tmp.newFolder("with-mod")
        File(with_mod, "go.mod").writeText("module demo\n")
        assertThat(editor_project_state.is_go_project(with_mod)).isTrue()
        assertThat(editor_project_state.is_go_project(tmp.newFolder("no-mod"))).isFalse()
        assertThat(editor_project_state.is_go_project(null)).isFalse()
    }
}
