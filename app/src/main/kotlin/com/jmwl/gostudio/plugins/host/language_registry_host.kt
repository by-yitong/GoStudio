package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.language_def
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry
import io.github.rosemoe.sora.langs.textmate.registry.provider.FileResolver
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.launch

object language_registry_host {

    private data class loaded_scope(val fingerprint: String, val scope: String)

    private val scope_names = ConcurrentHashMap<String, loaded_scope>()
    private val plugin_roots = ConcurrentHashMap<String, File>()
    private val file_resolver = plugin_dir_file_resolver(plugin_roots)
    private val file_provider_installed = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var subscription_started = false

    internal var languages_provider: () -> List<language_def> = {
        runCatching { plugin_host.runtime.registry.languages.value }.getOrDefault(emptyList())
    }

    internal var plugin_root_lookup: (owner: String) -> File? = { owner ->
        runCatching {
            com.jmwl.gostudio.plugins.plugin_manager.all().firstOrNull { it.id == owner }?.dir
        }.getOrNull()
    }

    fun install_all() {
        builtin_language_contributions.register()
        install_plugin_file_provider()
        reload_grammars(languages_provider())
        if (!subscription_started) {
            subscription_started = true
            runCatching {
                plugin_host.scope.launch {
                    plugin_host.runtime.registry.languages.collect { languages ->
                        reload_grammars(languages)
                    }
                }
            }
        }
    }

    internal fun install_plugin_file_provider() {
        if (file_provider_installed.compareAndSet(false, true)) {
            runCatching {
                FileProviderRegistry.getInstance().addFileProvider(file_resolver)
            }
        }
    }

    fun language_for(file_name: String): language_def? =
        language_for(file_name, languages_provider())

    fun scope_name_for(file_name: String): String? =
        language_for(file_name)?.let { language -> scope_names[scope_key(language)]?.scope }

    fun line_comment_for(file_name: String): String? =
        language_for(file_name)?.line_comment?.takeIf { it.isNotBlank() }

    fun block_comment_for(file_name: String): List<String>? =
        language_for(file_name)?.block_comment?.takeIf { it.isNotEmpty() }

    internal fun language_for(file_name: String, languages: List<language_def>): language_def? =
        language_for_file(languages, file_name)

    internal fun reload_grammars(languages: List<language_def>) {
        val wanted = languages.associateBy { scope_key(it) }
        scope_names.keys.retainAll(wanted.keys)
        for (language in languages) {
            val key = scope_key(language)
            val fingerprint = "${language.owner}|${language.grammar_path.orEmpty()}|${language.configuration_path.orEmpty()}"
            val cached = scope_names[key]
            if (cached != null && cached.fingerprint == fingerprint) continue
            val scope = load_scope(language, fingerprint) ?: continue
            scope_names[key] = loaded_scope(fingerprint, scope)
        }
    }

    private fun load_scope(language: language_def, fingerprint: String): String? {
        val grammar_path = language.grammar_path?.takeIf { it.isNotBlank() } ?: return null
        register_plugin_root_if_needed(language)
        return runCatching {
            val grammar_text = FileProviderRegistry.getInstance()
                .tryGetInputStream(grammar_path)
                ?.use { stream -> stream.bufferedReader(Charsets.UTF_8).readText() }
                ?: return null
            val scope = grammar_scope_of(grammar_text) ?: return null
            if (GrammarRegistry.getInstance().findGrammar(scope) != null) {
                return scope
            }
            val definition = plugin_grammar_definition(
                grammar_text = grammar_text,
                grammar_path = grammar_path,
                configuration_path = language.configuration_path,
                language_name = language.id,
                scope_name = scope
            ) ?: return null
            GrammarRegistry.getInstance().loadGrammar(definition)?.scopeName ?: scope
        }.getOrNull()
    }

    private fun register_plugin_root_if_needed(language: language_def) {
        if (language.owner == builtin_owner) return
        if (plugin_roots.containsKey(language.owner)) return
        plugin_root_lookup(language.owner)?.let { plugin_roots[language.owner] = it }
    }

    private fun scope_key(language: language_def): String = "${language.owner}/${language.id}"
}

internal class plugin_dir_file_resolver(
    private val roots: ConcurrentHashMap<String, File>
) : FileResolver {

    override fun resolveStreamByPath(path: String?): InputStream? {
        if (path.isNullOrBlank()) return null
        if (File(path).isFile) return File(path).inputStream()
        for (root in roots.values) {
            val candidate = File(root, path)
            if (candidate.isFile) return candidate.inputStream()
        }
        return null
    }
}

internal fun language_for_file(languages: List<language_def>, file_name: String): language_def? {
    val name = file_name.substringAfterLast('/').substringAfterLast('\\')
    if (name.isEmpty()) return null
    languages.firstOrNull { language -> language.file_names.any { it == name } }?.let { return it }
    val lower = name.lowercase()
    return languages.firstOrNull { language ->
        language.extensions.any { extension ->
            val candidate = extension.trim().lowercase().removePrefix(".")
            candidate.isNotEmpty() &&
                (lower == candidate || lower.endsWith(".$candidate") || lower.startsWith(".$candidate."))
        }
    }
}

internal fun grammar_scope_of(grammar_text: String): String? =
    runCatching {
        com.google.gson.Gson().fromJson(grammar_text, Map::class.java)["scopeName"] as? String
    }.getOrNull()

internal fun plugin_grammar_definition(
    grammar_text: String,
    grammar_path: String,
    configuration_path: String?,
    language_name: String,
    scope_name: String
) = runCatching {
    val source = org.eclipse.tm4e.core.registry.IGrammarSource.fromInputStream(
        java.io.ByteArrayInputStream(grammar_text.toByteArray(Charsets.UTF_8)), grammar_path, Charsets.UTF_8
    )
    if (configuration_path != null) {
        io.github.rosemoe.sora.langs.textmate.registry.model.DefaultGrammarDefinition
            .withLanguageConfiguration(source, configuration_path, language_name, scope_name)
    } else {
        io.github.rosemoe.sora.langs.textmate.registry.model.DefaultGrammarDefinition
            .withGrammarSource(source, language_name, scope_name)
    }
}.getOrNull()
