package com.jmwl.gostudio.lsp

import com.google.gson.Gson
import com.jmwl.gostudio.pluginruntime.lsp_spec
import com.jmwl.gostudio.toolchain.runtime.guest_session_id_key
import com.jmwl.gostudio.toolchain.runtime.new_guest_session_id
import com.jmwl.gostudio.toolchain.runtime.proot_process_runner
import com.jmwl.gostudio.toolchain.runtime.stop_guest_session
import com.jmwl.gostudio.toolchain.toolchain_contributions
import io.github.rosemoe.sora.lsp.client.connection.StreamConnectionProvider
import io.github.rosemoe.sora.lsp.client.languageserver.LspFeature
import io.github.rosemoe.sora.lsp.client.languageserver.serverdefinition.CustomLanguageServerDefinition
import io.github.rosemoe.sora.lsp.editor.LspEditor
import io.github.rosemoe.sora.lsp.editor.LspLanguage
import io.github.rosemoe.sora.lsp.editor.LspProject
import io.github.rosemoe.sora.widget.CodeEditor
import java.io.File
import java.net.URI

interface lsp_project_handle {
    suspend fun connect(file: File, editor: CodeEditor): Boolean
    fun close_file(file: File)
    fun dispose()
}

class guest_lsp_project(
    val project_dir: File,
    val language_id: String,
    private val lsp: lsp_spec,
    private val disabled_features: Set<LspFeature>,
    private val environment: Map<String, String>
) : lsp_project_handle {

    private val initialization_options: Any? = lsp.initialization_options?.let { raw ->
        runCatching { Gson().fromJson(raw, Map::class.java) }.getOrNull() ?: raw
    }

    private val provider_lock = Any()
    private var shared_provider: guest_lsp_stream_connection_provider? = null

    val project: LspProject = LspProject(projectPath = project_dir.absolutePath).apply {
        addServerDefinitions(lsp.extensions.map { extension ->
            create_extension_definition(extension.removePrefix("."))
        })
        init()
    }

    internal fun shared_connection_provider(working_dir: String): guest_lsp_stream_connection_provider =
        synchronized(provider_lock) {
            shared_provider ?: guest_lsp_stream_connection_provider(
                command_provider = lsp.command_provider,
                working_dir = File(working_dir),
                path = environment["PATH"] ?: "",
                extra_environment = environment
            ).also { shared_provider = it }
        }

    private fun create_extension_definition(extension: String): CustomLanguageServerDefinition =
        object : CustomLanguageServerDefinition(
            ext = extension,
            serverConnectProvider = CustomLanguageServerDefinition.ServerConnectProvider { working_dir ->
                shared_connection_provider(working_dir)
            },
            name = "$language_id-lsp",
            extensionsOverride = listOf(extension)
        ) {
            override val disabledFeatures: Set<LspFeature> = disabled_features

            override fun getInitializationOptions(uri: URI?): Any? = initialization_options
        }

    fun get_or_create_editor(file: File, editor: CodeEditor): LspEditor {
        val lsp_editor = project.getOrCreateEditor(file.absolutePath)
        val current_language = editor.editorLanguage
        lsp_editor.wrapperLanguage = if (current_language is LspLanguage) {
            current_language.wrapperLanguage
        } else {
            current_language
        }
        lsp_editor.editor = editor
        return lsp_editor
    }

    override suspend fun connect(file: File, editor: CodeEditor): Boolean {
        val required_toolchain = lsp.requires_toolchain
        if (required_toolchain != null && !toolchain_installed(required_toolchain)) {
            return false
        }
        return get_or_create_editor(file, editor).connect(throwException = false)
    }

    override fun close_file(file: File) {
        project.getEditor(file.absolutePath)?.dispose()
        project.removeEditor(file.absolutePath)
    }

    override fun dispose() {
        project.dispose()
    }

    private fun toolchain_installed(toolchain_id: String): Boolean =
        toolchain_contributions.installed().any { it.id == toolchain_id }
}

class guest_lsp_stream_connection_provider(
    private val command_provider: () -> List<String>,
    private val working_dir: File,
    private val path: String,
    private val extra_environment: Map<String, String>
) : StreamConnectionProvider {

    private var process: Process? = null
    private var session_id: String? = null

    override val inputStream: java.io.InputStream
        get() = require_process().inputStream

    override val outputStream: java.io.OutputStream
        get() = require_process().outputStream

    override val isClosed: Boolean
        get() = process?.isAlive != true

    override fun start() {
        if (process?.isAlive == true) return
        val argv = command_provider()
        require(argv.isNotEmpty()) { "语言服务启动命令为空" }
        val id = new_guest_session_id()
        val session_environment = LinkedHashMap(extra_environment).apply {
            put(guest_session_id_key, id)
        }
        val paths = com.jmwl.gostudio.toolchain.toolchain_runtime_provider.paths()
        val runner = proot_process_runner(paths, path)
        val command = proot_process_runner.exec_command(argv.first(), argv.drop(1))
        process = runner.start(
            command = command,
            working_dir = working_dir.absolutePath,
            extra_environment = session_environment
        )
        session_id = id
    }

    override fun close() {
        val running = process ?: return
        stop_guest_session(running, session_id ?: "", running.outputStream)
        process = null
        session_id = null
    }

    private fun require_process(): Process =
        requireNotNull(process) { "语言服务进程尚未启动" }
}
