package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.language_def
import java.io.File
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class language_registry_host_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val previous_provider = language_registry_host.languages_provider
    private val previous_root_lookup = language_registry_host.plugin_root_lookup

    @After
    fun tearDown() {
        language_registry_host.languages_provider = previous_provider
        language_registry_host.plugin_root_lookup = previous_root_lookup
        language_registry_host.reload_grammars(emptyList())
    }

    private fun language(
        id: String,
        extensions: List<String>,
        file_names: List<String> = emptyList(),
        line_comment: String? = null,
        block_comment: List<String>? = null
    ) = language_def(
        owner = "builtin", id = id, name = id, extensions = extensions, file_names = file_names,
        grammar_path = null, configuration_path = null,
        line_comment = line_comment, block_comment = block_comment, lsp = null
    )

    private fun install(vararg languages: language_def) {
        language_registry_host.languages_provider = { languages.toList() }
    }

    @Test
    fun `file_names match exactly and win over extensions`() {
        install(
            language("go", extensions = listOf(".go"), file_names = listOf("go.mod")),
            language("makefile", extensions = listOf(".mod"), file_names = listOf("Makefile"))
        )
        assertThat(language_registry_host.language_for("go.mod")?.id).isEqualTo("go")
        assertThat(language_registry_host.language_for("a/b/go.mod")?.id).isEqualTo("go")
    }

    @Test
    fun `extensions match case-insensitively`() {
        install(language("go", extensions = listOf(".go")))
        assertThat(language_registry_host.language_for("MAIN.GO")?.id).isEqualTo("go")
        assertThat(language_registry_host.language_for("main.Go")?.id).isEqualTo("go")
    }

    @Test
    fun `dotenv covers dotfile variants`() {
        install(language("dotenv", extensions = listOf(".env"), line_comment = "#"))
        assertThat(language_registry_host.language_for(".env")?.id).isEqualTo("dotenv")
        assertThat(language_registry_host.language_for(".env.production")?.id).isEqualTo("dotenv")
        assertThat(language_registry_host.language_for("config.env")?.id).isEqualTo("dotenv")
    }

    @Test
    fun `unregistered file names return null`() {
        install(language("go", extensions = listOf(".go")))
        assertThat(language_registry_host.language_for("main.py")).isNull()
        assertThat(language_registry_host.language_for("go.work")).isNull()
        assertThat(language_registry_host.language_for("")).isNull()
    }

    @Test
    fun `withdrawn language no longer matches`() {
        install(language("go", extensions = listOf(".go")), language("json", extensions = listOf(".json")))
        assertThat(language_registry_host.language_for("a.json")?.id).isEqualTo("json")
        install(language("go", extensions = listOf(".go")))
        assertThat(language_registry_host.language_for("a.json")).isNull()
    }

    @Test
    fun `comment tokens come from the matched language`() {
        install(
            language("go", extensions = listOf(".go"), line_comment = "//", block_comment = listOf("/*", "*/")),
            language("json", extensions = listOf(".json")),
            language("dotenv", extensions = listOf(".env"), line_comment = "#"),
            language("xml", extensions = listOf(".xml"), block_comment = listOf("<!--", "-->"))
        )
        assertThat(language_registry_host.line_comment_for("main.go")).isEqualTo("//")
        assertThat(language_registry_host.block_comment_for("main.go")).containsExactly("/*", "*/").inOrder()
        assertThat(language_registry_host.line_comment_for(".env")).isEqualTo("#")
        assertThat(language_registry_host.block_comment_for(".env")).isNull()
        assertThat(language_registry_host.line_comment_for("a.json")).isNull()
        assertThat(language_registry_host.block_comment_for("a.json")).isNull()
        assertThat(language_registry_host.line_comment_for("main.py")).isNull()
        assertThat(language_registry_host.line_comment_for("layout.xml")).isNull()
        assertThat(language_registry_host.block_comment_for("layout.xml")).containsExactly("<!--", "-->").inOrder()
    }

    @Test
    fun `builtin languages ship their grammar and configuration files`() {
        val assets = File("src/main/assets")

        assertThat(builtin_language_contributions.languages().map { it.id }).containsExactly("go", "json", "dotenv", "xml")
        for (language in builtin_language_contributions.languages()) {
            for (path in listOfNotNull(language.grammar_path, language.configuration_path)) {
                assertThat(File(assets, path).isFile).isTrue()
            }
        }
    }

    @Test
    fun `plugin grammar file resolves after the plugin root is registered`() {
        val plugin_dir = tmp.newFolder("plug-root")
        File(plugin_dir, "assets").mkdirs()
        File(plugin_dir, "assets/demo.tmLanguage.json").writeText(
            """{"name":"Demo","scopeName":"source.demo","patterns":[]}"""
        )
        language_registry_host.install_plugin_file_provider()
        language_registry_host.plugin_root_lookup = { owner -> if (owner == "plug") plugin_dir else null }

        val demo = language_def(
            owner = "plug", id = "demo", name = "Demo", extensions = listOf(".demo"), file_names = emptyList(),
            grammar_path = "assets/demo.tmLanguage.json", configuration_path = null,
            line_comment = "#", block_comment = null, lsp = null
        )
        language_registry_host.reload_grammars(listOf(demo))
        language_registry_host.languages_provider = { listOf(demo) }

        assertThat(language_registry_host.scope_name_for("page.demo")).isEqualTo("source.demo")
    }

    @Test
    fun `file resolver reads relative paths from registered plugin roots`() {
        val plugin_dir = tmp.newFolder("plug-root2")
        File(plugin_dir, "grammars").mkdirs()
        File(plugin_dir, "grammars/x.json").writeText("{}")
        val roots = java.util.concurrent.ConcurrentHashMap<String, File>()
        roots["plug2"] = plugin_dir
        val resolver = plugin_dir_file_resolver(roots)

        assertThat(resolver.resolveStreamByPath("grammars/x.json")).isNotNull()
        assertThat(resolver.resolveStreamByPath("missing.json")).isNull()
        assertThat(resolver.resolveStreamByPath(null)).isNull()
    }
}
