package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.gostudio_application
import com.jmwl.gostudio.lsp.gopls.gopls_lsp_config
import com.jmwl.gostudio.lsp.gopls.gopls_lsp_project
import com.jmwl.gostudio.lsp.gopls.translation.gopls_translation_settings
import com.jmwl.gostudio.lsp.gopls_lsp_project_handle
import com.jmwl.gostudio.lsp.guest_disabled_features_of
import com.jmwl.gostudio.lsp.language_lsp_manager
import com.jmwl.gostudio.editor.settings.load_editor_settings
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.language_def
import com.jmwl.gostudio.toolchain.toolchain_manager
import com.jmwl.gostudio.toolchain.toolchain_runtime_provider
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object builtin_language_contributions {

    internal fun languages(): List<language_def> = listOf(
        language_def(
            builtin_owner, "go", "Go", listOf(".go"), listOf("go.mod", "go.sum", "go.work"),
            "textmate/go/syntaxes/go.tmLanguage.json", "textmate/go/language-configuration.json", "//", listOf("/*", "*/"), null
        ),
        language_def(
            builtin_owner, "json", "JSON", listOf(".json"), emptyList(),
            "textmate/json/syntaxes/json.tmLanguage.json", "textmate/json/language-configuration.json", null, null, null
        ),
        language_def(
            builtin_owner, "dotenv", "dotenv", listOf(".env"), emptyList(),
            "textmate/dotenv/syntaxes/dotenv.tmLanguage.json", "textmate/dotenv/language-configuration.json", "#", null, null
        ),
        language_def(
            builtin_owner, "xml", "XML", listOf(".xml"), emptyList(),
            "textmate/xml/syntaxes/xml.tmLanguage.json", "textmate/xml/language-configuration.json", null, listOf("<!--", "-->"), null
        )
    )

    fun register() {
        plugin_host.runtime.registry.add_builtin(builtin_owner) {
            languages().forEach {
                language(
                    id = it.id,
                    name = it.name,
                    extensions = it.extensions,
                    file_names = it.file_names,
                    grammar_path = it.grammar_path,
                    configuration_path = it.configuration_path,
                    line_comment = it.line_comment,
                    block_comment = it.block_comment
                )
            }
        }
        register_go_lsp_factory()
    }

    private fun register_go_lsp_factory() {
        language_lsp_manager.register_builtin_factory("go") { project_dir ->
            val settings = load_editor_settings(gostudio_application.instance)
            val disabled_features = guest_disabled_features_of(settings)
            val environment = toolchain_manager.project_environment(project_dir.absolutePath).environment
            val gopls_command = toolchain_manager.installed_go()?.gopls_proot_path ?: "/usr/bin/gopls"
            val project = gopls_lsp_project(
                project_dir = project_dir,
                disabled_features = disabled_features,
                translation_settings = gopls_translation_settings(
                    enabled = settings.gopls_translate_documentation,
                    endpoint = settings.gopls_translation_endpoint,
                    backend_api_key = settings.gopls_translation_api_key
                ),
                config_factory = { working_dir ->
                    gopls_lsp_config(
                        runtime_paths = toolchain_runtime_provider.paths(),
                        project_dir = project_dir,
                        path = environment["PATH"] ?: toolchain_manager.proot_path(),
                        gopls_command = gopls_command,
                        extra_environment = environment,
                        disabled_features = disabled_features,
                        on_stderr = { line -> builtin_go_lsp.on_stderr(line) }
                    )
                }
            )
            builtin_go_lsp.register(project_dir, project)
            gopls_lsp_project_handle(project) { builtin_go_lsp.remove_if_current(project_dir, project) }
        }
    }
}

object builtin_go_lsp {

    private val projects = ConcurrentHashMap<String, gopls_lsp_project>()

    @Volatile
    var stderr_sink: (String) -> Unit = { line ->
        com.jmwl.gostudio.core.logging.logger_manager.i("gopls", line)
    }

    fun register(project_dir: File, project: gopls_lsp_project) {
        projects[project_dir.absolutePath] = project
    }

    fun remove(project_dir: File) {
        projects.remove(project_dir.absolutePath)
    }

    fun remove_if_current(project_dir: File, project: gopls_lsp_project) {
        projects.remove(project_dir.absolutePath, project)
    }

    fun of(project_dir: File): gopls_lsp_project? = projects[project_dir.absolutePath]

    fun update_translation_settings(project_dir: File, settings: gopls_translation_settings) {
        projects[project_dir.absolutePath]?.update_translation_settings(settings)
    }

    fun on_stderr(line: String) {
        stderr_sink(line)
    }
}
