package com.jmwl.gostudio.lsp

import com.jmwl.gostudio.pluginruntime.language_def
import com.jmwl.gostudio.pluginruntime.lsp_spec
import io.github.rosemoe.sora.lsp.client.languageserver.LspFeature
import io.github.rosemoe.sora.widget.CodeEditor
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object language_lsp_manager {

    /** 当前文件的语言(默认问 language_registry_host,测试可替换) */
    internal var language_lookup: (file_name: String) -> language_def? = { file_name ->
        runCatching { com.jmwl.gostudio.plugins.host.language_registry_host.language_for(file_name) }.getOrNull()
    }

    /** 非内置语言的通用装配(测试可注入假实现) */
    internal var guest_project_factory: ((project_dir: File, language: language_def) -> lsp_project_handle)? =
        null

    private val builtin_factories = ConcurrentHashMap<String, (File) -> lsp_project_handle>()
    private val handles = ConcurrentHashMap<String, lsp_project_handle>()

    fun register_builtin_factory(language_id: String, factory: (project_dir: File) -> lsp_project_handle) {
        builtin_factories[language_id] = factory
    }

    internal fun has_builtin_factory(language_id: String): Boolean = builtin_factories.containsKey(language_id)

    /** 这个文件的语言有没有可用的语言服务(内置工厂或清单 lsp 声明) */
    fun has_language_service(file_name: String): Boolean {
        val language = language_lookup(file_name) ?: return false
        return builtin_factories.containsKey(language.id) || language.lsp != null
    }

    fun prepare(file: File): lsp_project_handle? {
        val language = language_lookup(file.name) ?: return null
        val project_dir = project_dir_of(file)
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

    suspend fun connect(file: File, editor: CodeEditor): Boolean {
        val handle = prepare(file) ?: return false
        return handle.connect(file, editor)
    }

    fun close_file(file: File) {
        val language = language_lookup(file.name) ?: return
        handles[instance_key(language.id, project_dir_of(file))]?.close_file(file)
    }

    fun dispose_project(project_dir: File) {
        val suffix = instance_suffix(project_dir)
        handles.keys.filter { it.endsWith(suffix) }.forEach { key ->
            handles.remove(key)?.dispose()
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
        val factory = guest_project_factory ?: return null
        return runCatching { factory(project_dir, language) }.getOrNull()
    }

    private fun project_dir_of(file: File): File {
        val holder_root = runCatching {
            com.jmwl.gostudio.plugins.host.editor_project_holder.current?.root
        }.getOrNull()
        if (holder_root != null && file.absolutePath.startsWith(holder_root.absolutePath)) {
            return holder_root
        }
        return file.parentFile ?: File("/")
    }

    private fun instance_key(language_id: String, project_dir: File): String =
        "$language_id${instance_suffix(project_dir)}"

    private fun instance_suffix(project_dir: File): String =
        "|${project_dir.absolutePath}"
}

/** gopls_lsp_project 的句柄包装:统一走 lsp_project_handle,宿主侧 Go 专属功能经 project 取回原实现 */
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

/** 编辑器设置 → 禁用的 LSP 功能(与 gopls 现在的算法相同,对所有语言服务一样生效) */
fun guest_disabled_features_of(
    settings: com.jmwl.gostudio.editor.model.editor_settings_state
): Set<LspFeature> = buildSet {
    if (!settings.gopls_completion) add(LspFeature.Completion)
    if (!settings.gopls_signature_help) add(LspFeature.SignatureHelp)
    if (!settings.gopls_document_highlight) add(LspFeature.DocumentHighlight)
    if (!settings.gopls_formatting) add(LspFeature.Formatting)
    if (!settings.gopls_hover) add(LspFeature.Hover)
}
