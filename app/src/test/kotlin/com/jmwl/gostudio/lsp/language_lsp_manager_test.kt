package com.jmwl.gostudio.lsp

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.language_def
import com.jmwl.gostudio.pluginruntime.lsp_spec
import io.github.rosemoe.sora.widget.CodeEditor
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class language_lsp_manager_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val previous_lookup = language_lsp_manager.language_lookup
    private val previous_guest_factory = language_lsp_manager.guest_project_factory
    private val previous_guest_deps = language_lsp_manager.guest_project_deps

    @After
    fun tearDown() {
        language_lsp_manager.clear_for_test()
        language_lsp_manager.language_lookup = previous_lookup
        language_lsp_manager.guest_project_factory = previous_guest_factory
        language_lsp_manager.guest_project_deps = previous_guest_deps
        com.jmwl.gostudio.plugins.host.editor_project_holder.current = null
    }

    private class fake_handle : lsp_project_handle {
        val connected_files = mutableListOf<File>()
        val closed_files = mutableListOf<File>()
        var dispose_count = 0
        var connect_result = true

        override suspend fun connect(file: File, editor: CodeEditor): Boolean {
            connected_files.add(file)
            return connect_result
        }

        override fun close_file(file: File) {
            closed_files.add(file)
        }

        override fun dispose() {
            dispose_count++
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> null_editor(): T = null as T

    private fun go_language() = language_def(
        owner = "builtin", id = "go", name = "Go", extensions = listOf(".go"), file_names = listOf("go.mod"),
        grammar_path = null, configuration_path = null, line_comment = "//",
        block_comment = listOf("/*", "*/"), lsp = null
    )

    private fun python_language() = language_def(
        owner = "pyplug", id = "python", name = "Python", extensions = listOf(".py"), file_names = emptyList(),
        grammar_path = null, configuration_path = null, line_comment = "#", block_comment = null,
        lsp = lsp_spec(extensions = listOf(".py"), command_provider = { listOf("pylsp") },
            initialization_options = null, requires_toolchain = null)
    )

    private fun plain_language() = language_def(
        owner = "builtin", id = "textish", name = "Text", extensions = listOf(".txt"), file_names = emptyList(),
        grammar_path = null, configuration_path = null, line_comment = null, block_comment = null, lsp = null
    )

    @Test
    fun `go dispatches to builtin factory and other languages to guest assembly`() = runBlocking<Unit> {
        val go_handle = fake_handle()
        val guest_handle = fake_handle()
        language_lsp_manager.register_builtin_factory("go") { go_handle }
        language_lsp_manager.guest_project_factory = { _, _ -> guest_handle }
        language_lsp_manager.language_lookup = { name ->
            when {
                name.endsWith(".go") -> go_language()
                name.endsWith(".py") -> python_language()
                else -> null
            }
        }

        val go_file = File(tmp.root, "proj/main.go")
        val python_file = File(tmp.root, "proj/main.py")

        assertThat(language_lsp_manager.connect(go_file, null_editor())).isTrue()
        assertThat(language_lsp_manager.connect(python_file, null_editor())).isTrue()
        assertThat(go_handle.connected_files).containsExactly(go_file)
        assertThat(guest_handle.connected_files).containsExactly(python_file)
    }

    @Test
    fun `same language in the same project reuses one instance`() = runBlocking<Unit> {
        var creations = 0
        val handle = fake_handle()
        language_lsp_manager.register_builtin_factory("go") { creations++; handle }
        language_lsp_manager.language_lookup = { if (it.endsWith(".go")) go_language() else null }

        val project_a = File(tmp.newFolder("a"), "main.go")
        val project_b = File(tmp.newFolder("b"), "main.go")

        language_lsp_manager.connect(project_a, null_editor())
        language_lsp_manager.connect(project_a, null_editor())
        language_lsp_manager.connect(project_b, null_editor())

        assertThat(creations).isEqualTo(2)
    }

    @Test
    fun `closing a file removes it from the editor handle`() = runBlocking<Unit> {
        val handle = fake_handle()
        language_lsp_manager.register_builtin_factory("go") { handle }
        language_lsp_manager.language_lookup = { if (it.endsWith(".go")) go_language() else null }
        val file = File(tmp.root, "main.go")

        language_lsp_manager.connect(file, null_editor())
        language_lsp_manager.close_file(file)

        assertThat(handle.closed_files).containsExactly(file)
    }

    @Test
    fun `disposing a project releases its instances`() = runBlocking<Unit> {
        val handle_a = fake_handle()
        val handle_b = fake_handle()
        language_lsp_manager.register_builtin_factory("go") { project_dir ->
            if (project_dir.name == "a") handle_a else handle_b
        }
        language_lsp_manager.language_lookup = { if (it.endsWith(".go")) go_language() else null }

        val file_a = File(tmp.newFolder("a"), "main.go")
        val file_b = File(tmp.newFolder("b"), "main.go")
        language_lsp_manager.connect(file_a, null_editor())
        language_lsp_manager.connect(file_b, null_editor())

        language_lsp_manager.dispose_project(file_a.parentFile)

        assertThat(handle_a.dispose_count).isEqualTo(1)
        assertThat(handle_b.dispose_count).isEqualTo(0)
        assertThat(language_lsp_manager.active_handle(file_a.parentFile, "go")).isNull()
        assertThat(language_lsp_manager.active_handle(file_b.parentFile, "go")).isSameInstanceAs(handle_b)
    }

    @Test
    fun `languages without language service return false`() = runBlocking<Unit> {
        language_lsp_manager.language_lookup = { if (it.endsWith(".txt")) plain_language() else null }
        val file = File(tmp.root, "notes.txt")
        assertThat(language_lsp_manager.has_language_service(file.name)).isFalse()
        assertThat(language_lsp_manager.connect(file, null_editor())).isFalse()
    }

    @Test
    fun `failed factory connect reports false`() = runBlocking<Unit> {
        val handle = fake_handle().apply { connect_result = false }
        language_lsp_manager.register_builtin_factory("go") { handle }
        language_lsp_manager.language_lookup = { if (it.endsWith(".go")) go_language() else null }
        val file = File(tmp.root, "main.go")
        assertThat(language_lsp_manager.connect(file, null_editor())).isFalse()
    }
    @Test
    fun `default guest factory builds a guest project for languages with lsp`() = runBlocking<Unit> {
        language_lsp_manager.guest_project_deps = { _ ->
            com.jmwl.gostudio.lsp.guest_lsp_assembly(
                disabled_features = emptySet(),
                environment = emptyMap()
            )
        }
        val ts = language_def(
            owner = "plug", id = "ts", name = "TypeScript", extensions = listOf(".ts"), file_names = emptyList(),
            grammar_path = null, configuration_path = null, line_comment = "//", block_comment = null,
            lsp = lsp_spec(
                extensions = listOf(".ts", ".tsx"),
                command_provider = { listOf("typescript-language-server", "--stdio") },
                initialization_options = null,
                requires_toolchain = "node-this-toolchain-is-not-installed"
            )
        )
        language_lsp_manager.language_lookup = { name -> if (name.endsWith(".ts")) ts else null }
        val file = File(tmp.newFolder("webproj"), "app.ts")

        assertThat(language_lsp_manager.has_language_service(file.name)).isTrue()
        val handle = language_lsp_manager.prepare(file)
        assertThat(handle).isInstanceOf(guest_lsp_project::class.java)
        assertThat(language_lsp_manager.connect(file, null_editor())).isFalse()
    }

    @Test
    fun `files outside the project root are not attributed to it`() {
        val root = tmp.newFolder("proj")
        com.jmwl.gostudio.plugins.host.editor_project_holder.current =
            com.jmwl.gostudio.pluginapi.ProjectHandle(root, "proj", null)

        val inside = File(root, "src/app.ts")
        val sibling = File(tmp.newFolder("proj_extra"), "app.ts")

        assertThat(language_lsp_manager.project_dir_of(inside)).isEqualTo(root)
        assertThat(language_lsp_manager.project_dir_of(sibling)).isEqualTo(sibling.parentFile)
    }

    @Test
    fun `dispose_project still releases handles when the caller is cancelled`() = runBlocking<Unit> {
        val handle = fake_handle()
        language_lsp_manager.register_builtin_factory("go") { handle }
        language_lsp_manager.language_lookup = { if (it.endsWith(".go")) go_language() else null }
        val file = File(tmp.newFolder("a"), "main.go")
        language_lsp_manager.connect(file, null_editor())

        val job = launch {
            coroutineContext.cancel()
            language_lsp_manager.dispose_project(file.parentFile)
        }
        job.join()

        assertThat(handle.dispose_count).isEqualTo(1)
        assertThat(language_lsp_manager.active_handle(file.parentFile, "go")).isNull()
    }

    @Test
    fun `each extension definition of one language gets its own connection provider`() {
        language_lsp_manager.guest_project_deps = { _ ->
            com.jmwl.gostudio.lsp.guest_lsp_assembly(
                disabled_features = emptySet(),
                environment = emptyMap()
            )
        }
        val ts = language_def(
            owner = "plug", id = "ts", name = "TypeScript", extensions = listOf(".ts", ".tsx"), file_names = emptyList(),
            grammar_path = null, configuration_path = null, line_comment = "//", block_comment = null,
            lsp = lsp_spec(
                extensions = listOf(".ts", ".tsx"),
                command_provider = { listOf("typescript-language-server", "--stdio") },
                initialization_options = null,
                requires_toolchain = null
            )
        )
        val project = guest_lsp_project(
            project_dir = tmp.newFolder("shared"),
            language_id = ts.id,
            lsp = requireNotNull(ts.lsp),
            disabled_features = emptySet(),
            environment = emptyMap()
        )

        val working_dir = tmp.newFolder("work").absolutePath
        val ts_definition = project.project.getServerDefinition("ts", "ts-lsp")!!
        val tsx_definition = project.project.getServerDefinition("tsx", "ts-lsp")!!
        val ts_provider = ts_definition.createConnectionProvider(working_dir)
        val tsx_provider = tsx_definition.createConnectionProvider(working_dir)
        assertThat(ts_provider).isInstanceOf(guest_lsp_stream_connection_provider::class.java)
        assertThat(tsx_provider).isInstanceOf(guest_lsp_stream_connection_provider::class.java)
        assertThat(ts_provider).isNotSameInstanceAs(tsx_provider)
        project.dispose()
    }
}
