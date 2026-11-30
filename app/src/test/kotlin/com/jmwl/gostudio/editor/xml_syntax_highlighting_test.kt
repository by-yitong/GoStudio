package com.jmwl.gostudio.editor

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.plugins.host.builtin_language_contributions
import com.jmwl.gostudio.plugins.host.language_registry_host
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel
import io.github.rosemoe.sora.langs.textmate.registry.provider.FileResolver
import org.eclipse.tm4e.core.grammar.IGrammar
import org.eclipse.tm4e.core.grammar.IStateStack
import org.eclipse.tm4e.core.internal.grammar.tokenattrs.EncodedTokenAttributes
import org.eclipse.tm4e.core.internal.oniguruma.Oniguruma
import org.eclipse.tm4e.core.internal.oniguruma.OnigString
import org.eclipse.tm4e.core.internal.theme.Theme
import org.eclipse.tm4e.core.registry.IThemeSource
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.time.Duration

class xml_syntax_highlighting_test {

    private val assets_dir = File("src/main/assets")

    private val previous_provider = language_registry_host.languages_provider

    private val layout_lines = listOf(
        "<!-- 登录页 -->",
        "<LinearLayout orientation=\"vertical\" padding=\"16dp\">",
        "    <TextView text=\"a > b\" id=\"tv_title\" hint=\"用户名 &amp; 密码\"/>",
        "</LinearLayout>"
    )

    @Before
    fun load_builtin_grammars_the_way_the_app_does() {
        FileProviderRegistry.getInstance().addFileProvider(FileResolver { path ->
            File(assets_dir, path).takeIf { it.isFile }?.inputStream()
        })
        val languages = builtin_language_contributions.languages()
        language_registry_host.languages_provider = { languages }
        language_registry_host.reload_grammars(languages)
    }

    @After
    fun restore() {
        language_registry_host.languages_provider = previous_provider
        language_registry_host.reload_grammars(emptyList())
    }

    @Test
    fun `xml files map to the xml language, its grammar and block comments`() {
        assertThat(language_registry_host.scope_name_for("layout.xml")).isEqualTo("text.xml")
        assertThat(language_registry_host.scope_name_for("/home/project/page2.XML")).isEqualTo("text.xml")
        assertThat(language_registry_host.scope_name_for("main.go")).isEqualTo("source.go")
        assertThat(language_registry_host.scope_name_for("go.mod")).isEqualTo("source.go")
        assertThat(language_registry_host.scope_name_for("config.json")).isEqualTo("source.json")
        assertThat(language_registry_host.scope_name_for(".env.local")).isEqualTo("source.dotenv")
        assertThat(language_registry_host.scope_name_for("README")).isNull()
        assertThat(language_registry_host.line_comment_for("layout.xml")).isNull()
        assertThat(language_registry_host.block_comment_for("layout.xml")).containsExactly("<!--", "-->").inOrder()
    }

    @Test
    fun `every mapped scope is a registered grammar`() {
        val registry = GrammarRegistry.getInstance()
        for (file_name in listOf("a.go", "go.mod", "go.sum", "a.json", ".env", "layout.xml")) {
            assertThat(registry.findGrammar(language_registry_host.scope_name_for(file_name))).isNotNull()
        }
    }

    @Test
    fun `layout tokens get their own scopes and colors in both themes`() {
        val grammar = GrammarRegistry.getInstance().findGrammar("text.xml")!!

        for (theme_file in listOf("gostudio.json", "gostudio_light.json")) {
            val tokens = tokenize(grammar, load_theme(theme_file), layout_lines)

            fun scopes_of(vararg texts: String) = tokens.filter { it.text in texts }.map { it.scope }

            fun color_of(text: String) = tokens.filter { it.text == text }.map { it.color }.distinct().single()

            val open_delimiters = scopes_of("<", "</")
            assertThat(open_delimiters).isNotEmpty()
            assertThat(open_delimiters.distinct()).containsExactly("punctuation.definition.tag.begin.xml")

            val close_delimiters = scopes_of(">", "/>")
            assertThat(close_delimiters).hasSize(open_delimiters.size)
            assertThat(close_delimiters.distinct()).containsExactly("punctuation.definition.tag.end.xml")

            assertThat(scopes_of("=")).isNotEmpty()
            assertThat(scopes_of("=").distinct()).containsExactly("punctuation.separator.key-value.xml")

            val tag_scopes = scopes_of("LinearLayout", "TextView")
            assertThat(tag_scopes).isNotEmpty()
            assertThat(tag_scopes.distinct()).containsExactly("entity.name.tag.xml")

            val attribute_scopes = scopes_of("orientation", "padding", "id", "hint")
            assertThat(attribute_scopes).hasSize(4)
            assertThat(attribute_scopes.distinct()).containsExactly("entity.other.attribute-name.xml")

            assertThat(scopes_of("vertical", "a > b").distinct()).containsExactly("string.quoted.double.xml")
            assertThat(scopes_of("&amp;").distinct()).containsExactly("constant.character.escape.xml")

            val default_color = color_of("    ")
            val punctuation = color_of("<")
            val tag = color_of("LinearLayout")
            val attribute = color_of("orientation")
            val string = color_of("vertical")

            assertThat(listOf(punctuation, tag, attribute, string).toSet()).hasSize(4)
            assertThat(listOf(punctuation, tag, attribute, string)).doesNotContain(default_color)
            assertThat(color_of("TextView")).isEqualTo(tag)
            assertThat(color_of("padding")).isEqualTo(attribute)
            assertThat(color_of("a > b")).isEqualTo(string)
            assertThat(color_of("&amp;")).isNotEqualTo(string)

            assertThat(color_of("id")).isEqualTo(attribute)

            val comment = tokens.filter { it.scope.startsWith("comment.") }
            assertThat(comment).isNotEmpty()
            assertThat(comment.map { it.color }.toSet()).hasSize(1)
            assertThat(comment.none { it.color == default_color }).isTrue()
            assertThat(comment.all { it.italic }).isTrue()
        }
    }

    @Test
    fun `declaration doctype and cdata are highlighted`() {
        val grammar = GrammarRegistry.getInstance().findGrammar("text.xml")!!
        val tokens = tokenize(
            grammar,
            load_theme("gostudio.json"),
            listOf(
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>",
                "<!DOCTYPE note SYSTEM \"note.dtd\">",
                "<![CDATA[ if (a < b) { } ]]>",
                "<TextView>普通文字</TextView>"
            )
        )

        fun scope_of(text: String) = tokens.single { it.text == text }.scope
        assertThat(scope_of("version")).isEqualTo("entity.other.attribute-name.xml")
        assertThat(scope_of("1.0")).isEqualTo("string.quoted.double.xml")
        assertThat(scope_of("DOCTYPE")).isEqualTo("keyword.other.doctype.xml")
        assertThat(scope_of("note.dtd")).isEqualTo("string.quoted.double.xml")
        assertThat(scope_of(" if (a < b) { } ")).isEqualTo("string.unquoted.cdata.xml")

        assertThat(tokens.single { it.text == "普通文字" }.color).isEqualTo("@DEFAULT")
    }

    @Test
    fun `xml language configuration drives bracket matching and folding`() {
        val language = TextMateLanguage.create("text.xml", false)
        try {
            val configuration = language.languageConfiguration!!
            assertThat(configuration.brackets.map { it.open + it.close }).containsExactly("<>")
            val block_comment = configuration.comments?.blockComment
            assertThat(block_comment).isNotNull()
            assertThat(block_comment!!.open).isEqualTo("<!--")
            assertThat(block_comment.close).isEqualTo("-->")

            val markers = configuration.folding!!
            val folding = Oniguruma.newRegex("(" + markers.markersStart + ")|(?:" + markers.markersEnd + ")")
            fun is_open_tag_line(line: String) =
                folding.search(OnigString.of("$line\n"), 0)?.lengthAt(1)?.let { it > 0 } == true

            assertThat(is_open_tag_line("<LinearLayout orientation=\"vertical\">")).isTrue()
            assertThat(is_open_tag_line("    <Button id=\"btn\" x=\"y/\">")).isTrue()

            assertThat(is_open_tag_line("<TextView id=\"tv\"/>")).isFalse()
            assertThat(is_open_tag_line("<TextView />")).isFalse()
            assertThat(is_open_tag_line("<a href=\"x\">text</a>")).isFalse()
            assertThat(is_open_tag_line("</LinearLayout>")).isFalse()
        } finally {
            language.destroy()
        }
    }

    private fun load_theme(file_name: String): Theme {
        val file = File(assets_dir, "textmate/themes/$file_name")
        val model = ThemeModel(object : IThemeSource {
            override fun getReader(): BufferedReader = file.bufferedReader()

            override fun getFilePath(): String = file.absolutePath
        }, "test_$file_name")
        model.load()
        GrammarRegistry.getInstance().setTheme(model)
        return model.theme
    }

    private fun tokenize(grammar: IGrammar, theme: Theme, lines: List<String>): List<xml_token> {
        val tokens = mutableListOf<xml_token>()
        var state: IStateStack? = null
        for (line_text in lines) {
            val line = "$line_text\n"
            val scoped = grammar.tokenizeLine(line, state, Duration.ofSeconds(5))
            val colored = grammar.tokenizeLine2(line, state, Duration.ofSeconds(5))
            state = colored.ruleStack
            val raw = colored.tokens
            for (piece in scoped.tokens) {
                val start = piece.startIndex
                val end = piece.endIndex
                if (end <= start) continue
                var index = 0
                for (i in 0 until raw.size / 2) {
                    if (raw[2 * i] <= start) index = i else break
                }
                val metadata = raw[2 * index + 1]
                tokens += xml_token(
                    text = line.substring(start, end),
                    scope = piece.scopes.last(),
                    color = theme.getColor(EncodedTokenAttributes.getForeground(metadata)),
                    italic = (EncodedTokenAttributes.getFontStyle(metadata) and 1) != 0
                )
            }
        }
        return tokens
    }

    private data class xml_token(
        val text: String,
        val scope: String,
        val color: String,
        val italic: Boolean
    )
}
