package com.jmwl.gostudio.activity

import com.jmwl.gostudio.editor.session.editor_activity_state
import com.jmwl.gostudio.editor.session.editor_open_tab
import com.jmwl.gostudio.editor.session.editor_pending_action
import com.jmwl.gostudio.editor.tabs.find_dirty_closable_tab_index
import com.jmwl.gostudio.editor.tabs.find_dirty_tab_index
import com.jmwl.gostudio.editor.tabs.ordered_pinned_first_tabs
import com.jmwl.gostudio.editor.tabs.pinned_tab_paths
import com.jmwl.gostudio.editor.tabs.pinned_tabs
import com.jmwl.gostudio.editor.tabs.remaining_tabs_after_close_others
import com.jmwl.gostudio.editor.settings.*
import com.jmwl.gostudio.editor.settings.editor_session_tab
import com.jmwl.gostudio.editor.settings.load_editor_session
import com.jmwl.gostudio.editor.settings.save_editor_session
import com.jmwl.gostudio.editor.model.*
import com.jmwl.gostudio.editor.core.*

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.jmwl.gostudio.ui.dialogs.editor.editor_create_file_template
import com.jmwl.gostudio.ui.toast.app_toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.doOnLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.toolchain.proot_manager
import com.jmwl.gostudio.toolchain.toolchain_manager
import com.jmwl.gostudio.toolchain.toolchain_runtime_provider
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.plugins.host.ai_entry_action
import com.jmwl.gostudio.plugins.host.ai_entry_route_of
import com.jmwl.gostudio.plugins.host.ai_entry_visible
import com.jmwl.gostudio.plugins.host.assistant_registry
import com.jmwl.gostudio.plugins.host.editor_action_dispatcher
import com.jmwl.gostudio.plugins.host.editor_file_opener
import com.jmwl.gostudio.plugins.host.editor_plugin_events
import com.jmwl.gostudio.plugins.host.editor_project_holder
import com.jmwl.gostudio.plugins.host.editor_task_store
import com.jmwl.gostudio.plugins.host.line_column_of
import com.jmwl.gostudio.plugins.host.locate_symbol
import com.jmwl.gostudio.plugins.host.plugin_command_launcher
import com.jmwl.gostudio.plugins.host.run_menu_command
import com.jmwl.gostudio.project.detected_project
import com.jmwl.gostudio.project.project_build_config
import com.jmwl.gostudio.project.project_detector
import com.jmwl.gostudio.project.project_ide_config
import com.jmwl.gostudio.project.project_kind
import com.jmwl.gostudio.project.project_kind_resolver
import com.jmwl.gostudio.project.project_manager
import com.jmwl.gostudio.project.project_text_search
import com.jmwl.gostudio.lsp.gopls.gopls_lsp_project
import com.jmwl.gostudio.lsp.gopls.translation.gopls_translation_settings
import com.jmwl.gostudio.lsp.gopls.apply_code_action
import com.jmwl.gostudio.lsp.gopls.current_diagnostics
import com.jmwl.gostudio.lsp.gopls.is_hover_available
import com.jmwl.gostudio.lsp.gopls.on_diagnostics_published
import com.jmwl.gostudio.lsp.gopls.warm_up_analysis
import com.jmwl.gostudio.lsp.gopls.request_code_actions
import com.jmwl.gostudio.lsp.gopls.request_definition
import com.jmwl.gostudio.lsp.gopls.request_organize_imports
import com.jmwl.gostudio.lsp.gopls.request_references
import com.jmwl.gostudio.lsp.gopls.request_rename
import com.jmwl.gostudio.lsp.gopls.request_hover
import com.jmwl.gostudio.lsp.gopls_lsp_project_handle
import com.jmwl.gostudio.lsp.language_lsp_manager
import com.jmwl.gostudio.editor.theme.editor_theme_manager
import com.jmwl.gostudio.ui.dialogs.editor.editor_exit_confirm_dialog
import com.jmwl.gostudio.ui.dialogs.editor.editor_rename_dialog
import com.jmwl.gostudio.ui.dialogs.editor.editor_unsaved_file_dialog
import com.jmwl.gostudio.ui.screens.editor.*
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.gostudio_application
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.lsp.editor.LspLanguage
import io.github.rosemoe.sora.lsp.editor.LspEditorStatus
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

class editor_activity : ComponentActivity() {
    private lateinit var project_dir: File
    private lateinit var editor: CodeEditor
    private val state = editor_activity_state()
    private val recreation_marker = Any()
    private val output_panel_state = editor_output_panel_state()
    private lateinit var detected_project_info: detected_project
    private var applying_editor_content = false
    private var editor_recovery_job: Job? = null
    private var current_textmate_scope: String? = null
    private var block_hint_job: Job? = null
    private var go_build_job: Job? = null
    private var go_run_job: Job? = null
    private var cross_compile_job: Job? = null
    private val compile_dialog_state = editor_compile_dialog_state()
    private var pending_export: Pair<File, String>? = null
    private var file_tree_job: Job? = null
    /** 克隆的项目打开后自动执行一次 go mod tidy（见 initialize_project） */
    private var pending_auto_tidy = false
    private var pending_open_file: Pair<String, String?>? = null
    private var file_opener_registration = 0L
    /** 项目文件监听：终端(proot)里 git pull / touch / rm 等外部变更自动刷新文件树与打开的 tab */
    private var project_watcher: editor_file_watcher? = null
    private var textmate_prewarm_started = false
    private var language_connect_job: Job? = null
    private var language_reset_job: Job? = null
    private var gopls_warmup_job: Job? = null
    private val gopls_skipped_files = mutableSetOf<String>()

    /** 跳转定义进行中（请求 gopls 时短暂置 true，避免重复点击） */
    private val _goto_in_progress = MutableStateFlow(false)
    private var rename_request by mutableStateOf<String?>(null)
    private var rename_in_progress = false
    val goto_in_progress: kotlinx.coroutines.flow.StateFlow<Boolean> = _goto_in_progress

    /** 当前文件代码结构符号（gopls 优先，正则兜底；见 refresh_structure_symbols） */
    private var structure_symbols by mutableStateOf(emptyList<com.jmwl.gostudio.editor.core.editor_outline_symbol>())
    private var structure_job: Job? = null

    /** 当前文件的 gopls 诊断（问题页签 + 诊断弹层数据源） */
    private var file_diagnostics by mutableStateOf(emptyList<com.jmwl.gostudio.lsp.gopls.gopls_diagnostic>())
    private var diagnostics_job: Job? = null
    private var diagnostics_subscription: (() -> Unit)? = null
    /** 诊断详情弹层状态 */
    private var sheet_diagnostic by mutableStateOf<com.jmwl.gostudio.lsp.gopls.gopls_diagnostic?>(null)
    private var sheet_actions by mutableStateOf(emptyList<com.jmwl.gostudio.lsp.gopls.gopls_code_action>())
    private var sheet_actions_loading by mutableStateOf(false)
    private var sheet_actions_job: Job? = null
    private val quick_fix_controller: com.jmwl.gostudio.ui.screens.editor.editor_quick_fix_controller by lazy {
        com.jmwl.gostudio.ui.screens.editor.editor_quick_fix_controller(
            scope = lifecycleScope,
            line_diagnostics = { line -> file_diagnostics.filter { it.line == line } },
            request_actions = { target, line ->
                val project = go_lsp_project()
                val path = state.current_file_path
                if (project == null || path == null) {
                    emptyList()
                } else {
                    project.request_code_actions(active_lsp_file() ?: File(path), target, line, quick_fix_only = true)
                }
            },
            on_ready = { diagnostic, actions ->
                sheet_diagnostic = diagnostic
                sheet_actions = actions
                sheet_actions_loading = false
            }
        )
    }
    private var hover_sheet_open by mutableStateOf(false)
    private var hover_detail by mutableStateOf<com.jmwl.gostudio.lsp.gopls.gopls_hover_detail?>(null)
    private var hover_detail_loading by mutableStateOf(false)
    private var hover_detail_error by mutableStateOf<String?>(null)
    private var hover_references by mutableStateOf<List<com.jmwl.gostudio.ui.screens.editor.editor_reference_row>?>(null)
    private var hover_references_loading by mutableStateOf(false)
    private var hover_detail_job: Job? = null

    private var log_dock_open_trigger by mutableStateOf(0)
    /** 内置命令「项目配置」/「Markdown 预览」经派发器打开编辑器内的全屏页/切换模式 */
    private var project_config_open_trigger by mutableStateOf(0)
    private var markdown_preview_toggle_trigger by mutableStateOf(0)
    /** 菜单上下文与运行按钮的项目类型（project_kind_resolver 判定结果） */
    private var editor_menu_project_kind: String = "go"
    private var editor_project_kind: com.jmwl.gostudio.pluginruntime.project_kind_def? = null

    private val own_snapshot_provider = { current_editor_state() }
    private val own_diagnostics_provider: suspend (String?) -> com.jmwl.gostudio.plugins.host.editor_diagnostics_snapshot? =
        { path -> current_editor_diagnostics(path) }

    private val file_tree_children_cache = mutableMapOf<String, List<editor_file_node>>()
    private lateinit var search_controller: editor_search_controller
    private lateinit var tab_lifecycle: editor_tab_lifecycle
    private val import_editor_font_launcher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            import_editor_font_from_uri(uri)
        }
    }
    private val terminal_run_launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            result.data?.getStringExtra(terminal_activity.EXTRA_OPEN_LINE)?.let { open_log_position(it) }
        }
    }

    /** Android 9 及以下导出到公共 Download 需要写存储权限；授权后补做挂起的导出。 */
    private val storage_permission_launcher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pending_export
        pending_export = null
        if (pending == null) return@registerForActivityResult
        val (file, name) = pending
        if (granted) {
            export_compiled_binary_to_downloads(file, name)
        } else {
            compile_dialog_state.append(
                "未授予存储权限，已取消导出（文件仍保存在 ${file.absolutePath}）",
                editor_output_line_level.WARNING
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val project_path = intent.getStringExtra("project_path") ?: ""
        val project_name = intent.getStringExtra("project_name")
            ?: File(project_path).name.ifBlank { "项目" }

        project_dir = File(project_path)
        pending_auto_tidy = intent.getBooleanExtra("auto_tidy", false)
        intent.getStringExtra("open_file_path")?.let { path ->
            pending_open_file = path to intent.getStringExtra("open_file_symbol")
        }
        file_opener_registration = editor_file_opener.register { file, symbol ->
            open_file_at_symbol(file, symbol)
        }
        state.project_name = project_name.ifBlank { project_dir.name.ifBlank { "项目" } }
        state.expanded_paths = setOf(project_dir.absolutePath)
        state.project_exists = project_dir.exists() && project_dir.isDirectory
        detected_project_info = project_detector.detect_project(project_dir.absolutePath)
        append_detected_project_log()
        editor_project_kind = project_kind_resolver.resolve(
            project_dir,
            project_manager.read_project_template(project_dir.absolutePath)
        )
        editor_menu_project_kind = editor_project_kind?.id ?: project_kind_resolver.default_kind_id
        editor_action_dispatcher.attach { key, args ->
            withContext(Dispatchers.Main) { run_editor_command(key, args) }
        }
        editor_action_dispatcher.attach_save_open_files { save_dirty_open_files(show_toast = false) }
        com.jmwl.gostudio.plugins.host.builtin_go_lsp.stderr_sink = { line ->
            val message = clean_gopls_log_line(line)
            if (message != null) {
                lifecycleScope.launch(Dispatchers.Main) { output_panel_state.append_log("gopls: $message") }
            }
        }
        val project_handle = ProjectHandle(
            root = project_dir,
            name = state.project_name,
            kind = editor_menu_project_kind
        )
        editor_project_holder.current = project_handle
        com.jmwl.gostudio.plugins.host.editor_project_state.update(
            this,
            project_dir,
            plugin_build = editor_project_kind?.actions?.containsKey("build") == true
        )
        if (lastCustomNonConfigurationInstance == null) {
            editor_plugin_events.project_opened(project_handle)
        }
        state.editor_settings = load_editor_settings(this)
        tab_lifecycle = create_tab_lifecycle()
        editor = create_code_editor()
        prewarm_textmate_languages()
        search_controller = editor_search_controller(
            editor = editor,
            can_search = { state.current_file_path != null },
            can_replace = { state.current_file_path != null && !state.read_only }
        )

        enableEdgeToEdge()
        setContent {
            app_theme_provider {
                editor_activity_content()
            }
        }
        project_watcher = editor_file_watcher(lifecycleScope) { changed_files, tree_dirs ->
            handle_external_file_changes(changed_files, tree_dirs)
        }.apply { start() }
        com.jmwl.gostudio.plugins.host.editor_state_holder.snapshot_provider = own_snapshot_provider
        com.jmwl.gostudio.plugins.host.editor_state_holder.diagnostics_provider = own_diagnostics_provider
        initialize_project()
    }

    override fun onPause() {
        super.onPause()
        editor_recovery_job?.cancel()
        flush_editor_recovery_drafts()
    }

    override fun onStop() {
        super.onStop()
        persist_editor_session()
    }

    override fun onResume() {
        super.onResume()
        editor_file_opener.dispatch_pending()
        // 从全局设置改完编辑器配置返回后，重载让设置即时生效
        val latest = load_editor_settings(this)
        if (latest != state.editor_settings) {
            state.editor_settings = latest
            apply_editor_settings(latest)
        }
    }

    override fun onRetainCustomNonConfigurationInstance(): Any = recreation_marker

    override fun onDestroy() {
        editor_action_dispatcher.detach()
        editor_project_holder.current?.let { handle ->
            if (!isChangingConfigurations) {
                editor_plugin_events.project_closed(handle)
            }
            editor_project_holder.current = null
        }
        val holder = com.jmwl.gostudio.plugins.host.editor_state_holder
        if (holder.snapshot_provider === own_snapshot_provider &&
            holder.diagnostics_provider === own_diagnostics_provider
        ) {
            holder.clear()
        }
        if (!isChangingConfigurations) {
            com.jmwl.gostudio.plugins.host.editor_project_state.clear(this)
        }
        editor_file_opener.unregister(file_opener_registration, isChangingConfigurations)
        diagnostics_subscription?.invoke()
        diagnostics_subscription = null
        editor_recovery_job?.cancel()
        flush_editor_recovery_drafts()
        persist_editor_session()
        block_hint_job?.cancel()
        go_build_job?.cancel()
        go_run_job?.cancel()
        file_tree_job?.cancel()
        project_watcher?.stop()
        project_watcher = null
        language_connect_job?.cancel()
        language_lsp_manager.dispose_project_now(project_dir)
        val tab_editors = state.open_tabs.mapNotNull { tab -> tab.editor }.toSet()
        state.open_tabs.toList().forEach { tab -> release_tab_editor(tab) }
        if (::editor.isInitialized && editor !in tab_editors) {
            runCatching { editor.setText("") }
            runCatching { editor.release() }
        }
        super.onDestroy()
    }

    private fun append_detected_project_log() {
        when (detected_project_info.kind) {
            project_kind.GO -> {
                detected_project_info.build_file_path?.let { path ->
                    output_panel_state.append_log("go.mod: $path")
                }
                detected_project_info.build_dir?.let { path ->
                    output_panel_state.append_log("输出目录: $path")
                }
            }
            project_kind.UNKNOWN -> {
                output_panel_state.append_log("未识别到项目（缺少 go.mod）", editor_output_line_level.WARNING)
            }
        }
    }

    @Composable
    private fun editor_activity_content() {
        val colors = app_theme_provider.colors

        BackHandler(enabled = true) {
            when {
                state.show_unsaved_dialog -> Unit
                state.show_exit_dialog -> state.show_exit_dialog = false
                else -> request_close_editor()
            }
        }

        LaunchedEffect(colors) {
            apply_colors_to_open_editors()
        }

        LaunchedEffect(Unit) {
            editor_theme_manager.version.collect {
                apply_colors_to_open_editors()
            }
        }

        LaunchedEffect(state.read_only, state.open_tabs.size) {
            open_editors().forEach { tab_editor -> tab_editor.isEditable = !state.read_only }
        }

        val plugin_tasks by editor_task_store.active.collectAsState()
        val plugin_task_running = plugin_tasks.any { it.project_root == project_dir.absolutePath }

        // 代码结构符号：打开文件时刷新（编辑中由 handle_editor_content_changed 防抖触发）
        LaunchedEffect(state.current_file_path) {
            refresh_structure_symbols()
            schedule_diagnostics_refresh()
        }

        editor_screen(
            project_name = state.project_name,
            project_root_path = project_dir.absolutePath,
            editor = editor,
            current_file_name = state.current_file_name,
            // 光标状态以 provider/StateFlow 下传，在叶子组件里读取，
            // 避免每次光标移动重组整个 editor_screen（见 editor_screen 注释）
            cursor_line_provider = { state.cursor_line },
            cursor_column_provider = { state.cursor_column },
            cursor_selected_provider = { state.cursor_selected },
            has_changes = state.has_changes,
            loading = state.loading,
            read_only = state.read_only,
            can_undo = state.can_undo,
            can_redo = state.can_redo,
            file_nodes = state.file_nodes,
            expanded_paths = state.expanded_paths,
            file_tree_loading = state.file_tree_loading,
            project_exists = state.project_exists,
            has_open_file = state.current_file_path != null,
            tabs = state.open_tabs.map { tab ->
                editor_tab_item(
                    path = tab.file_path,
                    title = tab.file_name,
                    has_changes = tab.has_changes,
                    pinned = tab.pinned
                )
            },
            selected_tab_path = state.current_file_path,
            toolbar_visible = state.toolbar_visible,
            output_panel_state = output_panel_state,
            terminal_cwd = project_dir.takeIf { it.isDirectory }?.absolutePath
                ?: toolchain_runtime_provider.paths().home_dir.absolutePath,
            terminal_extra_environment = if (project_dir.isDirectory) {
                toolchain_manager.project_environment(project_dir.absolutePath).environment
            } else {
                emptyMap()
            },
            on_toggle_toolbar = { state.toolbar_visible = !state.toolbar_visible },
            on_project_config_apply = { config, on_result -> apply_project_config(config, on_result) },
            on_project_config_compile = { config -> compile_project_from_config(config) },
            on_compile_cancel = { cross_compile_job?.cancel() },
            compile_dialog_state = compile_dialog_state,
            is_app_project = File(project_dir, "layout.xml").isFile,
            on_select_tab = { path -> request_select_tab(path) },
            on_pin_tab = { path -> toggle_pin_tab(path) },
            on_close_tab = { path -> request_close_tab(path) },
            on_close_other_tabs = { path -> request_close_other_tabs(path) },
            on_close_all_tabs = { request_close_all_tabs() },
            on_reorder_tabs = { paths -> reorder_tabs(paths) },
            on_build = { handle_build_button_click() },
            on_run = { run_project_run_action() },
            can_go_back = can_go_back,
            on_go_back = { navigate_back() },
            on_save = { request_save_file() },
            on_format = { format_current_file() },
            on_toggle_call_args = { toggle_call_args_multiline() },
            on_toggle_read_only = { toggle_read_only() },
            on_undo = { undo() },
            on_redo = { redo() },
            on_search_change = { query, match_case, whole_word, regex ->
                update_search(query, match_case, whole_word, regex)
            },
            on_search_previous = { goto_search_result(forward = false) },
            on_search_next = { goto_search_result(forward = true) },
            on_replace_current = { replacement -> replace_current_match(replacement) },
            on_replace_all = { replacement -> replace_all_matches(replacement) },
            on_clear_search = { clear_search() },
            on_insert_symbol = { symbol -> insert_symbol(symbol) },
            on_move_cursor = { direction -> move_cursor_direction(direction) },
            on_toggle_comment = { toggle_line_comment() },
            // 符号栏自定义内容来自编辑器设置（onResume 重载后自动生效）
            symbol_bar_symbols = state.editor_settings.symbol_bar_symbols,
            symbol_bar_snippets = state.editor_settings.symbol_bar_snippets,
            on_ai_fix_diagnostics = { ai_fix_all_diagnostics() },
            on_create_file = { parent_path, name, template -> create_project_file(parent_path, name, template) },
            on_create_folder = { parent_path, name -> create_project_folder(parent_path, name) },
            on_refresh_files = { path -> refresh_file_tree(path) },
            on_rename_file_tree_node = { path, new_name -> rename_project_entry(path, new_name) },
            on_delete_file_tree_node = { path -> delete_project_entry(path) },
            on_directory_click = { path -> toggle_directory(path) },
            on_file_click = { path -> request_open_file(path) },
            on_file_position_click = { path, line, column -> open_file_at(path, line, column) },
            on_log_line_click = { text -> open_log_position(text) },
            structure_file_name = state.current_file_path?.let { File(it).name },
            structure_symbols = structure_symbols,
            on_structure_navigate = { line -> navigate_to_structure_line(line) },
            on_project_search = { keyword, options -> search_project(keyword, options) },
            file_diagnostics = file_diagnostics,
            on_diagnostic_click = { diagnostic -> open_diagnostic_sheet(diagnostic) },
            log_dock_open_trigger = log_dock_open_trigger,
            plugin_task_running = plugin_task_running,
            on_stop_plugin_tasks = { stop_plugin_tasks() },
            menu_project_kind = editor_menu_project_kind,
            project_kind = editor_project_kind,
            project_config_open_trigger = project_config_open_trigger,
            markdown_preview_toggle_trigger = markdown_preview_toggle_trigger
        )

        // 诊断详情弹层（问题页签点击条目打开）
        sheet_diagnostic?.let { diagnostic ->
            BackHandler { sheet_diagnostic = null }
            com.jmwl.gostudio.ui.screens.editor.editor_diagnostic_sheet(
                diagnostic = diagnostic,
                actions = sheet_actions,
                actions_loading = sheet_actions_loading,
                on_apply_action = { action -> apply_diagnostic_action(action) },
                on_dismiss = {
                    sheet_diagnostic = null
                    quick_fix_controller.recheck()
                }
            )
        }

        // 符号详情弹层（长按工具栏「详情」打开）
        if (hover_sheet_open) {
            BackHandler { hover_sheet_open = false }
            com.jmwl.gostudio.ui.screens.editor.editor_hover_detail_sheet(
                detail = hover_detail,
                loading = hover_detail_loading,
                error = hover_detail_error,
                on_dismiss = { hover_sheet_open = false },
                references = hover_references,
                references_loading = hover_references_loading,
                can_find_references = hover_detail != null,
                on_find_references = { find_references() },
                on_open_reference = { reference ->
                    hover_sheet_open = false
                    open_file_at(reference.file_path, reference.line - 1, reference.column)
                }
            )
        }

        if (state.show_exit_dialog) {
            editor_exit_confirm_dialog(
                on_confirm = { confirm_close_editor() },
                on_cancel = { state.show_exit_dialog = false }
            )
        }

        rename_request?.let { current_name ->
            editor_rename_dialog(
                current_name = current_name,
                on_confirm = { new_name ->
                    rename_request = null
                    perform_rename(new_name)
                },
                on_dismiss = { rename_request = null }
            )
        }

        if (state.show_unsaved_dialog) {
            editor_unsaved_file_dialog(
                file_name = state.current_file_name,
                on_save = { save_pending_action() },
                on_discard = { discard_pending_action() },
                on_cancel = {
                    state.show_unsaved_dialog = false
                    state.pending_action = null
                }
            )
        }
    }

    private fun create_tab_lifecycle(): editor_tab_lifecycle {
        return editor_tab_lifecycle(
            context = this,
            settings = { state.editor_settings },
            create_textmate_language = { file_path -> create_configured_textmate_language(file_path) },
            with_applying_content = { action -> with_applying_editor_content(action) },
            on_content_changed = { handle_editor_content_changed() },
            on_selection_changed = { changed_editor -> handle_editor_selection_changed(changed_editor) },
            current_comment_action = { current_line_comment_action() },
            on_toggle_comment = { toggle_line_comment() },
            can_toggle_block_comment = { current_block_comment_tokens() != null },
            on_toggle_block_comment = { toggle_block_comment() },
            on_ai_action = { action, selection -> handle_ai_action_from_editor(action, selection) },
            can_show_ai = {
                ai_entry_visible(ai_entry_action.selection, assistant_registry.default())
            },
            can_show_details = { can_request_hover_details() },
            on_show_details = { open_hover_detail_sheet() },
            can_show_goto = {
                val path = state.current_file_path
                path != null && current_file_language_id() == "go" && go_lsp_project() != null
            },
            on_goto_definition = { goto_definition() },
            can_show_rename = {
                val path = state.current_file_path
                path != null && active_tab()?.locked != true &&
                    current_file_language_id() == "go" && go_lsp_project() != null
            },
            on_rename = { rename_symbol() },
            initial_styles_timeout_ms = initial_editor_styles_timeout_ms
        )
    }

    /** 当前文件的语言 id(未登记返回 null = 纯文本) */
    private fun current_file_language_id(): String? {
        val name = state.current_file_path?.let { File(it).name } ?: return null
        return com.jmwl.gostudio.plugins.host.language_registry_host.language_for(name)?.id
    }

    /** 当前项目的 gopls 实例(由内置语言工厂创建;仅 Go 专属功能使用) */
    private fun go_lsp_project(): gopls_lsp_project? =
        com.jmwl.gostudio.plugins.host.builtin_go_lsp.of(project_dir)

    /** 长按工具栏「详情」按钮可见性：当前文件语言是 Go 且 gopls 已连接且 hover 设置开启。 */
    private fun find_references() {
        val project = go_lsp_project() ?: return
        val path = state.current_file_path ?: return
        val cursor = editor.cursor
        val char_index = if (cursor.isSelected && cursor.right().index > cursor.left().index) {
            (cursor.left().index + cursor.right().index) / 2
        } else {
            cursor.left().index
        }
        val position = editor.text.getIndexer().getCharPosition(char_index)
        hover_references = null
        hover_references_loading = true
        lifecycleScope.launch {
            try {
                val rows = withContext(Dispatchers.IO) {
                    val outcome = project.request_references(active_lsp_file() ?: File(path), editor, position.line, position.column)
                    val found = outcome.references ?: throw IllegalStateException(outcome.error ?: "查找引用失败")
                    com.jmwl.gostudio.ui.screens.editor.editor_reference_rows(found.take(200)) { file, line ->
                        File(file).useLines { lines -> lines.elementAtOrNull(line) }
                    }
                }
                hover_references = rows
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app_toast.show(this@editor_activity, e.message ?: "查找引用失败", app_toast.LENGTH_SHORT)
            } finally {
                hover_references_loading = false
            }
        }
    }

    private fun can_request_hover_details(): Boolean {
        val path = state.current_file_path ?: return false
        if (current_file_language_id() != "go") return false
        if (!state.editor_settings.gopls_hover) return false
        val project = go_lsp_project() ?: return false
        return project.is_hover_available(active_lsp_file() ?: File(path))
    }

    /** 打开符号详情弹层：取当前选区（或光标）中点请求 gopls hover，结果交给底部弹窗。 */
    private fun open_hover_detail_sheet() {
        val project = go_lsp_project() ?: run {
            app_toast.show(this, "gopls 未就绪", app_toast.LENGTH_SHORT)
            return
        }
        val path = state.current_file_path ?: return
        if (current_file_language_id() != "go") return
        if (!::editor.isInitialized) return

        // 选区中点落在符号内部；无选区时用光标位置
        val cursor = editor.cursor
        val char_index = if (cursor.isSelected && cursor.right().index > cursor.left().index) {
            (cursor.left().index + cursor.right().index) / 2
        } else {
            cursor.left().index
        }
        val position = editor.text.getIndexer().getCharPosition(char_index)

        hover_sheet_open = true
        hover_detail_loading = true
        hover_detail = null
        hover_detail_error = null
        hover_references = null
        hover_references_loading = false
        hover_detail_job?.cancel()
        hover_detail_job = lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    project.request_hover(active_lsp_file() ?: File(path), editor, position.line, position.column)
                }
                hover_detail_loading = false
                if (result == null) {
                    hover_detail_error = "未找到该位置的符号详情"
                } else {
                    hover_detail = result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                hover_detail_loading = false
                hover_detail_error = "查询失败: ${e.message}"
            }
        }
    }

    /** 编辑器选区「问 AI」：默认助手声明了 explain 就派发给插件命令 */
    private fun handle_ai_action_from_editor(action: String, selection: String) {
        val route = ai_entry_route_of(ai_entry_action.selection, assistant_registry.default()) ?: return
        lifecycleScope.launch {
            val launched = plugin_command_launcher.launch(
                route.owner,
                route.command_id,
                editor_project_holder.current,
                state.current_file_path,
                mapOf("source" to "selection")
            )
            if (!launched) {
                app_toast.show(this@editor_activity, "AI 助手未就绪", app_toast.LENGTH_SHORT)
            }
        }
    }

    /** 错误面板「AI 修复」：默认助手声明了 fix 就派发给插件命令 */
    private fun ai_fix_all_diagnostics() {
        val route = ai_entry_route_of(ai_entry_action.diagnostics, assistant_registry.default()) ?: return
        lifecycleScope.launch {
            val launched = plugin_command_launcher.launch(
                route.owner,
                route.command_id,
                editor_project_holder.current,
                state.current_file_path,
                mapOf("source" to "diagnostics")
            )
            if (!launched) {
                app_toast.show(this@editor_activity, "AI 助手未就绪", app_toast.LENGTH_SHORT)
            }
        }
    }

    private fun create_code_editor(): CodeEditor {
        return tab_lifecycle.create_editor(null)
    }

    private fun create_tab_editor(file_path: String?): CodeEditor {
        return tab_lifecycle.create_editor(file_path)
    }

    private fun with_applying_editor_content(action: () -> Unit) {
        applying_editor_content = true
        try {
            action()
        } finally {
            applying_editor_content = false
        }
    }

    private fun handle_editor_content_changed() {
        if (!applying_editor_content) {
            capture_active_tab_state()
            active_tab()?.has_changes = true
            state.has_changes = true
            schedule_editor_recovery_persist()
        }
        update_history_state()
        schedule_block_end_hints_update()
        schedule_structure_refresh()
        schedule_diagnostics_refresh()
    }

    private fun handle_editor_selection_changed(changed_editor: CodeEditor) {
        val line = changed_editor.cursor.leftLine
        val column = changed_editor.cursor.leftColumn
        state.cursor_line = line + 1
        state.cursor_column = column + 1
        state.cursor_selected = changed_editor.cursor.isSelected

        active_tab()?.let { tab ->
            tab.cursor_line = line
            tab.cursor_column = column
        }
        if (changed_editor === editor) quick_fix_controller.attach(changed_editor)
    }

    private fun update_editor_settings(settings: editor_settings_state) {
        apply_editor_settings(settings)
    }

    private fun apply_editor_settings(settings: editor_settings_state) {
        val language_settings_changed = state.editor_settings.gopls_enabled != settings.gopls_enabled ||
            state.editor_settings.gopls_completion != settings.gopls_completion ||
            state.editor_settings.gopls_signature_help != settings.gopls_signature_help ||
            state.editor_settings.gopls_document_highlight != settings.gopls_document_highlight ||
            state.editor_settings.gopls_formatting != settings.gopls_formatting ||
            state.editor_settings.gopls_hover != settings.gopls_hover
        state.editor_settings = settings
        save_editor_settings(this, settings)
        com.jmwl.gostudio.plugins.host.builtin_go_lsp.update_translation_settings(
            project_dir,
            gopls_translation_settings(
                enabled = settings.gopls_translate_documentation,
                endpoint = settings.gopls_translation_endpoint,
                backend_api_key = settings.gopls_translation_api_key
            )
        )
        if (language_settings_changed) {
            reset_language_service()
        }
        open_editors().forEach { tab_editor ->
            apply_editor_behavior_settings(
                context = this,
                editor = tab_editor,
                settings = settings,
                file_path = state.open_tabs.firstOrNull { tab -> tab.editor == tab_editor }?.file_path ?: state.current_file_path,
                current_language = current_textmate_language(tab_editor)
            )
            tab_editor.invalidate()
        }
        schedule_block_end_hints_update()
    }

    private fun open_editors(): List<CodeEditor> {
        return (state.open_tabs.mapNotNull { tab -> tab.editor } + listOfNotNull(if (::editor.isInitialized) editor else null))
            .distinct()
    }

    private fun apply_colors_to_open_editors() {
        open_editors().forEach { tab_editor ->
            apply_editor_colors(this, tab_editor)
            tab_editor.invalidate()
        }
    }

    private fun apply_current_editor_behavior_settings(target: CodeEditor, settings: editor_settings_state) {
        apply_editor_behavior_settings(
            context = this,
            editor = target,
            settings = settings,
            file_path = state.current_file_path,
            current_language = current_textmate_language(target)
        )
    }

    private fun request_import_editor_font() {
        import_editor_font_launcher.launch("font/*")
    }

    private fun apply_project_config(config: project_ide_config, on_result: (String?) -> Unit) {
        lifecycleScope.launch {
            val previous = withContext(Dispatchers.IO) {
                project_manager.read_project_ide_config(project_dir.absolutePath)
            }
            val result = withContext(Dispatchers.IO) {
                project_manager.save_project_ide_config(project_dir.absolutePath, config)
            }
            result.onSuccess {
                on_result(null)
                if (previous.build != config.build || previous.go_version != config.go_version) {
                    reset_language_service()
                }
            }
            result.onFailure { error ->
                on_result(error.message ?: "项目配置保存失败")
                app_toast.show(this@editor_activity, "项目配置保存失败: ${error.message}", app_toast.LENGTH_LONG)
            }
        }
    }

    /**
     * 给构建环境叠加项目配置的交叉编译目标（GOOS/GOARCH）。
     * 运行/打包 App 的流程不要调用：产物必须能在本机直接执行。
     */
    private fun cross_compile_environment(
        base: Map<String, String>,
        build: project_build_config
    ): Map<String, String> {
        return base + mapOf(
            "GOOS" to build.goos,
            "GOARCH" to build.goarch
        )
    }

    /**
     * 项目配置页「编译」：按面板当前配置交叉编译，
     * 日志写入编译弹窗，产物自动导出到公共 Download/gostudio。
     */
    private fun compile_project_from_config(config: project_ide_config) {
        if (detected_project_info.kind != project_kind.GO) {
            app_toast.show(this, "当前项目不是 Go 项目", app_toast.LENGTH_SHORT)
            return
        }
        if (go_build_job?.isActive == true || go_run_job?.isActive == true || cross_compile_job?.isActive == true) {
            app_toast.show(this, "任务正在运行中", app_toast.LENGTH_SHORT)
            return
        }
        val project_environment = toolchain_manager.project_environment(project_dir.absolutePath)
        if (project_environment.missing.isNotEmpty()) {
            app_toast.show(this, project_environment.missing.joinToString("；"), app_toast.LENGTH_LONG)
            return
        }
        val goos = config.build.goos
        val goarch = config.build.goarch
        val exe_suffix = if (goos == "windows") ".exe" else ""
        cross_compile_job = lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                project_manager.save_project_ide_config(project_dir.absolutePath, config)
            }
            if (!save_dirty_open_files(show_toast = false)) {
                app_toast.show(this@editor_activity, "编译取消，文件保存失败", app_toast.LENGTH_SHORT)
                return@launch
            }
            compile_dialog_state.show()
            compile_dialog_state.append("正在编译... 目标平台 $goos/$goarch", editor_output_line_level.INFO)
            val bin_dir = File(project_dir, "bin").apply { mkdirs() }
            val bin_file = File(bin_dir, "${project_dir.name}-$goos-$goarch$exe_suffix")
            val success = try {
                proot_manager.execute_command_with_environment(
                    command = build_go_build_command(config.build) +
                        " -o " + shell_quote(bin_file.absolutePath) + " " + shell_quote(config.build.run_entry),
                    working_dir = project_dir.absolutePath,
                    extra_environment = cross_compile_environment(project_environment.environment, config.build),
                    on_log = { line -> compile_dialog_state.append(line, output_level_for_line(line)) }
                )
            } catch (_: CancellationException) {
                compile_dialog_state.append("编译已停止", editor_output_line_level.WARNING)
                return@launch
            } finally {
                compile_dialog_state.finish()
            }

            if (success) {
                compile_dialog_state.append(
                    "编译完成: ${bin_file.relativeToOrSelf(project_dir)} (${bin_file.length() / 1024}KB)",
                    editor_output_line_level.SUCCESS
                )
                export_compiled_binary(bin_file)
            } else {
                compile_dialog_state.append("编译失败", editor_output_line_level.ERROR)
            }
        }
    }

    /** 导出编译产物到公共 Download/gostudio；Android 9 及以下未授权时先申请权限再补导出。 */
    private fun export_compiled_binary(bin_file: File) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            pending_export = bin_file to bin_file.name
            compile_dialog_state.append("等待存储权限，用于导出到 Download/gostudio/bin", editor_output_line_level.INFO)
            storage_permission_launcher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        export_compiled_binary_to_downloads(bin_file, bin_file.name)
    }

    private fun export_compiled_binary_to_downloads(file: File, name: String) {
        com.jmwl.gostudio.runtime.build_exporter.export_to_downloads(this, file, name)
            .onSuccess { path ->
                compile_dialog_state.append("已导出: $path", editor_output_line_level.SUCCESS)
            }
            .onFailure { error ->
                compile_dialog_state.append(
                    "导出失败: ${error.message}（文件仍保存在 ${file.absolutePath}）",
                    editor_output_line_level.WARNING
                )
            }
    }

    private fun initialize_project() {
        reload_file_tree {
            lifecycleScope.launch {
                if (!state.project_exists) {
                    state.status_text = "项目不存在"
                    return@launch
                }

                prewarm_textmate_languages()
                restore_editor_session()
                sync_project_watcher_dirs()
                // 克隆进来的项目依赖还没拉过：会话恢复完立刻整理一次依赖
                if (pending_auto_tidy) {
                    pending_auto_tidy = false
                    run_go_mod_tidy(auto = true)
                }
                pending_open_file?.let { target ->
                    pending_open_file = null
                    open_file_at_symbol(target.first, target.second)
                }
            }
        }
    }

    /**
     * 打开的 tab 从磁盘同步内容（外部进程/AI 工具改盘后调用）：
     * 有未保存修改的 tab 不覆盖；同步后按需刷新文件树。
     */
    private fun reload_open_tabs_from_disk(changed_paths: List<String>, reload_tree: Boolean = true) {
        for (path in changed_paths) {
            val file = java.io.File(path)
            val tab = state.open_tabs.firstOrNull { java.io.File(it.file_path).absolutePath == file.absolutePath }
            if (tab != null) {
                runCatching {
                    val new_content = file.readText()
                    val tab_editor = tab.editor
                    if (tab_editor == null) {
                        tab.document.replace(0, tab.document.length, new_content)
                    } else {
                        // 编辑器与 tab.document 不是同一个 Content 实例，
                        // 外部工具（可视化设计器/AI）改盘后必须同步刷新当前编辑器。
                        val cursor_line = tab_editor.cursor.leftLine
                        val cursor_column = tab_editor.cursor.leftColumn
                        with_applying_editor_content {
                            tab_lifecycle.set_content(tab_editor, new_content)
                        }
                        val safe_line = cursor_line.coerceIn(0, (tab_editor.text.lineCount - 1).coerceAtLeast(0))
                        tab_editor.setSelection(
                            safe_line,
                            cursor_column.coerceIn(0, tab_editor.text.getColumnCount(safe_line))
                        )
                    }
                    tab.content = new_content
                    tab.has_changes = false
                    if (tab == active_tab()) {
                        state.content = new_content
                        state.has_changes = false
                        state.status_text = relative_project_path(project_dir, file)
                    }
                }
            }
        }
        // 刷新文件树
        if (reload_tree) reload_file_tree()
    }

    /** 外部（终端 git pull / touch / rm 等）改了项目文件：定向刷新文件树 + 同步被改的打开 tab。 */
    private fun handle_external_file_changes(changed_files: Set<String>, tree_dirs: Set<String>) {
        if (!state.project_exists) return
        if (tree_dirs.isNotEmpty()) refresh_file_tree_dirs(tree_dirs)
        if (changed_files.isNotEmpty()) {
            refresh_files_after_external_change(changed_files)
            editor_project_holder.current?.let { handle ->
                editor_plugin_events.files_changed(handle, changed_files.toList())
            }
        }
    }

    /**
     * 外部修改的打开 tab 从磁盘同步：有未保存修改的 tab 保留用户编辑不覆盖；
     * 磁盘内容与当前一致的（比如自己保存触发的事件）跳过，避免光标被无谓重置。
     */
    private fun refresh_files_after_external_change(changed_paths: Set<String>) {
        val refreshable = changed_paths.mapNotNull { path ->
            val canonical = File(path).absolutePath
            val tab = state.open_tabs.firstOrNull { File(it.file_path).absolutePath == canonical }
                ?: return@mapNotNull null
            if (tab.has_changes) return@mapNotNull null
            val disk = runCatching { File(canonical).readText() }.getOrNull() ?: return@mapNotNull null
            if (disk == tab.content) return@mapNotNull null
            canonical
        }
        if (refreshable.isNotEmpty()) reload_open_tabs_from_disk(refreshable, reload_tree = false)
    }

    /** 外部变更后定向重载：根目录与已展开目录重读磁盘，未展开目录仅失效缓存（下次展开时再读）。 */
    private fun refresh_file_tree_dirs(evented_dirs: Set<String>) {
        val root_path = project_dir.absolutePath
        evented_dirs.forEach { dir ->
            file_tree_children_cache.remove(dir)
            if (!File(dir).exists()) state.expanded_paths = state.expanded_paths - dir
        }
        val reload_targets = (evented_dirs + root_path)
            .filter { it == root_path || it in state.expanded_paths }
            .filter { File(it).isDirectory }
        if (reload_targets.isEmpty()) {
            state.file_nodes = build_lazy_visible_file_nodes(project_dir, state.expanded_paths, file_tree_children_cache)
            return
        }
        file_tree_job?.cancel()
        file_tree_job = lifecycleScope.launch {
            state.file_tree_loading = true
            val result = withContext(Dispatchers.IO) {
                runCatching { reload_targets.associateWith { load_file_tree_directory(File(it)) } }
            }
            state.file_tree_loading = false
            result.onSuccess { loaded ->
                file_tree_children_cache.putAll(loaded)
                state.file_nodes = build_lazy_visible_file_nodes(project_dir, state.expanded_paths, file_tree_children_cache)
                sync_project_watcher_dirs()
            }
        }
    }

    /** 文件树懒加载：只监听已缓存目录（根+已展开）与打开 tab 的父目录，随展开/开关 tab 增减。 */
    private fun sync_project_watcher_dirs() {
        val watcher = project_watcher ?: return
        if (!::project_dir.isInitialized || !state.project_exists) return
        val dirs = file_tree_children_cache.keys.toHashSet()
        state.open_tabs.filter { !it.locked }.forEach { tab ->
            File(tab.file_path).parentFile?.takeIf { it.isDirectory }?.let { dirs.add(it.absolutePath) }
        }
        watcher.set_directories(dirs)
    }

    private fun prewarm_textmate_languages() {
        if (textmate_prewarm_started) return
        textmate_prewarm_started = true
        lifecycleScope.launch(Dispatchers.Default) {
            listOf("prewarm.go", "prewarm.mod").forEach { file_name ->
                runCatching {
                    gostudio_application.instance.create_textmate_language(file_name)?.let { language ->
                        language.setCompleterKeywords(go_completion_keywords)
                        language.destroy()
                    }
                }
            }
        }
    }

    private fun import_editor_font_from_uri(uri: Uri) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { import_editor_font(this@editor_activity, uri) }
            }

            result.onSuccess { path ->
                update_editor_settings(
                    state.editor_settings.copy(
                        font_family = "imported",
                        imported_font_path = path
                    )
                )
            }.onFailure { error ->
                app_toast.show(this@editor_activity, "字体导入失败: ${error.message.orEmpty()}", app_toast.LENGTH_LONG)
            }
        }
    }


    private fun request_open_file(file_path: String) {
        open_file(file_path)
    }

    private fun request_select_tab(file_path: String) {
        if (file_path == state.current_file_path) return

        val index = find_tab_index(file_path)
        if (index >= 0) {
            attach_editor_tab(index)
            persist_editor_session()
        }
    }

    private fun request_close_tab(file_path: String) {
        capture_active_tab_state()
        val index = find_tab_index(file_path)
        if (index < 0) return

        val tab = state.open_tabs[index]
        if (tab.pinned) return

        if (tab.has_changes) {
            attach_editor_tab(index, capture_current = false)
            state.pending_action = editor_pending_action.CloseTab(file_path)
            state.show_unsaved_dialog = true
            return
        }

        close_tab(file_path)
    }

    private fun request_close_other_tabs(keep_file_path: String) {
        capture_active_tab_state()
        val dirty_index = find_dirty_closable_tab_index(state.open_tabs, keep_file_path)
        if (dirty_index >= 0) {
            attach_editor_tab(dirty_index, capture_current = false)
            state.pending_action = editor_pending_action.CloseOtherTabs(keep_file_path)
            state.show_unsaved_dialog = true
            return
        }

        close_other_tabs(keep_file_path)
    }

    private fun request_close_all_tabs() {
        capture_active_tab_state()
        val dirty_index = find_dirty_closable_tab_index(state.open_tabs)
        if (dirty_index >= 0) {
            attach_editor_tab(dirty_index, capture_current = false)
            state.pending_action = editor_pending_action.CloseAllTabs
            state.show_unsaved_dialog = true
            return
        }

        close_all_tabs()
    }

    private fun request_close_editor() {
        state.show_exit_dialog = true
    }

    private fun confirm_close_editor() {
        state.show_exit_dialog = false
        close_editor_after_confirmation()
    }

    private fun close_editor_after_confirmation() {
        capture_active_tab_state()
        val dirty_index = find_dirty_tab_index(state.open_tabs)
        if (dirty_index >= 0) {
            attach_editor_tab(dirty_index, capture_current = false)
            state.pending_action = editor_pending_action.CloseEditor
            state.show_unsaved_dialog = true
            return
        }

        finish()
    }

    private fun request_save_file(show_toast: Boolean = true, on_saved: (() -> Unit)? = null) {
        lifecycleScope.launch {
            if (save_current_file(show_toast)) {
                on_saved?.invoke()
            }
        }
    }

    private fun format_current_file() {
        val file_path = state.current_file_path ?: return
        if (state.read_only) return
        if (language_lsp_manager.has_language_service(File(file_path).name) &&
            !state.editor_settings.gopls_formatting
        ) {
            app_toast.show(this, "语言服务格式化已关闭", app_toast.LENGTH_SHORT)
            return
        }
        val cursor = editor.cursor
        val accepted = if (cursor.isSelected) {
            editor.formatCodeAsync(cursor.left(), cursor.right())
        } else {
            editor.formatCodeAsync()
        }
        if (!accepted) {
            app_toast.show(this, "当前语言暂不支持格式化", app_toast.LENGTH_SHORT)
        }
    }

    /** 内置命令的宿主实现:把命令全名分派到编辑器现有函数(已在主线程上执行) */
    private fun run_editor_command(key: String, args: com.jmwl.gostudio.pluginapi.CommandArgs) {
        when (key) {
            "builtin/build" -> handle_build_button_click()
            "builtin/test" -> run_go_tests()
            "builtin/tidy" -> run_go_mod_tidy()
            "builtin/open-project-config" -> project_config_open_trigger++
            "builtin/organize-imports" -> organize_imports()
            "builtin/toggle-markdown-preview" -> markdown_preview_toggle_trigger++
            else -> logger_manager.w("editor_plugin", "未知的内置命令: $key")
        }
    }

    /**
     * 运行按钮:项目类型声明了 run 就执行该命令,否则(内置 go)保持现有行为。
     */
    private fun run_project_run_action() {
        val kind = editor_project_kind
        val run_command_id = kind?.actions?.get("run")
        if (kind == null || kind.id == project_kind_resolver.default_kind_id || run_command_id == null) {
            run_go_project()
            return
        }
        val command = runCatching {
            com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry.commands.value
        }.getOrDefault(emptyList())
            .firstOrNull { it.owner == kind.owner && it.id == run_command_id }
        if (command == null) {
            run_go_project()
            return
        }
        lifecycleScope.launch {
            run_menu_command(
                command,
                com.jmwl.gostudio.pluginapi.CommandArgs(editor_project_holder.current, null, emptyMap())
            )
        }
    }

    private fun stop_plugin_tasks() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                editor_task_store.stop_all_of_project(project_dir.absolutePath)
            }
        }
    }

    private fun handle_build_button_click() {
        if (output_panel_state.task_running) {
            if (!output_panel_state.task_stopping) {
                output_panel_state.task_stopping = true
                go_build_job?.cancel()
                go_run_job?.cancel()
            }
            return
        }
        when (detected_project_info.kind) {
            project_kind.GO -> build_go_project()
            else -> app_toast.show(this, "当前项目不是 Go 项目", app_toast.LENGTH_SHORT)
        }
    }

    /**
     * 构建当前 Go 项目：执行 `go build`（按项目配置拼接 -tags/-ldflags/-trimpath/-p），
     * 按配置的运行入口编译，输出到项目根的 bin/ 目录。结果流式写入输出面板。
     */
    private fun build_go_project() {
        log_dock_open_trigger++
        if (detected_project_info.kind != project_kind.GO) {
            app_toast.show(this, "当前项目不是 Go 项目", app_toast.LENGTH_SHORT)
            return
        }
        if (go_build_job?.isActive == true || go_run_job?.isActive == true) {
            app_toast.show(this, "任务正在运行中", app_toast.LENGTH_SHORT)
            return
        }

        val project_environment = toolchain_manager.project_environment(project_dir.absolutePath)
        if (project_environment.missing.isNotEmpty()) {
            val message = project_environment.missing.joinToString("；")
            app_toast.show(this, message, app_toast.LENGTH_LONG)
            output_panel_state.append_output("错误: $message", editor_output_line_level.ERROR)
            return
        }
        go_build_job = lifecycleScope.launch {
            output_panel_state.selected_tab = editor_output_tab.Output.key
            output_panel_state.clear_output()
            output_panel_state.task_running = true
            output_panel_state.task_stopping = false
            output_panel_state.append_output("正在构建...", editor_output_line_level.INFO)
            if (!save_dirty_open_files(show_toast = false)) {
                output_panel_state.append_output("构建取消，文件保存失败", editor_output_line_level.ERROR)
                output_panel_state.task_running = false
                output_panel_state.task_stopping = false
                return@launch
            }

            com.jmwl.gostudio.plugins.host.editor_build_state.begin()
            val success = try {
                val build = project_manager.read_project_build_config(project_dir.absolutePath)
                val bin_dir = File(project_dir, "bin")
                bin_dir.mkdirs()
                // working_dir 与 -o 用 host 路径：base_args 会把项目目录 bind 到 guest 同名路径，
                // 使 go build 进程能 cd 成功，且路径与文件系统一致。
                // 构建/交叉编译走 GOOS/GOARCH；运行与打包流程不注入（产物要在本机直接执行）。
                output_panel_state.append_output("构建目标: ${build.goos}/${build.goarch}", editor_output_line_level.INFO)
                val out_flag = " -o ${shell_quote(File(bin_dir, project_dir.name).absolutePath)}"
                proot_manager.execute_command_with_environment(
                    command = build_go_build_command(build) + out_flag + " " + shell_quote(build.run_entry),
                    working_dir = project_dir.absolutePath,
                    extra_environment = cross_compile_environment(project_environment.environment, build),
                    on_log = { line -> append_process_output(line) }
                )
            } catch (_: CancellationException) {
                output_panel_state.append_output("构建已停止", editor_output_line_level.WARNING)
                return@launch
            } finally {
                com.jmwl.gostudio.plugins.host.editor_build_state.end()
                output_panel_state.task_running = false
                output_panel_state.task_stopping = false
            }

            if (success) {
                output_panel_state.append_output("构建完成", editor_output_line_level.SUCCESS)
                app_toast.show(this@editor_activity, "构建完成", app_toast.LENGTH_SHORT)
            } else {
                output_panel_state.append_output("构建失败", editor_output_line_level.ERROR)
                app_toast.show(this@editor_activity, "构建失败", app_toast.LENGTH_LONG)
            }
        }
    }

    /**
     * 运行当前 Go 项目：打开独立终端页面，按项目配置的入口执行 `go run`，
     * 程序需要标准输入时可直接在终端里交互输入。
     */
    private fun run_go_project() {
        if (detected_project_info.kind != project_kind.GO) {
            app_toast.show(this, "当前项目不是 Go 项目", app_toast.LENGTH_SHORT)
            return
        }

        val project_environment = toolchain_manager.project_environment(project_dir.absolutePath)
        if (project_environment.missing.isNotEmpty()) {
            val message = project_environment.missing.joinToString("；")
            app_toast.show(this, message, app_toast.LENGTH_LONG)
            output_panel_state.append_output("错误: $message", editor_output_line_level.ERROR)
            return
        }

        go_run_job = lifecycleScope.launch {
            if (!save_dirty_open_files(show_toast = false)) {
                app_toast.show(this@editor_activity, "运行取消，文件保存失败", app_toast.LENGTH_SHORT)
                return@launch
            }

            val build = project_manager.read_project_build_config(project_dir.absolutePath)
            terminal_run_launcher.launch(
                Intent(this@editor_activity, terminal_activity::class.java)
                    .putExtra(terminal_activity.EXTRA_RUN_COMMAND, build_go_run_command(build) + " " + shell_quote(build.run_entry))
                    .putExtra(terminal_activity.EXTRA_RUN_TITLE, "go run")
                    .putExtra(terminal_activity.EXTRA_RUN_WORKING_DIR, project_dir.absolutePath)
                    .putExtra(terminal_activity.EXTRA_REPORT_LINE_TAPS, true)
                    .putStringArrayListExtra(
                        terminal_activity.EXTRA_RUN_ENVIRONMENT,
                        ArrayList(project_environment.environment.map { (key, value) -> "$key=$value" })
                    )
            )
        }
    }

    /**
     * 拼接 `go build` 命令：根据项目配置加入 -tags / -ldflags / -trimpath / -p / 调试符号。
     */
    private fun build_go_build_command(build: project_build_config): String {
        val parts = mutableListOf("go build")
        if (build.build_tags.isNotBlank()) parts.add("-tags ${shell_quote(build.build_tags)}")
        val ldflags = effective_build_ldflags(build)
        if (ldflags.isNotBlank()) parts.add("-ldflags ${shell_quote(ldflags)}")
        if (build.trimpath) parts.add("-trimpath")
        if (build.parallel_jobs > 0) parts.add("-p ${build.parallel_jobs}")
        if (build.build_type == "Debug") parts.add("-gcflags=\"all=-N -l\"")
        return parts.joinToString(" ")
    }

    /**
     * Release 构建默认补齐 -s -w（剥离符号表与 DWARF，运行行为不变，
     * 打包出的 APK 二进制约小 25~30%）；用户 ldflags 已写的不重复附加。
     */
    private fun effective_build_ldflags(build: project_build_config): String {
        val user = build.ldflags.trim()
        if (build.build_type != "Release") return user
        val tokens = user.split(Regex("\\s+")).filter { it.isNotBlank() }
        val extra = listOfNotNull(
            "-s".takeUnless { "-s" in tokens },
            "-w".takeUnless { "-w" in tokens }
        )
        return (listOf(user) + extra).filter { it.isNotBlank() }.joinToString(" ")
    }

    /**
     * 拼接 `go run` 命令：复用 -tags / -ldflags（运行态参数）。
     */
    private fun build_go_run_command(build: project_build_config): String {
        val parts = mutableListOf("go run")
        if (build.build_tags.isNotBlank()) parts.add("-tags ${shell_quote(build.build_tags)}")
        if (build.ldflags.isNotBlank()) parts.add("-ldflags ${shell_quote(build.ldflags)}")
        return parts.joinToString(" ")
    }

    /**
     * go mod tidy：整理 go.mod/go.sum 依赖，输出写入输出面板。
     * [auto] = true 为克隆项目打开后的自动执行（失败不打 toast，只写输出面板）。
     */
    private fun run_go_mod_tidy(auto: Boolean = false) {
        if (detected_project_info.kind != project_kind.GO) {
            if (!auto) app_toast.show(this, "当前项目不是 Go 项目", app_toast.LENGTH_SHORT)
            return
        }
        if (go_build_job?.isActive == true || go_run_job?.isActive == true) {
            if (!auto) app_toast.show(this, "任务正在运行中", app_toast.LENGTH_SHORT)
            return
        }
        val project_environment = toolchain_manager.project_environment(project_dir.absolutePath)
        if (project_environment.missing.isNotEmpty()) {
            val message = project_environment.missing.joinToString("；")
            if (!auto) app_toast.show(this, message, app_toast.LENGTH_LONG)
            output_panel_state.append_output("错误: $message", editor_output_line_level.ERROR)
            return
        }

        go_build_job = lifecycleScope.launch {
            output_panel_state.selected_tab = editor_output_tab.Output.key
            output_panel_state.clear_output()
            output_panel_state.task_running = true
            output_panel_state.task_stopping = false
            output_panel_state.append_output(
                if (auto) "克隆项目，自动整理依赖（go mod tidy）..." else "go mod tidy...",
                editor_output_line_level.NORMAL
            )
            com.jmwl.gostudio.plugins.host.editor_build_state.begin()
            val success = try {
                proot_manager.execute_command_with_environment(
                    command = "go mod tidy",
                    working_dir = project_dir.absolutePath,
                    extra_environment = project_environment.environment,
                    on_log = { line -> append_process_output(line) }
                )
            } catch (_: CancellationException) {
                output_panel_state.append_output("tidy 已停止", editor_output_line_level.WARNING)
                return@launch
            } finally {
                com.jmwl.gostudio.plugins.host.editor_build_state.end()
                output_panel_state.task_running = false
                output_panel_state.task_stopping = false
            }

            // go.mod/go.sum 可能在打开的标签里，从盘上同步刷新内容
            val changed = listOf("go.mod", "go.sum")
                .filter { File(project_dir, it).isFile }
                .map { File(project_dir, it).absolutePath }
            if (changed.isNotEmpty()) reload_open_tabs_from_disk(changed)

            if (success) {
                output_panel_state.append_output("tidy 完成", editor_output_line_level.SUCCESS)
                if (!auto) app_toast.show(this@editor_activity, "tidy 完成", app_toast.LENGTH_SHORT)
            } else {
                output_panel_state.append_output("tidy 失败", editor_output_line_level.ERROR)
                if (!auto) app_toast.show(this@editor_activity, "tidy 失败", app_toast.LENGTH_LONG)
            }
        }
    }

    /**
     * 运行当前项目的测试（`go test ./...`），输出流式写入输出面板。
     */
    private fun run_go_tests() {
        if (detected_project_info.kind != project_kind.GO) {
            app_toast.show(this, "当前项目不是 Go 项目", app_toast.LENGTH_SHORT)
            return
        }
        if (go_build_job?.isActive == true || go_run_job?.isActive == true) {
            app_toast.show(this, "任务正在运行中", app_toast.LENGTH_SHORT)
            return
        }
        val project_environment = toolchain_manager.project_environment(project_dir.absolutePath)
        if (project_environment.missing.isNotEmpty()) {
            val message = project_environment.missing.joinToString("；")
            app_toast.show(this, message, app_toast.LENGTH_LONG)
            output_panel_state.append_output("错误: $message", editor_output_line_level.ERROR)
            return
        }

        go_build_job = lifecycleScope.launch {
            output_panel_state.selected_tab = editor_output_tab.Output.key
            output_panel_state.clear_output()
            output_panel_state.task_running = true
            output_panel_state.task_stopping = false
            output_panel_state.append_output("正在运行测试...", editor_output_line_level.INFO)
            if (!save_dirty_open_files(show_toast = false)) {
                output_panel_state.append_output("测试取消，文件保存失败", editor_output_line_level.ERROR)
                output_panel_state.task_running = false
                output_panel_state.task_stopping = false
                return@launch
            }
            com.jmwl.gostudio.plugins.host.editor_build_state.begin()
            val success = try {
                proot_manager.execute_command_with_environment(
                    command = "go test ./...",
                    working_dir = project_dir.absolutePath,
                    extra_environment = project_environment.environment,
                    on_log = { line -> append_process_output(line) }
                )
            } catch (_: CancellationException) {
                output_panel_state.append_output("测试已停止", editor_output_line_level.WARNING)
                return@launch
            } finally {
                com.jmwl.gostudio.plugins.host.editor_build_state.end()
                output_panel_state.task_running = false
                output_panel_state.task_stopping = false
            }

            if (success) {
                output_panel_state.append_output("测试通过", editor_output_line_level.SUCCESS)
                app_toast.show(this@editor_activity, "测试通过", app_toast.LENGTH_SHORT)
            } else {
                output_panel_state.append_output("测试失败", editor_output_line_level.ERROR)
                app_toast.show(this@editor_activity, "测试失败", app_toast.LENGTH_LONG)
            }
        }
    }

    private fun append_process_output(raw: String) {
        val (text, from_stderr) = editor_process_line(raw)
        output_panel_state.append_output(text, editor_process_line_level(text, from_stderr))
    }

    private fun output_level_for_line(line: String): editor_output_line_level {
        val text = line.lowercase()
        return when {
            "error" in text || "failed" in text || "panic:" in text -> editor_output_line_level.ERROR
            "warning" in text -> editor_output_line_level.WARNING
            else -> editor_output_line_level.NORMAL
        }
    }

    private fun shell_quote(value: String): String {
        if (value.isEmpty()) return "''"
        return "'" + value.replace("'", "'\\''") + "'"
    }


    private fun save_pending_action() {
        request_save_file(show_toast = false) {
            state.show_unsaved_dialog = false
            run_pending_action()
        }
    }

    private fun discard_pending_action() {
        active_tab()?.let { tab ->
            remove_editor_recovery_draft(this, project_dir, tab.file_path)
            tab.has_changes = false
        }
        state.has_changes = false
        state.show_unsaved_dialog = false
        run_pending_action()
    }

    private fun run_pending_action() {
        val action = state.pending_action
        state.pending_action = null
        when (action) {
            is editor_pending_action.CloseTab -> request_close_tab(action.file_path)
            is editor_pending_action.CloseOtherTabs -> request_close_other_tabs(action.keep_file_path)
            editor_pending_action.CloseAllTabs -> request_close_all_tabs()
            editor_pending_action.CloseEditor -> close_editor_after_confirmation()
            null -> Unit
        }
    }

    private fun open_file(file_path: String) {
        capture_active_tab_state()
        val target = resolve_open_target(file_path)
        if (target == null) {
            app_toast.show(this, "打开失败: 文件不存在或不在项目中", app_toast.LENGTH_LONG)
            return
        }
        val (file, lsp_path) = target
        val existing_index = find_tab_index(file.absolutePath)
        if (existing_index >= 0) {
            attach_editor_tab(existing_index, capture_current = false)
            persist_editor_session()
            return
        }
        if (com.jmwl.gostudio.editor.core.is_image_file(file)) {
            startActivity(com.jmwl.gostudio.activity.image_preview_activity.intent(this, file))
            return
        }

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                load_project_file(
                    project_dir,
                    file.absolutePath,
                    allow_outside = !com.jmwl.gostudio.editor.core.is_readable_project_file(project_dir, file)
                )
            }

            result.onSuccess { loaded_file ->
                open_loaded_file_tab(loaded_file, lsp_path)
            }.onFailure { error ->
                app_toast.show(this@editor_activity, "打开失败: ${error.message}", app_toast.LENGTH_LONG)
            }
        }
    }

    /**
     * 跳转到光标所在标识符的定义。请求 gopls 的 textDocument/definition，
     * 拿到第一个 Location 后打开对应文件并定位。标准库和依赖包里的文件以只读方式打开。
     */
    fun goto_definition() {
        if (_goto_in_progress.value) return
        val tab = active_tab() ?: return
        val file = lsp_file_for(tab)
        val project = go_lsp_project() ?: run {
            app_toast.show(this, "gopls 未就绪", app_toast.LENGTH_SHORT)
            return
        }
        if (current_file_language_id() != "go") return
        val cursor_line = editor.cursor.leftLine
        val cursor_column = editor.cursor.leftColumn

        _goto_in_progress.value = true
        lifecycleScope.launch {
            try {
                val location = withContext(Dispatchers.IO) {
                    project.request_definition(file, editor, cursor_line, cursor_column)
                }
                if (location == null) {
                    app_toast.show(this@editor_activity, "未找到定义", app_toast.LENGTH_SHORT)
                } else {
                    open_file_at(location.file_path, location.line, location.column)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app_toast.show(this@editor_activity, "跳转失败: ${e.message}", app_toast.LENGTH_SHORT)
            } finally {
                _goto_in_progress.value = false
            }
        }
    }

    fun rename_symbol() {
        if (rename_in_progress || rename_request != null) return
        val cursor = editor.cursor
        if (!cursor.isSelected) {
            app_toast.show(this, "先选中要改名的变量、函数或类型", app_toast.LENGTH_SHORT)
            return
        }
        val selected = editor.text.substring(cursor.left().index, cursor.right().index)
        rename_request = selected
    }

    private fun perform_rename(new_name: String) {
        val tab = active_tab() ?: return
        val file = File(tab.file_path)
        val go_project = go_lsp_project() ?: run {
            app_toast.show(this, "gopls 未就绪", app_toast.LENGTH_SHORT)
            return
        }
        val cursor = editor.cursor
        val line = cursor.leftLine
        val column = cursor.leftColumn
        rename_in_progress = true
        lifecycleScope.launch {
            try {
                if (!save_dirty_open_files(show_toast = false)) {
                    app_toast.show(this@editor_activity, "有文件没保存成功，没有重命名", app_toast.LENGTH_LONG)
                    return@launch
                }
                val outcome = withContext(Dispatchers.IO) {
                    go_project.request_rename(active_lsp_file() ?: file, editor, line, column, new_name)
                }
                val edit = outcome.edit
                if (outcome.error != null || edit == null) {
                    app_toast.show(this@editor_activity, outcome.error ?: "不能重命名", app_toast.LENGTH_LONG)
                    return@launch
                }
                val outside = com.jmwl.gostudio.lsp.gopls.rename_files_outside_project(edit, project_dir.absolutePath)
                if (outside.isNotEmpty()) {
                    app_toast.show(
                        this@editor_activity,
                        "这个名字在项目之外还有 ${outside.size} 个文件用到（例如标准库或依赖包），不能改名",
                        app_toast.LENGTH_LONG
                    )
                    return@launch
                }
                val current_path = file.absolutePath
                val changed_on_disk = mutableListOf<String>()
                val report = withContext(Dispatchers.IO) {
                    com.jmwl.gostudio.lsp.apply_rename_to_disk(edit, current_path) { path ->
                        changed_on_disk.add(path)
                    }
                }
                withContext(Dispatchers.Main) {
                    changed_on_disk.forEach { path -> go_project.close_file(File(path)) }
                    edit.changes[current_path]?.let { edits -> apply_edits_to_editor(edits) }
                    if (changed_on_disk.isNotEmpty()) refresh_files_after_external_change(changed_on_disk.toSet())
                }
                if (active_tab()?.file_path == current_path) save_current_file(show_toast = false)
                val failed = if (report.failed_files.isEmpty()) "" else "，${report.failed_files.size} 个文件没能写入"
                app_toast.show(
                    this@editor_activity,
                    "已改名为 $new_name，一共改了 ${edit.changes.size} 个文件$failed",
                    app_toast.LENGTH_LONG
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app_toast.show(this@editor_activity, "重命名失败：${e.message}", app_toast.LENGTH_LONG)
            } finally {
                rename_in_progress = false
            }
        }
    }

    private var organize_in_progress = false

    private fun organize_imports() {
        val path = state.current_file_path ?: return
        val project = go_lsp_project() ?: run {
            app_toast.show(this, "gopls 未就绪", app_toast.LENGTH_SHORT)
            return
        }
        if (current_file_language_id() != "go" || organize_in_progress) return
        organize_in_progress = true
        lifecycleScope.launch {
            try {
                val actions = withContext(Dispatchers.IO) {
                    project.request_organize_imports(active_lsp_file() ?: File(path), editor)
                }
                when {
                    actions.isEmpty() -> app_toast.show(this@editor_activity, "导入已经是整理好的", app_toast.LENGTH_SHORT)
                    project.apply_code_action(active_lsp_file() ?: File(path), actions.first()) ->
                        app_toast.show(this@editor_activity, "已整理导入", app_toast.LENGTH_SHORT)
                    else -> app_toast.show(this@editor_activity, "整理导入失败", app_toast.LENGTH_SHORT)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app_toast.show(this@editor_activity, "整理导入失败：${e.message}", app_toast.LENGTH_SHORT)
            } finally {
                organize_in_progress = false
            }
        }
    }

    private fun apply_edits_to_editor(edits: List<com.jmwl.gostudio.lsp.gopls.gopls_text_edit>) {
        if (active_tab()?.locked == true) return
        val text = editor.text
        text.beginBatchEdit()
        try {
            edits.sortedWith(
                compareByDescending<com.jmwl.gostudio.lsp.gopls.gopls_text_edit> { it.start_line }
                    .thenByDescending { it.start_column }
            ).forEach { edit ->
                val start = text.getCharIndex(edit.start_line, edit.start_column)
                val end = text.getCharIndex(edit.end_line, edit.end_column)
                if (start in 0..end && end <= text.length) text.replace(start, end, edit.new_text)
            }
        } finally {
            text.endBatchEdit()
        }
    }

    private fun open_log_position(line_text: String) {
        val position = com.jmwl.gostudio.editor.log_position_in(line_text) ?: return
        lifecycleScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                com.jmwl.gostudio.editor.resolve_log_position_file(
                    position,
                    project_dir,
                    state.current_file_path?.let { File(it).parentFile }
                )
            }
            if (resolved == null) {
                if (position.file_path.contains('/')) {
                    app_toast.show(this@editor_activity, "找不到 ${position.file_path}", app_toast.LENGTH_SHORT)
                } else {
                    app_toast.show(this@editor_activity, "没法确定 ${position.file_path} 是哪一个文件", app_toast.LENGTH_SHORT)
                }
            } else {
                output_panel_state.collapse()
                open_file_at(resolved, position.line - 1, position.column - 1)
            }
        }
    }

    private fun open_file_at(file_path: String, line: Int, column: Int, remember_from: Boolean = true) {
        val target = resolve_open_target(file_path)
        if (target == null) {
            app_toast.show(this, "打开失败: 文件不存在或不在项目中", app_toast.LENGTH_LONG)
            return
        }
        val (file, lsp_path) = target
        if (remember_from) remember_location_before_jump(file.absolutePath, line, column)
        val existing_index = find_tab_index(file.absolutePath)
        if (existing_index >= 0) {
            attach_editor_tab(existing_index)
            move_cursor_to(line, column)
            persist_editor_session()
            return
        }

        capture_active_tab_state()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                load_project_file(
                    project_dir,
                    file.absolutePath,
                    allow_outside = !com.jmwl.gostudio.editor.core.is_readable_project_file(project_dir, file)
                )
            }

            result.onSuccess { loaded_file ->
                open_loaded_file_tab(loaded_file, lsp_path)
                move_cursor_to(line, column)
            }.onFailure { error ->
                app_toast.show(this@editor_activity, "打开失败: ${error.message}", app_toast.LENGTH_LONG)
            }
        }
    }

    private fun open_file_at_symbol(file_path: String, symbol: String?) {
        lifecycleScope.launch {
            refresh_files_after_external_change(setOf(file_path))
            val canonical = File(file_path).absolutePath
            val open_tab = state.open_tabs.firstOrNull { File(it.file_path).absolutePath == canonical }
            val position = withContext(Dispatchers.IO) {
                val content = open_tab?.content
                    ?: runCatching { File(file_path).takeIf { it.isFile }?.readText() }.getOrNull()
                if (content != null && !symbol.isNullOrBlank()) {
                    val offset = locate_symbol(content, symbol)
                    if (offset >= 0) line_column_of(content, offset) else 0 to 0
                } else {
                    0 to 0
                }
            }
            open_file_at(file_path, position.first, position.second)
        }
    }

    private fun create_open_tab(
        loaded_file: editor_loaded_file,
        initial_content: String = loaded_file.content
    ): editor_open_tab {
        val file = loaded_file.file
        return editor_open_tab(
            initial_file_path = file.absolutePath,
            initial_file_name = file.name,
            initial_status_text = relative_project_path(project_dir, file),
            initial_content = initial_content
        )
    }

    private fun schedule_editor_recovery_persist() {
        if (!::project_dir.isInitialized) return
        val drafts = editor_recovery_snapshot()
        if (drafts.isEmpty()) return

        editor_recovery_job?.cancel()
        editor_recovery_job = lifecycleScope.launch {
            withContext(NonCancellable + Dispatchers.IO) {
                drafts.forEach { (file_path, content) ->
                    save_editor_recovery_draft(
                        context = this@editor_activity,
                        project_dir = project_dir,
                        file_path = file_path,
                        content = content
                    ).onFailure { error ->
                        logger_manager.e(
                            tag = "editor_recovery",
                            msg = "保存未保存代码恢复草稿失败: ${error.message}",
                            tr = error
                        )
                    }
                }
            }
        }
    }

    private fun flush_editor_recovery_drafts() {
        if (!::project_dir.isInitialized) return
        capture_active_tab_state()
        editor_recovery_snapshot().forEach { (file_path, content) ->
            save_editor_recovery_draft(
                context = this,
                project_dir = project_dir,
                file_path = file_path,
                content = content
            ).onFailure { error ->
                logger_manager.e(
                    tag = "editor_recovery",
                    msg = "写入未保存代码恢复草稿失败: ${error.message}",
                    tr = error
                )
            }
        }
    }

    private fun editor_recovery_snapshot(): List<Pair<String, String>> {
        capture_active_tab_state()
        return state.open_tabs
            .filter { tab -> tab.has_changes }
            .map { tab -> tab.file_path to tab.content }
    }

    private fun resolve_open_target(file_path: String): Pair<File, String?>? {
        val direct = File(file_path).let { if (it.isAbsolute) it else File(project_dir, file_path) }
        if (direct.exists()) return direct to null
        return com.jmwl.gostudio.lsp.guest_paths.host_file(file_path, filesDir)?.let { it to file_path }
    }

    private fun lsp_file_for(tab: editor_open_tab): File = tab.lsp_path?.let(::File) ?: File(tab.file_path)

    private fun lsp_file_for_path(path: String): File =
        state.open_tabs.firstOrNull { it.file_path == path }?.let(::lsp_file_for) ?: File(path)

    private fun active_lsp_file(): File? = state.current_file_path?.let(::lsp_file_for_path)

    private suspend fun open_loaded_file_tab(
        loaded_file: editor_loaded_file,
        lsp_path: String? = null
    ): editor_open_tab {
        val tab = create_open_tab(loaded_file)
        tab.locked = !com.jmwl.gostudio.editor.core.is_readable_project_file(project_dir, loaded_file.file)
        tab.lsp_path = lsp_path
        prepare_tab_editor_for_display(tab)
        state.open_tabs.add(tab)
        reorder_tabs_keep_active()
        attach_editor_tab(find_tab_index(tab.file_path), capture_current = false)
        persist_editor_session()
        if (tab.locked) {
            val where = lsp_path?.let(com.jmwl.gostudio.lsp.guest_paths::describe) ?: "项目之外的文件"
            app_toast.show(this, "$where，只读", app_toast.LENGTH_SHORT)
        } else {
            editor_project_holder.current?.let { editor_plugin_events.file_opened(it, tab.file_path) }
        }
        return tab
    }

    private fun move_cursor_to(line: Int, column: Int) {
        val line_count = editor.text.lineCount.coerceAtLeast(1)
        val safe_line = line.coerceIn(0, line_count - 1)
        val safe_column = column.coerceIn(0, editor.text.getColumnCount(safe_line))
        val target_editor = editor
        after_editor_sized(target_editor) {
            target_editor.setSelection(safe_line, safe_column)
            show_line_start_if_it_fits(target_editor, safe_line, safe_column)
            target_editor.ensurePositionVisible(safe_line, safe_column)
            bring_line_into_view(target_editor, safe_line)
        }
        state.cursor_line = safe_line + 1
        state.cursor_column = safe_column + 1
        state.cursor_selected = false
        active_tab()?.let { tab ->
            tab.cursor_line = safe_line
            tab.cursor_column = safe_column
        }
        editor.requestFocus()
    }

    private fun show_line_start_if_it_fits(target_editor: CodeEditor, line: Int, column: Int) {
        val layout = target_editor.layout ?: return
        if (target_editor.offsetX <= 0 || target_editor.width <= 0) return
        val target_x = layout.getCharLayoutOffset(line, column)[1] + target_editor.measureTextRegionOffset()
        if (target_x >= target_editor.width * 0.6f) return
        val scroller = target_editor.scroller
        scroller.forceFinished(true)
        scroller.startScroll(0, target_editor.offsetY.toInt(), 0, 0, 0)
    }

    private fun after_editor_sized(target_editor: CodeEditor, action: () -> Unit) {
        if (target_editor.width > 0 && target_editor.height > 0) {
            action()
        } else {
            target_editor.doOnLayout { action() }
        }
    }

    private fun bring_line_into_view(target_editor: CodeEditor, line: Int, recheck: Boolean = false) {
        after_editor_sized(target_editor) {
            if (!scroll_line_into_view(target_editor, line) || !recheck) return@after_editor_sized
            var delay = 200L
            repeat(3) {
                target_editor.postDelayed({ scroll_line_into_view(target_editor, line) }, delay)
                delay += 400L
            }
        }
    }

    private fun scroll_line_into_view(target_editor: CodeEditor, line: Int): Boolean {
        val height = target_editor.height
        val layout = target_editor.layout
        if (height <= 0 || layout == null || target_editor.lineCount <= 0) return false
        val safe_line = line.coerceIn(0, target_editor.lineCount - 1)
        val row_height = target_editor.rowHeight.toFloat()
        val row_bottom = layout.getCharLayoutOffset(safe_line, 0)[0]
        val top = target_editor.offsetY
        val margin = row_height * 3f
        if (row_bottom - row_height >= top + margin && row_bottom <= top + height - margin) return false
        val target = (row_bottom - height * 0.4f).coerceIn(0f, target_editor.scrollMaxY.toFloat())
        if (abs(target - target_editor.offsetY) < 1f) return false
        val scroller = target_editor.scroller
        scroller.forceFinished(true)
        scroller.startScroll(
            target_editor.offsetX.toInt(),
            target_editor.offsetY.toInt(),
            0,
            (target - target_editor.offsetY).toInt()
        )
        target_editor.invalidate()
        return true
    }

    private suspend fun restore_editor_session() {
        val session = load_editor_session(this, project_dir) ?: run {
            restore_pinned_tabs()
            return
        }
        if (session.tabs.isEmpty()) return

        state.loading = true
        val saved_tabs = withContext(Dispatchers.IO) {
            val loaded_files = load_pinned_project_files(
                project_dir,
                session.tabs.map { it.file_path },
                allow_outside = true
            ).associateBy { it.file.absolutePath }
            session.tabs.map { saved_tab ->
                Triple(
                    saved_tab,
                    loaded_files[saved_tab.file_path],
                    loaded_files[saved_tab.file_path]?.let {
                        load_editor_recovery_draft(this@editor_activity, project_dir, saved_tab.file_path)
                    }
                )
            }
        }
        state.loading = false

        saved_tabs.forEach { (saved_tab, loaded_file, recovered_content) ->
            if (loaded_file == null) return@forEach
            val outside = !com.jmwl.gostudio.editor.core.is_readable_project_file(project_dir, loaded_file.file)
            val guest_path = if (outside) {
                com.jmwl.gostudio.lsp.guest_paths.guest_path(loaded_file.file, filesDir)
            } else {
                null
            }
            val recovered = if (outside) null else recovered_content
            val tab = create_open_tab(
                loaded_file = loaded_file,
                initial_content = recovered ?: loaded_file.content
            ).apply {
                locked = outside
                lsp_path = guest_path
                pinned = saved_tab.pinned
                cursor_line = saved_tab.cursor_line
                cursor_column = saved_tab.cursor_column
                if (recovered != null) {
                    has_changes = true
                    status_text = "未保存（已恢复）"
                }
            }
            if (find_tab_index(tab.file_path) < 0) {
                prepare_tab_editor(tab)
                state.open_tabs.add(tab)
            }
        }

        reorder_tabs_keep_active()
        val active_index = session.active_path
            ?.let { find_tab_index(it) }
            ?.takeIf { it >= 0 }
            ?: 0
        if (state.open_tabs.isNotEmpty()) {
            attach_editor_tab(active_index, capture_current = false)
        }
        save_pinned_tabs()
        persist_editor_session()
    }

    private suspend fun restore_pinned_tabs() {
        val pinned_paths = load_pinned_tab_paths(this, project_dir)
        if (pinned_paths.isEmpty()) return

        state.loading = true
        val loaded_files = withContext(Dispatchers.IO) {
            load_pinned_project_files(project_dir, pinned_paths)
        }
        state.loading = false

        loaded_files.forEach { loaded_file ->
            val tab = create_open_tab(loaded_file).apply { pinned = true }
            if (find_tab_index(tab.file_path) < 0) {
                prepare_tab_editor(tab)
                state.open_tabs.add(tab)
            }
        }
        reorder_tabs_keep_active()
        if (state.open_tabs.isNotEmpty() && state.current_file_path == null) {
            attach_editor_tab(0, capture_current = false)
        }
        save_pinned_tabs()
        persist_editor_session()
    }

    private fun save_pinned_tabs() {
        save_pinned_tab_paths(
            context = this,
            project_dir = project_dir,
            paths = pinned_tab_paths(state.open_tabs)
        )
    }

    private fun persist_editor_session() {
        if (!::project_dir.isInitialized) return
        // tab 开开关关都会走到这里：顺手同步监听目录（新增 tab 的父目录要挂上观察器）
        sync_project_watcher_dirs()
        capture_active_tab_state()
        save_editor_session(
            context = this,
            project_dir = project_dir,
            tabs = state.open_tabs.map { tab ->
                editor_session_tab(
                    file_path = tab.file_path,
                    cursor_line = tab.cursor_line,
                    cursor_column = tab.cursor_column,
                    pinned = tab.pinned
                )
            },
            active_path = state.current_file_path
        )
    }

    private suspend fun save_dirty_open_files(show_toast: Boolean): Boolean {
        capture_active_tab_state()
        val dirty_tabs = state.open_tabs.filter { tab -> tab.has_changes && !tab.locked }
        if (dirty_tabs.isEmpty()) return true

        for (tab in dirty_tabs) {
            val content = tab.editor?.text?.toString() ?: tab.content
            val result = withContext(Dispatchers.IO) {
                save_project_file(tab.file_path, content)
            }
            result.onSuccess {
                tab.content = content
                tab.has_changes = false
                tab.status_text = relative_project_path(project_dir, File(tab.file_path))
                remove_editor_recovery_draft(this, project_dir, tab.file_path)
            }.onFailure { error ->
                app_toast.show(this, "保存失败: ${error.message}", app_toast.LENGTH_LONG)
                return false
            }
        }

        active_tab()?.let { tab ->
            state.content = tab.content
            state.has_changes = tab.has_changes
            state.status_text = if (tab.has_changes) tab.status_text else relative_project_path(project_dir, File(tab.file_path))
        } ?: run {
            state.has_changes = false
        }
        update_history_state()
        refresh_file_tree()
        if (show_toast) {
            app_toast.show(this, "已保存所有文件", app_toast.LENGTH_SHORT)
        }
        return true
    }

    private suspend fun save_current_file(show_toast: Boolean): Boolean {
        val file_path = state.current_file_path
        if (file_path == null) {
            app_toast.show(this, "没有打开文件", app_toast.LENGTH_SHORT)
            return false
        }
        if (active_tab()?.locked == true) {
            app_toast.show(this, "这个文件在项目之外，以只读方式打开", app_toast.LENGTH_SHORT)
            return false
        }

        val content = editor.text.toString()
        val result = withContext(Dispatchers.IO) {
            save_project_file(file_path, content)
        }

        result.onSuccess {
            active_tab()?.let { tab ->
                tab.content = content
                tab.has_changes = false
                tab.status_text = relative_project_path(project_dir, File(file_path))
            }
            state.content = content
            state.has_changes = false
            state.status_text = "已保存 ${File(file_path).name}"
            remove_editor_recovery_draft(this, project_dir, file_path)
            persist_editor_session()
            update_history_state()
            refresh_file_tree()
            if (show_toast) {
                app_toast.show(this, "已保存", app_toast.LENGTH_SHORT)
            }
            on_project_file_saved(file_path)
            editor_project_holder.current?.let { editor_plugin_events.file_saved(it, file_path) }
        }.onFailure { error ->
            app_toast.show(this, "保存失败: ${error.message}", app_toast.LENGTH_LONG)
        }

        return result.isSuccess
    }

    private fun on_project_file_saved(file_path: String) {
        val saved_file = File(file_path)
        val go_mod_file = File(project_dir, "go.mod")
        if (saved_file.absolutePath == go_mod_file.absolutePath &&
            current_file_language_id() == "go" &&
            go_build_job?.isActive != true
        ) {
            output_panel_state.append_log("go.mod 已保存，重启语言服务")
            reset_language_service()
        }
    }

    private fun toggle_pin_tab(file_path: String) {
        capture_active_tab_state()
        val tab = state.open_tabs.getOrNull(find_tab_index(file_path)) ?: return
        tab.pinned = !tab.pinned
        reorder_tabs_keep_active()
        save_pinned_tabs()
        persist_editor_session()
    }

    private fun reorder_tabs(file_paths: List<String>) {
        capture_active_tab_state()
        val reordered = order_tabs_like(state.open_tabs.toList(), file_paths) { it.file_path } ?: return
        state.open_tabs.clear()
        state.open_tabs.addAll(reordered)
        persist_editor_session()
    }

    private fun close_tab(file_path: String) {
        val active_path = state.current_file_path
        val index = find_tab_index(file_path)
        if (index < 0 || state.open_tabs[index].pinned) return

        val closing_tab = state.open_tabs[index]
        val closing_file_path = closing_tab.file_path
        if (!closing_tab.locked) {
            editor_project_holder.current?.let { editor_plugin_events.file_closed(it, closing_file_path) }
        }
        val closing_active_tab = closing_file_path == active_path
        if (state.open_tabs.size == 1) {
            state.open_tabs.removeAt(index)
            release_tab_editor(closing_tab)
            reset_editor_state()
            return
        }

        if (closing_active_tab) {
            val new_index_after_close = index.coerceAtMost(state.open_tabs.lastIndex - 1)
            val next_tab = state.open_tabs[if (index < state.open_tabs.lastIndex) index + 1 else index - 1]
            state.open_tabs.removeAt(index)
            activate_editor_tab(new_index_after_close, next_tab)
        } else {
            state.open_tabs.removeAt(index)
            state.selected_tab_index = find_tab_index(active_path)
        }
        release_tab_editor(closing_tab)
        persist_editor_session()
    }

    private fun close_other_tabs(keep_file_path: String) {
        val remaining_tabs = remaining_tabs_after_close_others(state.open_tabs, keep_file_path)
        if (remaining_tabs.isEmpty() || remaining_tabs.size == state.open_tabs.size) return

        val removed_tabs = state.open_tabs.filter { tab -> tab !in remaining_tabs }
        state.open_tabs.clear()
        state.open_tabs.addAll(remaining_tabs)
        removed_tabs.forEach { tab ->
            if (!tab.locked) {
                editor_project_holder.current?.let { editor_plugin_events.file_closed(it, tab.file_path) }
            }
            release_tab_editor(tab)
        }
        reorder_tabs_keep_active()
        val next_index = find_tab_index(keep_file_path).takeIf { it >= 0 } ?: 0
        attach_editor_tab(next_index, capture_current = false)
        persist_editor_session()
    }

    private fun close_all_tabs() {
        val active_path = state.current_file_path
        val pinned_tabs = pinned_tabs(state.open_tabs)
        val removed_tabs = state.open_tabs.filter { tab -> tab !in pinned_tabs }
        state.open_tabs.clear()
        state.open_tabs.addAll(pinned_tabs)
        removed_tabs.forEach { tab ->
            if (!tab.locked) {
                editor_project_holder.current?.let { editor_plugin_events.file_closed(it, tab.file_path) }
            }
            release_tab_editor(tab)
        }

        if (state.open_tabs.isEmpty()) {
            reset_editor_state()
            return
        }

        val next_index = find_tab_index(active_path).takeIf { it >= 0 } ?: 0
        attach_editor_tab(next_index, capture_current = false)
        persist_editor_session()
    }

    private fun reorder_tabs_keep_active() {
        val active_path = state.current_file_path
        val ordered_tabs = ordered_pinned_first_tabs(state.open_tabs)
        state.open_tabs.clear()
        state.open_tabs.addAll(ordered_tabs)
        state.selected_tab_index = find_tab_index(active_path)
    }

    private fun attach_editor_tab(index: Int, capture_current: Boolean = true) {
        if (index !in state.open_tabs.indices) return
        if (capture_current && state.selected_tab_index != index) {
            capture_active_tab_state()
        }

        activate_editor_tab(index, state.open_tabs[index])
    }

    private fun activate_editor_tab(index: Int, tab: editor_open_tab) {
        val first_display = !tab.displayed
        tab.displayed = true
        val tab_editor = tab.editor ?: prepare_tab_editor(tab)
        editor = tab_editor
        search_controller.set_editor(editor)
        state.selected_tab_index = index
        state.current_file_path = tab.file_path
        state.current_file_name = tab.file_name
        state.content = tab.content
        state.status_text = tab.status_text
        state.has_changes = tab.has_changes
        state.read_only = user_read_only || tab.locked

        clear_editor_diagnostics()
        restore_editor_selection(tab)
        if (first_display) bring_line_into_view(tab_editor, tab.cursor_line, recheck = true)
        update_history_state()
        editor.requestFocus()
        schedule_block_end_hints_update()
        quick_fix_controller.attach(editor)
        connect_language_service_if_needed(tab)
    }

    /** 编辑器设置或项目配置变更、go.mod 保存后:释放并重连当前文件的语言服务 */
    private fun reset_language_service() {
        language_connect_job?.cancel()
        restore_editor_languages_from_lsp()
        val tab = active_tab()
        language_reset_job?.cancel()
        language_reset_job = lifecycleScope.launch {
            language_lsp_manager.dispose_project(project_dir)
            tab?.let { connect_language_service_if_needed(it) }
        }
    }

    private fun restore_editor_languages_from_lsp() {
        open_editors().forEach { tab_editor ->
            val language = tab_editor.editorLanguage
            if (language is LspLanguage) {
                language.wrapperLanguage?.let { tab_editor.setEditorLanguage(it) }
            }
        }
    }

    private fun connect_language_service_if_needed(tab: editor_open_tab) {
        language_connect_job?.cancel()
        val file = File(tab.file_path)
        val lsp_file = lsp_file_for(tab)
        val language = com.jmwl.gostudio.plugins.host.language_registry_host.language_for(file.name) ?: return
        if (!state.editor_settings.gopls_enabled) return
        if (!language_lsp_manager.has_language_service(file.name)) return
        if (language.id == "go" && !toolchain_manager.is_gopls_installed()) {
            log_gopls_skip_once(file, "gopls 未安装，请在「开发工具」中安装 Go 工具链")
            return
        }
        language_connect_job = lifecycleScope.launch {
            val handle = withContext(Dispatchers.IO) {
                if (tab.locked) {
                    language_lsp_manager.active_handle(project_dir, language.id)
                        ?: language_lsp_manager.prepare_for_project(project_dir, file.name)
                } else {
                    language_lsp_manager.prepare(file)
                }
            } ?: return@launch
            val go_project = if (language.id == "go") {
                (handle as? gopls_lsp_project_handle)?.project ?: return@launch
            } else {
                null
            }
            val lsp_editor = go_project?.get_or_create_editor(lsp_file, editor)
            if (go_project != null && lsp_editor != null) {
                lsp_editor.isEnableHover = state.editor_settings.gopls_hover
                lsp_editor.isEnableSignatureHelp = state.editor_settings.gopls_signature_help
                lsp_editor.eventListener = { _, new_status, old_status ->
                    if (new_status != old_status) {
                        log_gopls_status(file, new_status)
                        if (new_status == LspEditorStatus.CONNECTED) {
                            schedule_diagnostics_refresh(1500L)
                            warm_up_gopls(lsp_file)
                        }
                    }
                }
                diagnostics_subscription?.invoke()
                diagnostics_subscription = go_project.on_diagnostics_published(lsp_file) {
                    runOnUiThread { schedule_diagnostics_refresh(400L) }
                }
            }
            if (lsp_editor == null || !lsp_editor.isConnected) {
                output_panel_state.append_log("${language.name}: 正在连接 ${file.name}")
                val connected = language_lsp_manager.connect(lsp_file, editor, handle)
                if (!connected) {
                    output_panel_state.append_log("${language.name}: 连接失败 ${file.name}", editor_output_line_level.ERROR)
                }
            }
        }
    }

    /** gopls stderr 日志清洗：去掉带级别前缀的行，保留有用信息。 */
    private fun clean_gopls_log_line(line: String): String? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        return line.replace(Regex("^[A-Z]\\[[^]]+]\\s*"), "")
    }

    private fun log_gopls_skip_once(file: File, reason: String) {
        if (gopls_skipped_files.add("${file.absolutePath}:$reason")) {
            output_panel_state.append_log("gopls: 跳过 ${file.name}，$reason", editor_output_line_level.WARNING)
        }
    }

    private fun log_gopls_status(file: File, status: LspEditorStatus) {
        val message = when (status) {
            LspEditorStatus.CONNECTED -> "gopls: 已连接 ${file.name}"
            LspEditorStatus.DISCONNECTED -> "gopls: 已断开 ${file.name}"
            else -> return
        }
        lifecycleScope.launch { output_panel_state.append_log(message) }
    }

    // ---- 代码结构（大纲） ----

    /** 编辑中防抖刷新结构符号（150ms）。 */
    private fun schedule_structure_refresh() {
        structure_job?.cancel()
        structure_job = lifecycleScope.launch {
            delay(150)
            refresh_structure_symbols()
        }
    }

    /**
     * 重算当前文件的大纲符号：主线程读文本，Default 线程解析。
     * gopls documentSymbol 接入前的正则兜底实现。
     */
    private fun refresh_structure_symbols() {
        val file_path = state.current_file_path
        if (file_path == null || !file_path.endsWith(".go")) {
            structure_symbols = emptyList()
            return
        }
        val file_name = File(file_path).name
        val text = editor.text.toString()
        structure_job?.cancel()
        structure_job = lifecycleScope.launch(Dispatchers.Default) {
            val parsed = com.jmwl.gostudio.editor.core.editor_outline_parser.parse_go_outline(text, file_name)
            withContext(Dispatchers.Main) { structure_symbols = parsed }
        }
    }

    /** 代码结构面板点击跳转：光标落到目标行并滚动可见。 */
    private fun navigate_to_structure_line(line: Int) {
        val line_count = editor.text.lineCount.coerceAtLeast(1)
        val target = line.coerceIn(0, line_count - 1)
        editor.setSelection(target, 0)
        runCatching { editor.ensureSelectionVisible() }
        bring_line_into_view(editor, target)
        state.cursor_line = target + 1
        state.cursor_column = 1
    }

    // ---- LSP 诊断（问题页签 / 诊断弹层） ----

    /** 编辑后防抖刷新诊断（gopls 推送有延迟，默认 800ms 后读容器）。 */
    /** VS Code 式预热：连上 gopls 后台请求一次 documentSymbol，强制完成依赖树类型检查。 */
    private fun warm_up_gopls(file: File) {
        val project = go_lsp_project() ?: return
        gopls_warmup_job?.cancel()
        gopls_warmup_job = lifecycleScope.launch(Dispatchers.IO) {
            val start = android.os.SystemClock.elapsedRealtime()
            val result = runCatching { project.warm_up_analysis(file) }
            val ms = android.os.SystemClock.elapsedRealtime() - start
            withContext(Dispatchers.Main) {
                // 预热耗时反映依赖树加载速度（net/http 这类大包首次会明显更久）
                output_panel_state.append_log("gopls: 预热${if (result.isSuccess) "完成" else "失败"} ${ms}ms")
            }
        }
    }

    private fun schedule_diagnostics_refresh(delay_ms: Long = 800L) {
        diagnostics_job?.cancel()
        diagnostics_job = lifecycleScope.launch {
            delay(delay_ms)
            refresh_file_diagnostics()
        }
    }

    private fun refresh_file_diagnostics() {
        val project = go_lsp_project()
        val path = state.current_file_path
        file_diagnostics = if (project == null || path == null) {
            emptyList()
        } else {
            project.current_diagnostics(active_lsp_file() ?: File(path))
        }
        quick_fix_controller.recheck()
    }

    /** 打开诊断详情弹层：跳到该行并异步查询快速修复。 */
    private fun open_diagnostic_sheet(diagnostic: com.jmwl.gostudio.lsp.gopls.gopls_diagnostic) {
        sheet_diagnostic = diagnostic
        sheet_actions = emptyList()
        sheet_actions_loading = true
        navigate_to_structure_line(diagnostic.line)
        sheet_actions_job?.cancel()
        sheet_actions_job = lifecycleScope.launch {
            val project = go_lsp_project()
            val path = state.current_file_path
            val actions = if (project != null && path != null) {
                runCatching {
                    project.request_code_actions(active_lsp_file() ?: File(path), editor, diagnostic.line)
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            sheet_actions = actions
            sheet_actions_loading = false
        }
    }

    /** 应用快速修复后：关闭弹层，等修复执行完再延时刷新诊断；执行失败时提示。 */
    private fun apply_diagnostic_action(action: com.jmwl.gostudio.lsp.gopls.gopls_code_action) {
        val project = go_lsp_project()
        val path = state.current_file_path
        sheet_diagnostic = null
        if (project == null || path == null) {
            app_toast.show(this, "修复应用失败", app_toast.LENGTH_SHORT)
            return
        }
        lifecycleScope.launch {
            val ok = project.apply_code_action(active_lsp_file() ?: File(path), action)
            if (!ok) {
                app_toast.show(this@editor_activity, "修复应用失败", app_toast.LENGTH_SHORT)
            }
            schedule_diagnostics_refresh()
        }
    }

    private suspend fun search_project(
        keyword: String,
        options: com.jmwl.gostudio.project.project_search_options
    ): List<com.jmwl.gostudio.project.project_search_hit> = withContext(Dispatchers.Default) {
        project_text_search.search(project_dir, keyword, options)
    }

    private fun restore_editor_selection(tab: editor_open_tab) {
        val line_count = editor.text.lineCount.coerceAtLeast(1)
        val line = tab.cursor_line.coerceIn(0, line_count - 1)
        val column = tab.cursor_column.coerceIn(0, editor.text.getColumnCount(line))
        editor.setSelection(line, column)
        state.cursor_line = line + 1
        state.cursor_column = column + 1
        state.cursor_selected = false
    }

    private fun reset_editor_state() {
        state.toolbar_visible = true
        state.selected_tab_index = -1
        state.current_file_path = null
        current_textmate_scope = null
        state.current_file_name = "未打开文件"
        state.content = ""
        state.cursor_line = 1
        state.cursor_column = 1
        state.cursor_selected = false
        state.can_undo = false
        state.can_redo = false
        state.has_changes = false
        state.read_only = user_read_only
        state.loading = false
        state.status_text = "请选择左侧文件"
        editor = create_code_editor()
        search_controller.set_editor(editor)
        clear_search()
    }

    /** 采集当前编辑器状态（项目、文件、光标行列与选中文本）供插件读取；无项目或未打开文件时返回 null。 */
    private fun current_editor_state(): com.jmwl.gostudio.plugins.host.editor_cursor_state? {
        val project = editor_project_holder.current ?: return null
        val path = state.current_file_path ?: return null
        val cursor = editor.cursor
        val selection = if (cursor.isSelected) {
            val text = editor.text
            runCatching { text.subSequence(cursor.left().index, cursor.right().index).toString() }.getOrDefault("")
        } else {
            ""
        }
        return com.jmwl.gostudio.plugins.host.editor_cursor_state(
            project = project,
            file = path,
            line = state.cursor_line,
            column = state.cursor_column,
            selection = selection
        )
    }

    /** 取指定文件（缺省为当前文件）的诊断快照供插件查询；指定了文件但 LSP 不可用时返回 null。 */
    private suspend fun current_editor_diagnostics(path: String?): com.jmwl.gostudio.plugins.host.editor_diagnostics_snapshot? {
        val target = path ?: state.current_file_path ?: return null
        val items = if (path == null) {
            file_diagnostics
        } else {
            val lsp = go_lsp_project() ?: return null
            runCatching { lsp.current_diagnostics(lsp_file_for_path(path)) }.getOrDefault(emptyList())
        }
        return com.jmwl.gostudio.plugins.host.editor_diagnostics_snapshot(target, items)
    }

    private fun capture_active_tab_state() {
        val tab = active_tab() ?: return
        val content = editor.text.toString()
        tab.content = content
        state.content = content
        tab.cursor_line = editor.cursor.leftLine
        tab.cursor_column = editor.cursor.leftColumn
    }

    private fun active_tab(): editor_open_tab? {
        return state.open_tabs.getOrNull(state.selected_tab_index)
    }

    private fun release_tab_editor(tab: editor_open_tab) {
        val lsp_file = lsp_file_for(tab)
        lifecycleScope.launch(Dispatchers.IO) {
            if (tab.locked && ::project_dir.isInitialized) {
                language_lsp_manager.close_file(lsp_file, project_dir)
            } else {
                language_lsp_manager.close_file(lsp_file)
            }
        }
        tab_lifecycle.release(tab)
    }

    private fun find_tab_index(file_path: String?): Int {
        if (file_path == null) return -1
        return state.open_tabs.indexOfFirst { it.file_path == file_path }
    }

    private fun reload_file_tree(on_complete: (() -> Unit)? = null) {
        file_tree_job?.cancel()
        file_tree_job = lifecycleScope.launch {
            state.file_tree_loading = true
            val root = project_dir
            val root_path = root.absolutePath
            val root_loaded = root_path in file_tree_children_cache
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val exists = root.exists() && root.isDirectory
                    val root_children = if (exists && !root_loaded) {
                        load_file_tree_directory(root)
                    } else {
                        null
                    }
                    exists to root_children
                }
            }
            state.file_tree_loading = false
            result.onSuccess { (exists, root_children) ->
                if (root_children != null) file_tree_children_cache[root_path] = root_children
                state.project_exists = exists
                state.file_nodes = build_lazy_visible_file_nodes(root, state.expanded_paths, file_tree_children_cache)
            }.onFailure { error ->
                state.project_exists = false
                state.file_nodes = emptyList()
                app_toast.show(this@editor_activity, "刷新文件失败: ${error.message}", app_toast.LENGTH_LONG)
            }
            sync_project_watcher_dirs()
            on_complete?.invoke()
        }
    }

    private fun toggle_directory(path: String) {
        val absolute_path = File(path).absolutePath
        if (absolute_path in state.expanded_paths) {
            state.expanded_paths = state.expanded_paths - absolute_path
            reload_file_tree()
            return
        }

        state.expanded_paths = state.expanded_paths + absolute_path
        load_file_tree_directory_if_needed(absolute_path)
    }

    private fun refresh_file_tree(directory_path: String? = null, on_complete: (() -> Unit)? = null) {
        if (!directory_path.isNullOrBlank()) {
            val absolute_path = File(directory_path).absolutePath
            state.expanded_paths = state.expanded_paths + absolute_path
            file_tree_children_cache.remove(absolute_path)
            load_file_tree_directory_if_needed(absolute_path, force = true, on_complete = on_complete)
        } else {
            file_tree_children_cache.remove(project_dir.absolutePath)
            reload_file_tree(on_complete)
        }
    }

    private fun load_file_tree_directory_if_needed(path: String, force: Boolean = false, on_complete: (() -> Unit)? = null) {
        if (!force && path in file_tree_children_cache) {
            state.file_nodes = build_lazy_visible_file_nodes(project_dir, state.expanded_paths, file_tree_children_cache)
            sync_project_watcher_dirs()
            on_complete?.invoke()
            return
        }
        file_tree_job?.cancel()
        file_tree_job = lifecycleScope.launch {
            state.file_tree_loading = true
            val result = withContext(Dispatchers.IO) {
                runCatching { load_file_tree_directory(File(path)) }
            }
            state.file_tree_loading = false
            result.onSuccess { children ->
                file_tree_children_cache[path] = children
                state.file_nodes = build_lazy_visible_file_nodes(project_dir, state.expanded_paths, file_tree_children_cache)
                sync_project_watcher_dirs()
            }.onFailure { error ->
                app_toast.show(this@editor_activity, "刷新文件失败: ${error.message}", app_toast.LENGTH_LONG)
                state.expanded_paths = state.expanded_paths - path
            }
        }
    }

    private fun create_project_file(
        parent_path: String,
        name: String,
        template: editor_create_file_template
    ) {
        create_project_entry(
            parent_path = parent_path,
            name = name,
            directory = false,
            template_id = template.id
        )
    }

    private fun create_project_folder(parent_path: String, name: String) {
        create_project_entry(parent_path = parent_path, name = name, directory = true)
    }

    private fun create_project_entry(
        parent_path: String,
        name: String,
        directory: Boolean,
        template_id: String = "PLAIN"
    ) {
        lifecycleScope.launch {
            val result = project_manager.create_project_entry(
                project_path = project_dir.absolutePath,
                parent_path = parent_path,
                name = name,
                directory = directory,
                template_id = template_id
            )

            result.onSuccess { target ->
                val parent_path = target.parentFile?.absolutePath
                if (parent_path != null) {
                    state.expanded_paths = state.expanded_paths + parent_path
                }
                if (directory) {
                    state.expanded_paths = state.expanded_paths + target.absolutePath
                } else {
                    app_toast.show(this@editor_activity, "已创建文件", app_toast.LENGTH_SHORT)
                    request_open_file(target.absolutePath)
                }
                refresh_file_tree(parent_path)
            }.onFailure { error ->
                app_toast.show(this@editor_activity, "创建失败: ${error.message.orEmpty()}", app_toast.LENGTH_LONG)
            }
        }
    }

    private fun rename_project_entry(path: String, new_name: String) {
        lifecycleScope.launch {
            val result = project_manager.rename_project_entry(
                project_path = project_dir.absolutePath,
                path = path,
                new_name = new_name
            )

            result.onSuccess { (old_path, new_path) ->
                sync_tabs_after_rename(old_path, new_path)
                sync_file_tree_cache_after_rename(old_path, new_path)
                state.expanded_paths = state.expanded_paths
                    .map { replace_path_prefix(it, old_path, new_path) }
                    .toSet()
                save_pinned_tabs()
                refresh_file_tree(File(new_path).parentFile?.absolutePath)
            }.onFailure { error ->
                app_toast.show(this@editor_activity, "重命名失败: ${error.message.orEmpty()}", app_toast.LENGTH_LONG)
            }
        }
    }

    private fun delete_project_entry(path: String) {
        lifecycleScope.launch {
            val source = project_manager.resolve_project_entry_for_delete(project_dir.absolutePath, path).getOrElse { error ->
                app_toast.show(this@editor_activity, "删除失败: ${error.message.orEmpty()}", app_toast.LENGTH_LONG)
                return@launch
            }
            val source_path = source.absolutePath
            val dirty_tab = state.open_tabs.firstOrNull { tab ->
                is_same_or_child_path(tab.file_path, source_path) && tab.has_changes
            }
            if (dirty_tab != null) {
                app_toast.show(this@editor_activity, "请先保存或关闭未保存文件: ${dirty_tab.file_name}", app_toast.LENGTH_LONG)
                return@launch
            }

            val result = project_manager.delete_project_entry(project_dir.absolutePath, source_path)
            result.onSuccess { (deleted_path, parent_path) ->
                remove_tabs_for_deleted_entry(deleted_path)
                remove_file_tree_cache_for_path(deleted_path)
                state.expanded_paths = state.expanded_paths
                    .filterNot { is_same_or_child_path(it, deleted_path) }
                    .toSet()
                save_pinned_tabs()
                refresh_file_tree(parent_path)
            }.onFailure { error ->
                app_toast.show(this@editor_activity, "删除失败: ${error.message.orEmpty()}", app_toast.LENGTH_LONG)
            }
        }
    }

    private fun sync_file_tree_cache_after_rename(old_path: String, new_path: String) {
        val updated_cache = file_tree_children_cache.mapKeys { (path, _) -> replace_path_prefix(path, old_path, new_path) }
        file_tree_children_cache.clear()
        file_tree_children_cache.putAll(updated_cache)
        remove_file_tree_cache_for_path(new_path)
        file_tree_children_cache.remove(File(new_path).parentFile?.absolutePath)
        sync_project_watcher_dirs()
    }

    private fun remove_file_tree_cache_for_path(path: String) {
        file_tree_children_cache.keys
            .filter { is_same_or_child_path(it, path) }
            .forEach { file_tree_children_cache.remove(it) }
        sync_project_watcher_dirs()
    }

    private fun sync_tabs_after_rename(old_path: String, new_path: String) {
        state.open_tabs.forEach { tab ->
            if (is_same_or_child_path(tab.file_path, old_path)) {
                val old_tab_path = tab.file_path
                if (tab.has_changes) {
                    rename_editor_recovery_draft(this, project_dir, old_tab_path, replace_path_prefix(old_tab_path, old_path, new_path))
                }
                val updated_path = replace_path_prefix(tab.file_path, old_path, new_path)
                tab.file_path = updated_path
                tab.file_name = File(updated_path).name
                tab.status_text = relative_project_path(project_dir, File(updated_path))
            }
        }

        val current_path = state.current_file_path
        if (current_path != null && is_same_or_child_path(current_path, old_path)) {
            val updated_path = replace_path_prefix(current_path, old_path, new_path)
            state.current_file_path = updated_path
            state.current_file_name = File(updated_path).name
            state.status_text = relative_project_path(project_dir, File(updated_path))
            state.selected_tab_index = find_tab_index(updated_path)
            apply_textmate_language(updated_path)
        }
    }

    private fun remove_tabs_for_deleted_entry(deleted_path: String) {
        val active_path = state.current_file_path
        val selected_index = state.selected_tab_index
        val affected_tabs = state.open_tabs.filter { tab -> is_same_or_child_path(tab.file_path, deleted_path) }
        if (affected_tabs.isEmpty()) return

        state.open_tabs.removeAll(affected_tabs.toSet())
        affected_tabs.forEach { tab -> release_tab_editor(tab) }
        if (state.open_tabs.isEmpty()) {
            reset_editor_state()
            return
        }

        if (active_path != null && !is_same_or_child_path(active_path, deleted_path)) {
            val active_index = find_tab_index(active_path)
            if (active_index >= 0) {
                state.selected_tab_index = active_index
                return
            }
        }
        attach_editor_tab(selected_index.coerceIn(0, state.open_tabs.lastIndex), capture_current = false)
    }

    private var user_read_only = false
    private val navigation_history = com.jmwl.gostudio.editor.editor_navigation_history()
    private var can_go_back by mutableStateOf(false)

    private fun remember_location_before_jump(target_path: String, line: Int, column: Int) {
        val tab = active_tab() ?: return
        if (!::editor.isInitialized) return
        val location = com.jmwl.gostudio.editor.editor_navigation_location(
            tab.file_path,
            editor.cursor.leftLine,
            editor.cursor.leftColumn
        )
        if (location.file_path == target_path && location.line == line && location.column == column) return
        navigation_history.record(location)
        can_go_back = true
    }

    private fun navigate_back() {
        val previous = navigation_history.back() ?: return
        can_go_back = navigation_history.can_go_back
        open_file_at(previous.file_path, previous.line, previous.column, remember_from = false)
    }

    private fun toggle_read_only() {
        if (active_tab()?.locked == true) {
            app_toast.show(this, "这个文件在项目之外，以只读方式打开", app_toast.LENGTH_SHORT)
            return
        }
        user_read_only = !user_read_only
        state.read_only = user_read_only
    }

    private fun undo() {
        if (state.current_file_path != null) {
            editor.undo()
            update_history_state()
        }
    }

    private fun redo() {
        if (state.current_file_path != null) {
            editor.redo()
            update_history_state()
        }
    }

    private fun current_line_comment_action(): Boolean? {
        return current_line_comment_state()?.should_uncomment
    }

    /** 当前文件语言的行注释符(没有返回 null,注释按钮不显示) */
    private fun current_line_comment_token(): String? {
        val path = state.current_file_path ?: return null
        return com.jmwl.gostudio.plugins.host.language_registry_host.line_comment_for(File(path).name)
    }

    /** 当前文件语言的块注释符(open/close,没有返回 null,块注释按钮不显示) */
    private fun current_block_comment_tokens(): List<String>? {
        val path = state.current_file_path ?: return null
        val tokens = com.jmwl.gostudio.plugins.host.language_registry_host.block_comment_for(File(path).name) ?: return null
        return tokens.takeIf { it.size >= 2 }
    }

    private fun current_line_comment_state(): editor_line_comment_state? {
        if (state.current_file_path == null) return null
        val comment_token = current_line_comment_token() ?: return null

        val cursor = editor.cursor
        val text = editor.text
        val line_count = text.lineCount
        if (line_count <= 0) return null

        var start_line = cursor.leftLine.coerceIn(0, line_count - 1)
        var end_line = cursor.rightLine.coerceIn(0, line_count - 1)
        if (start_line > end_line) {
            val tmp = start_line
            start_line = end_line
            end_line = tmp
        }

        if (cursor.isSelected && cursor.rightColumn == 0 && end_line > start_line) {
            end_line--
        }

        val target_lines = (start_line..end_line).map { line -> line to text.getLineString(line) }
        return create_line_comment_state(target_lines, comment_token)
    }

    private fun toggle_line_comment() {
        if (state.read_only || state.current_file_path == null) return

        val comment_state = current_line_comment_state() ?: return
        val comment_token = comment_state.comment_token
        val text = editor.text

        text.beginBatchEdit()
        try {
            comment_state.lines.asReversed().forEach { (line, line_text) ->
                if (line_text.isBlank()) return@forEach

                val indent_length = line_comment_indent_length(line_text)
                if (comment_state.should_uncomment) {
                    if (!is_toggleable_line_comment(line_text, comment_token)) return@forEach

                    val after_indent = line_text.substring(indent_length)
                    when {
                        after_indent.startsWith("$comment_token ") ->
                            text.delete(line, indent_length, line, indent_length + comment_token.length + 1)
                        after_indent.startsWith(comment_token) ->
                            text.delete(line, indent_length, line, indent_length + comment_token.length)
                    }
                } else if (!is_line_commented(line_text, comment_token)) {
                    text.insert(line, indent_length, "$comment_token ")
                }
            }
        } finally {
            text.endBatchEdit()
        }

        update_history_state()
        editor.invalidate()
    }

    /** 块注释切换:给选中区域加上/去掉 open...close(语言声明了块注释符才可用) */
    private fun toggle_block_comment() {
        if (state.read_only || state.current_file_path == null) return

        val tokens = current_block_comment_tokens() ?: return
        val open_token = tokens[0]
        val close_token = tokens[1]
        val text = editor.text
        val cursor = editor.cursor
        if (!cursor.isSelected) return
        val start = cursor.left().index
        val end = cursor.right().index
        if (end <= start) return

        text.beginBatchEdit()
        try {
            val selected = text.toString().substring(start, end)
            val commented_range = com.jmwl.gostudio.editor.core.block_comment_range_of(selected, open_token, close_token)
            if (commented_range != null) {
                val close_start = start + commented_range.close_end_index - close_token.length
                text.delete(close_start, close_start + close_token.length)
                text.delete(start + commented_range.open_index, start + commented_range.open_index + open_token.length)
            } else {
                val end_position = text.getIndexer().getCharPosition(end)
                text.insert(end_position.line, end_position.column, close_token)
                val start_position = text.getIndexer().getCharPosition(start)
                text.insert(start_position.line, start_position.column, open_token)
            }
        } finally {
            text.endBatchEdit()
        }

        update_history_state()
        editor.invalidate()
    }

    /**
     * 浮动条「展开/折叠参数」：光标所在函数调用的括号内，
     * 把参数一行一个展开（Go 多行风格，尾逗号 + 闭括号单独一行），再点折叠回单行。
     * 纯文本变换（call_args_formatter），不依赖 gopls；一次替换保证一次 undo 可整体撤销。
     */
    private fun toggle_call_args_multiline() {
        if (state.read_only) return
        val file_path = state.current_file_path ?: return
        if (!file_path.endsWith(".go", ignoreCase = true)) {
            app_toast.show(this, "仅支持 Go 文件", app_toast.LENGTH_SHORT)
            return
        }

        val text = editor.text
        val content = text.toString()
        val cursor_index = editor.cursor.left().index
        val range = call_args_formatter.find_enclosing_call(content, cursor_index)
        if (range == null) {
            app_toast.show(this, "光标不在函数调用的括号内", app_toast.LENGTH_SHORT)
            return
        }
        val transform = call_args_formatter.format_call_args(content, cursor_index) ?: return

        text.beginBatchEdit()
        try {
            text.replace(range.open_offset, range.close_offset + 1, transform.new_call_text)
        } finally {
            text.endBatchEdit()
        }

        // 恢复光标到参数区内（展开：最后一个参数行尾逗号后；折叠：闭括号前）
        val new_index = (range.open_offset + transform.new_cursor).coerceIn(0, text.length)
        val indexer = text.indexer
        editor.setSelection(indexer.getCharLine(new_index), indexer.getCharColumn(new_index))
        update_history_state()
        editor.invalidate()
    }

    private fun insert_symbol(symbol: String) {
        if (state.read_only || state.current_file_path == null) return

        val commit_text = resolve_editor_symbol_commit_text(symbol)
        if (commit_text == "\t") {
            editor.indentOrCommitTab()
        } else if (symbol in setOf("()", "{}", "[]", "\"\"", "''")) {
            // 符号栏成对插入，并让光标停在中间；IME 的括号自动补全已关闭，避免出现重复右括号。
            editor.commitText(symbol, false, false)
            editor.setSelection(
                editor.cursor.leftLine,
                editor.cursor.leftColumn - symbol.length / 2
            )
        } else {
            editor.commitText(commit_text, false, false)
        }
        update_history_state()
    }

    /** 符号栏方向键：左/右移动一格（行首/行尾截断），上/下移动一行。
     *  目标行列号必须钳制到该行长度：从长行列号移到短行会越界崩溃（Content.charAt 越界）。 */
    private fun move_cursor_direction(direction: editor_cursor_move) {
        val line = editor.cursor.leftLine
        val column = editor.cursor.leftColumn
        val (target_line, target_column) = when (direction) {
            editor_cursor_move.LEFT ->
                line to (column - 1).coerceAtLeast(0)
            editor_cursor_move.RIGHT ->
                line to (column + 1).coerceAtMost(editor.text.getColumnCount(line))
            editor_cursor_move.UP ->
                line - 1 to column
            editor_cursor_move.DOWN ->
                line + 1 to column
        }
        val last_line = (editor.text.lineCount - 1).coerceAtLeast(0)
        val safe_line = target_line.coerceIn(0, last_line)
        editor.setSelection(safe_line, target_column.coerceAtMost(editor.text.getColumnCount(safe_line)))
    }

    private fun update_search(
        query: String,
        match_case: Boolean,
        whole_word: Boolean,
        regex: Boolean
    ): Boolean {
        val result = search_controller.update_search(query, match_case, whole_word, regex)
        result.status_text?.let { status -> state.status_text = status }
        return result.has_match
    }

    private fun goto_search_result(forward: Boolean) {
        search_controller.goto_search_result(forward)?.let { status ->
            state.status_text = status
        }
    }

    private fun replace_current_match(replacement: String) {
        val result = search_controller.replace_current_match(replacement)
        if (result.changed) update_history_state()
        result.status_text?.let { status -> state.status_text = status }
    }

    private fun replace_all_matches(replacement: String) {
        val result = search_controller.replace_all_matches(replacement)
        if (result.changed) update_history_state()
        result.status_text?.let { status -> state.status_text = status }
    }

    private fun clear_search() {
        search_controller.clear_search()
    }


    private suspend fun prepare_tab_editor_for_display(tab: editor_open_tab): CodeEditor {
        return tab_lifecycle.prepare_for_display(tab)
    }

    private fun prepare_tab_editor(tab: editor_open_tab): CodeEditor {
        return tab_lifecycle.prepare(tab)
    }

    private fun set_editor_document(content: Content) {
        tab_lifecycle.set_content(editor, content)
        schedule_block_end_hints_update()
    }

    private fun set_editor_content(content: String) {
        tab_lifecycle.set_content(editor, content)
        schedule_block_end_hints_update()
    }

    private fun schedule_block_end_hints_update() {
        block_hint_job?.cancel()
        if (!::editor.isInitialized || !state.editor_settings.block_end_hints || state.current_file_path == null || !is_go_file(state.current_file_path)) {
            if (::editor.isInitialized) editor.inlayHints = null
            return
        }

        val file_path = state.current_file_path
        val tab_editor = editor
        block_hint_job = lifecycleScope.launch {
            delay(block_end_hint_update_delay_ms)
            val hints = build_editor_block_end_hints(tab_editor) ?: return@launch
            if (file_path == state.current_file_path && editor === tab_editor) {
                editor.inlayHints = hints
            }
        }
    }

    private fun apply_textmate_language(file_path: String) {
        val scope_name = com.jmwl.gostudio.plugins.host.language_registry_host.scope_name_for(File(file_path).name)
        val current_textmate_language = current_textmate_language()

        if (current_textmate_scope == scope_name && current_textmate_language != null) {
            apply_textmate_language_settings(current_textmate_language, state.editor_settings, file_path)
            editor.setEditorLanguage(current_textmate_language)
            apply_current_editor_behavior_settings(editor, state.editor_settings)
            return
        }

        val language = create_configured_textmate_language(file_path)
        editor.setEditorLanguage(language)

        current_textmate_scope = scope_name
        apply_current_editor_behavior_settings(editor, state.editor_settings)
    }

    private fun current_textmate_language(target: CodeEditor = editor): TextMateLanguage? {
        return when (val language = target.editorLanguage) {
            is TextMateLanguage -> language
            is LspLanguage -> language.wrapperLanguage as? TextMateLanguage
            else -> null
        }
    }

    /** 未登记语言的文件按纯文本处理(不再默认当成 Go) */
    private fun create_configured_textmate_language(file_path: String): TextMateLanguage? {
        val language = gostudio_application.instance.create_textmate_language(file_path) ?: return null
        apply_textmate_language_settings(language, state.editor_settings, file_path)
        return language
    }

    private fun clear_editor_diagnostics() {
        if (::editor.isInitialized) {
            editor.diagnostics = null
        }
    }

    private fun update_history_state() {
        state.can_undo = state.current_file_path != null && editor.isUndoEnabled && editor.canUndo()
        state.can_redo = state.current_file_path != null && editor.isUndoEnabled && editor.canRedo()
    }

    private companion object {
        private const val block_end_hint_update_delay_ms = 180L
        private const val initial_editor_styles_timeout_ms = 800L
    }

}
