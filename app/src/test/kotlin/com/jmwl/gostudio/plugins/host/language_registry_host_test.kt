package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginruntime.language_def
import org.junit.After
import org.junit.Test

class language_registry_host_test {

    private val previous_provider = language_registry_host.languages_provider

    @After
    fun tearDown() {
        language_registry_host.languages_provider = previous_provider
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
            language("dotenv", extensions = listOf(".env"), line_comment = "#")
        )
        assertThat(language_registry_host.line_comment_for("main.go")).isEqualTo("//")
        assertThat(language_registry_host.block_comment_for("main.go")).containsExactly("/*", "*/").inOrder()
        assertThat(language_registry_host.line_comment_for(".env")).isEqualTo("#")
        assertThat(language_registry_host.block_comment_for(".env")).isNull()
        assertThat(language_registry_host.line_comment_for("a.json")).isNull()
        assertThat(language_registry_host.block_comment_for("a.json")).isNull()
        assertThat(language_registry_host.line_comment_for("main.py")).isNull()
    }
}
