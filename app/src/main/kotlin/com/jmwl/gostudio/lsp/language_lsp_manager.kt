package com.jmwl.gostudio.lsp

import com.jmwl.gostudio.pluginruntime.language_def
import com.jmwl.gostudio.pluginruntime.lsp_spec
import io.github.rosemoe.sora.lsp.client.languageserver.LspFeature
import io.github.rosemoe.sora.widget.CodeEditor
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object language_lsp_manager {

    internal var language_lookup: (file_name: String) -> language_def? = { file_name ->
        runCatching { com.jmwl.gostudio.plugins.host.language_registry_host.language_for(file_name) }.getOrNull()
    }

    internal var guest_project_deps: (project_dir: File) -> guest_lsp_assembly = { project_dir ->
        guest_lsp_assembly(
            disabled_features = guest_disabled_features_of(
                com.jmwl.gostudio.editor.settings.load_editor_settings(
                    com.jmwl.gostudio.gostudio_application.instance
                )
            ),
            environment = com.jmwl.gostudio.toolchain.toolchain_manager.project_environment(
                project_dir.absolutePath
            ).environment
        )
    }

    internal var guest_project_factory: (project_dir: File, language: language_def) -> lsp_project_handle =
        { project_dir, language ->
            val deps = guest_project_deps(project_dir)
            guest_lsp_project(
                project_dir = project_dir,
                language_id = language.id,
                lsp = requireNotNull(language.lsp),
                disabled_features = deps.disabled_features,
                environment = deps.environment
            )
        }

    private val builtin_factories = ConcurrentHashMap<String, (File) -> lsp_project_handle>()
    private val handles = ConcurrentHashMap<String, lsp_project_handle>()
    private val dispose_scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun register_builtin_factory(language_id: String, factory: (project_dir: File) -> lsp_project_handle) {
        builtin_factories[language_id] = factory
    }

    internal fun has_builtin_factory(language_id: String): Boolean = builtin_factories.containsKey(language_id)

    fun has_language_service(file_name: String): Boolean {
        val language = language_lookup(file_name) ?: return false
        return builtin_factories.containsKey(language.id) || language.lsp != null
    }

    fun prepare(file: File): lsp_project_handle? = prepare_for_project(project_dir_of(file), file.name)

    fun prepare_for_project(project_dir: File, file_name: String): lsp_project_handle? {
        val language = language_lookup(file_name) ?: return null
        val key = instance_key(language.id, project_dir)
        handles[key]?.let { return it }
        val handle = create_handle(language, project_dir) ?: return null
        val existing = handles.putIfAbsent(key, handle)
        if (existing != null) {
            handle.dispose()
            return existing
        }
        return handle
    }

    suspend fun connect(file: File, editor: CodeEditor, handle: lsp_project_handle? = null): Boolean {
        val target = handle ?: prepare(file) ?: return false
        return target.connect(file, editor)
    }

    fun close_file(file: File) {
        val language = language_lookup(file.name) ?: return
        handles[instance_key(language.id, project_dir_of(file))]?.close_file(file)
    }

    fun close_file(file: File, project_dir: File) {
        val language = language_lookup(file.name) ?: return
        handles[instance_key(language.id, project_dir)]?.close_file(file)
    }

    suspend fun dispose_project(project_dir: File) {
        val removed = remove_handles_of(project_dir)
        withContext(NonCancellable + Dispatchers.IO) {
            removed.forEach { handle -> runCatching { handle.dispose() } }
        }
    }

    fun dispose_project_now(project_dir: File) {
        remove_handles_of(project_dir).forEach { handle ->
            dispose_scope.launch { runCatching { handle.dispose() } }
        }
    }

    private fun remove_handles_of(project_dir: File): List<lsp_project_handle> {
        val suffix = instance_suffix(project_dir)
        return handles.keys.filter { it.endsWith(suffix) }.mapNotNull { key ->
            handles.remove(key)
        }
    }

    fun active_handle(project_dir: File, language_id: String): lsp_project_handle? =
        handles[instance_key(language_id, project_dir)]

    internal fun clear_for_test() {
        handles.values.forEach { it.dispose() }
        handles.clear()
        builtin_factories.clear()
    }

    private fun create_handle(language: language_def, project_dir: File): lsp_project_handle? {
        builtin_factories[language.id]?.let { factory ->
            return runCatching { factory(project_dir) }.getOrNull()
        }
        val lsp = language.lsp ?: return null
        return runCatching { guest_project_factory(project_dir, language) }.getOrNull()
    }

    internal fun project_dir_of(file: File): File {
        val holder_root = runCatching {
            com.jmwl.gostudio.plugins.host.editor_project_holder.current?.root
        }.getOrNull()
        if (holder_root != null &&
            file.absolutePath.startsWith(holder_root.absolutePath + File.separator)
        ) {
            return holder_root
        }
        return file.parentFile ?: File("/")
    }

    private fun instance_key(language_id: String, project_dir: File): String =
        "$language_id${instance_suffix(project_dir)}"

    private fun instance_suffix(project_dir: File): String =
        "|${project_dir.absolutePath}"
}

data class guest_lsp_assembly(
    val disabled_features: Set<LspFeature>,
    val environment: Map<String, String>
)

class gopls_lsp_project_handle(
    val project: com.jmwl.gostudio.lsp.gopls.gopls_lsp_project,
    private val on_dispose: () -> Unit = {}
) : lsp_project_handle {

    override suspend fun connect(file: File, editor: CodeEditor): Boolean =
        project.connect(file, editor)

    override fun close_file(file: File) {
        project.close_file(file)
    }

    override fun dispose() {
        runCatching { on_dispose() }
        project.dispose()
    }
}

fun guest_disabled_features_of(
    settings: com.jmwl.gostudio.editor.model.editor_settings_state
): Set<LspFeature> = buildSet {
    if (!settings.gopls_completion) add(LspFeature.Completion)
    if (!settings.gopls_signature_help) add(LspFeature.SignatureHelp)
    if (!settings.gopls_document_highlight) add(LspFeature.DocumentHighlight)
    if (!settings.gopls_formatting) add(LspFeature.Formatting)
    if (!settings.gopls_hover) add(LspFeature.Hover)
}
