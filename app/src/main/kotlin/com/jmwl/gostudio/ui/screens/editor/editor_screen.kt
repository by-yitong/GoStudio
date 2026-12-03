package com.jmwl.gostudio.ui.screens.editor
import android.app.Activity
import com.jmwl.gostudio.editor.model.editor_tab_item
import com.jmwl.gostudio.editor.model.editor_file_node
import com.jmwl.gostudio.editor.model.default_symbol_bar_snippets
import com.jmwl.gostudio.editor.model.default_symbol_bar_symbols
import com.jmwl.gostudio.project.project_ide_config
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.components.markdown_text
import com.jmwl.gostudio.ui.components.page_motion
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.theme.motion
import com.jmwl.gostudio.pluginruntime.tool_placements
import com.jmwl.gostudio.ui.dialogs.editor.editor_create_entry_dialog
import com.jmwl.gostudio.ui.dialogs.editor.editor_create_file_template
import com.jmwl.gostudio.plugins.host.ai_entry_action
import com.jmwl.gostudio.plugins.host.ai_entry_route_of
import com.jmwl.gostudio.plugins.host.ai_entry_visible
import com.jmwl.gostudio.plugins.host.assistant_registry
import com.jmwl.gostudio.plugins.host.editor_file_opener
import com.jmwl.gostudio.plugins.host.editor_project_holder
import com.jmwl.gostudio.plugins.host.editor_side_panel_host
import com.jmwl.gostudio.plugins.host.plugin_command_launcher
import com.jmwl.gostudio.plugins.host.plugin_view_host
import com.jmwl.gostudio.plugins.host.plugin_view_scope
import com.jmwl.gostudio.plugins.host.run_menu_command
import com.jmwl.gostudio.plugins.host.side_panel_request
import com.jmwl.gostudio.ui.toast.app_toast
import kotlinx.coroutines.launch
import io.github.rosemoe.sora.event.EventReceiver
import io.github.rosemoe.sora.event.PublishSearchResultEvent
import io.github.rosemoe.sora.widget.CodeEditor
import kotlin.math.roundToInt
private enum class editor_create_dialog_type { FILE, FOLDER }
private data class editor_create_dialog_request(
    val type: editor_create_dialog_type,
    val parent_path: String
)
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun editor_screen(
    project_name: String,
    project_root_path: String,
    editor: CodeEditor,
    current_file_name: String,
    cursor_line_provider: () -> Int,
    cursor_column_provider: () -> Int,
    cursor_selected_provider: () -> Boolean,
    has_changes: Boolean,
    loading: Boolean,
    read_only: Boolean,
    can_undo: Boolean,
    can_redo: Boolean,
    file_nodes: List<editor_file_node>,
    expanded_paths: Set<String>,
    file_tree_loading: Boolean,
    project_exists: Boolean,
    has_open_file: Boolean,
    tabs: List<editor_tab_item>,
    selected_tab_path: String?,
    toolbar_visible: Boolean,
    output_panel_state: editor_output_panel_state,
    terminal_cwd: String,
    terminal_extra_environment: Map<String, String>,
    on_toggle_toolbar: () -> Unit,
    on_project_config_apply: (project_ide_config, (String?) -> Unit) -> Unit,
    on_project_config_compile: (project_ide_config) -> Unit = {},
    on_compile_cancel: () -> Unit = {},
    compile_dialog_state: editor_compile_dialog_state? = null,
    is_app_project: Boolean = false,
    on_select_tab: (String) -> Unit,
    on_pin_tab: (String) -> Unit,
    on_close_tab: (String) -> Unit,
    on_close_other_tabs: (String) -> Unit,
    on_close_all_tabs: () -> Unit,
    on_reorder_tabs: (List<String>) -> Unit = {},
    on_build: () -> Unit,
    on_run: () -> Unit,
    can_go_back: Boolean = false,
    on_go_back: () -> Unit = {},
    plugin_task_running: Boolean = false,
    on_stop_plugin_tasks: () -> Unit = {},
    menu_project_kind: String? = null,
    project_kind: com.jmwl.gostudio.pluginruntime.project_kind_def? = null,
    project_config_open_trigger: Int = 0,
    markdown_preview_toggle_trigger: Int = 0,
    on_save: () -> Unit,
    on_format: () -> Unit,
    on_toggle_call_args: () -> Unit = {},
    on_toggle_read_only: () -> Unit,
    on_undo: () -> Unit,
    on_redo: () -> Unit,
    on_search_change: (String, Boolean, Boolean, Boolean) -> Boolean,
    on_search_previous: () -> Unit,
    on_search_next: () -> Unit,
    on_replace_current: (String) -> Unit,
    on_replace_all: (String) -> Unit,
    on_clear_search: () -> Unit,
    on_insert_symbol: (String) -> Unit,
    on_move_cursor: (editor_cursor_move) -> Unit,
    symbol_bar_symbols: List<String> = default_symbol_bar_symbols,
    symbol_bar_snippets: List<Pair<String, String>> = default_symbol_bar_snippets,
    on_toggle_comment: () -> Unit = {},
    on_ai_fix_diagnostics: () -> Unit = {},
    on_create_file: (String, String, editor_create_file_template) -> Unit,
    on_create_folder: (String, String) -> Unit,
    on_refresh_files: (String) -> Unit,
    on_rename_file_tree_node: (String, String) -> Unit,
    on_delete_file_tree_node: (String) -> Unit,
    on_directory_click: (String) -> Unit,
    on_file_click: (String) -> Unit,
    on_file_position_click: (String, Int, Int) -> Unit,
    on_log_line_click: (String) -> Unit = {},
    structure_file_name: String? = null,
    structure_symbols: List<com.jmwl.gostudio.editor.core.editor_outline_symbol> = emptyList(),
    on_structure_navigate: (Int) -> Unit = {},
    on_project_search: suspend (String, com.jmwl.gostudio.project.project_search_options) -> List<com.jmwl.gostudio.project.project_search_hit> = { _, _ -> emptyList() },
    file_diagnostics: List<com.jmwl.gostudio.lsp.gopls.gopls_diagnostic> = emptyList(),
    on_diagnostic_click: (com.jmwl.gostudio.lsp.gopls.gopls_diagnostic) -> Unit = {},
    log_dock_open_trigger: Int = 0
) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    var drawer_open by remember { mutableStateOf(false) }
    var drawer_width by remember { mutableStateOf(300.dp) }
    var selected_tool by remember { mutableStateOf(editor_sidebar_keys.FILE) }
    val coroutine_scope = rememberCoroutineScope()
    var search_visible by remember { mutableStateOf(false) }
    val is_markdown_file = selected_tab_path?.lowercase()?.let {
        it.endsWith(".md") || it.endsWith(".markdown")
    } == true
    var markdown_preview_enabled by remember(selected_tab_path) { mutableStateOf(true) }
    val show_markdown_preview = has_open_file && is_markdown_file && markdown_preview_enabled
    var search_query by remember { mutableStateOf("") }
    var search_replace_text by remember { mutableStateOf("") }
    var search_expanded by remember { mutableStateOf(false) }
    var search_match_case by remember { mutableStateOf(false) }
    var search_whole_word by remember { mutableStateOf(false) }
    var search_regex by remember { mutableStateOf(false) }
    var search_has_match by remember { mutableStateOf(false) }
    var search_panel_offset by remember { mutableStateOf(Offset.Zero) }
    var create_dialog_request by remember { mutableStateOf<editor_create_dialog_request?>(null) }
    var show_project_config by remember { mutableStateOf(false) }
    val registry_assistants by com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry.assistants.collectAsState()
    val runtime_states by com.jmwl.gostudio.plugins.host.plugin_host.runtime.states.collectAsState()
    val default_assistant = remember(registry_assistants, runtime_states) { assistant_registry.default() }
    DisposableEffect(Unit) {
        editor_side_panel_host.attach()
        onDispose { editor_side_panel_host.detach() }
    }
    val side_panel_request by editor_side_panel_host.current.collectAsState()
    var kept_side_panel_request by remember { mutableStateOf<side_panel_request?>(null) }
    if (side_panel_request != null) {
        kept_side_panel_request = side_panel_request
    }
    val menu_context = com.jmwl.gostudio.pluginruntime.menu_context(
        project_kind = menu_project_kind,
        file = selected_tab_path
    )
    val registry_commands_for_menu = com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry.commands.collectAsState().value
    val building_for_menu by com.jmwl.gostudio.plugins.host.editor_build_state.building.collectAsState()
    val go_project_for_menu by com.jmwl.gostudio.plugins.host.editor_project_state.go_project.collectAsState()
    val more_commands = remember(menu_context, registry_commands_for_menu, building_for_menu, go_project_for_menu) {
        com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry.menu("editor.more", menu_context)
    }
    val toolbar_commands = editor_menu_commands("editor.toolbar", menu_context)
    val registry_menu_actions = editor_menu_commands(
        "project.actions",
        com.jmwl.gostudio.pluginruntime.menu_context(project_kind = menu_project_kind, file = null)
    )
    val show_run_build = project_kind == null ||
        project_kind.id == com.jmwl.gostudio.project.project_kind_resolver.default_kind_id ||
        project_kind.actions.containsKey("run")
    val registry_commands = com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry.commands.collectAsState().value
    val kind_action_commands = remember(project_kind, registry_commands) {
        val kind = project_kind ?: return@remember emptyList<com.jmwl.gostudio.pluginruntime.command_def>()
        kind.actions.filterKeys { it != "run" }.values.mapNotNull { action_command_id ->
            registry_commands.firstOrNull { it.owner == kind.owner && it.id == action_command_id }
        }
    }
    val project_action_commands = (kind_action_commands + registry_menu_actions).distinctBy { it.key }
    val registry_views = editor_plugin_registry_views()
    val plugin_panels = remember(registry_views) {
        editor_limited_views(registry_views, "editor.panel")
    }
    fun close_plugin_panel() {
        selected_tool = editor_sidebar_keys.FILE
    }
    fun run_menu_command_from_ui(def: com.jmwl.gostudio.pluginruntime.command_def, file: String?) {
        com.jmwl.gostudio.plugins.host.plugin_host.scope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                run_menu_command(
                    def,
                    com.jmwl.gostudio.pluginapi.CommandArgs(
                        project = com.jmwl.gostudio.plugins.host.editor_project_holder.current,
                        file = file,
                        params = emptyMap()
                    )
                )
            }
        }
    }
    fun open_ai_from_toolbar() {
        val route = ai_entry_route_of(ai_entry_action.toolbar, default_assistant) ?: return
        coroutine_scope.launch {
            val launched = plugin_command_launcher.launch(
                route.owner,
                route.command_id,
                editor_project_holder.current,
                selected_tab_path,
                mapOf("source" to "toolbar")
            )
            if (!launched) {
                app_toast.show(context, "AI 助手未就绪", app_toast.LENGTH_SHORT)
            }
        }
    }
    val toolbar_tool_entries = editor_plugin_tool_entries(tool_placements.TOOLBAR)
    val more_tool_entries = editor_plugin_tool_entries(tool_placements.MORE)
    var active_tool by remember { mutableStateOf<com.jmwl.gostudio.ui.dialogs.editor.editor_tool_entry?>(null) }
    val file_tree_extra_actions = remember(menu_project_kind) {
        { path: String ->
            com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry
                .menu("fileTree.context", com.jmwl.gostudio.pluginruntime.menu_context(menu_project_kind, path))
                .map { def ->
                    com.jmwl.gostudio.ui.dialogs.editor.file_tree_extra_action(
                        title = def.title,
                        icon = editor_command_icon(def),
                        on_click = { run_menu_command_from_ui(def, path) }
                    )
                }
        }
    }
    LaunchedEffect(project_config_open_trigger) {
        if (project_config_open_trigger > 0) show_project_config = true
    }
    LaunchedEffect(markdown_preview_toggle_trigger) {
        if (markdown_preview_toggle_trigger > 0) markdown_preview_enabled = !markdown_preview_enabled
    }
    var editor_focused by remember { mutableStateOf(false) }
    val terminal_state = remember_editor_terminal_state()
    val drawer_progress = remember { Animatable(0f) }
    var drawer_edge_dragging by remember { mutableStateOf(false) }
    var ai_edge_swipe_distance by remember { mutableStateOf(0f) }
    var dock_height_px by remember { mutableFloatStateOf(0f) }
    val safe_project_name = project_name.ifBlank { "项目" }
    val density = LocalDensity.current
    val drawer_width_px = with(density) { drawer_width.toPx() }
    val edge_swipe_zone_px = with(density) { 20.dp.toPx() }
    val ai_open_threshold_px = with(density) { 64.dp.toPx() }
    val drawer_progress_value = drawer_progress.value
    val editor_offset_px = (drawer_width_px * drawer_progress_value).roundToInt()
    val sidebar_offset_px = (-(drawer_width_px * (1f - drawer_progress_value))).roundToInt()
    val ime_visible = WindowInsets.ime.getBottom(density) > 0
    val show_symbol_bar = has_open_file && editor_focused && ime_visible
    LaunchedEffect(show_markdown_preview) {
        if (show_markdown_preview) {
            editor.clearFocus()
            editor_focused = false
            search_visible = false
        }
    }
    LaunchedEffect(drawer_open) {
        if (drawer_open) {
            editor.clearFocus()
            editor_focused = false
        }
        drawer_progress.animateTo(
            targetValue = if (drawer_open) 1f else 0f,
            animationSpec = tween(motion.SLOW, easing = motion.quiet)
        )
    }
    BackHandler(enabled = output_panel_state.dock_level != editor_log_dock_level.COLLAPSED) {
        output_panel_state.collapse()
    }
    BackHandler(enabled = drawer_open) { drawer_open = false }
    DisposableEffect(Unit) {
        editor_file_opener.before_open = { drawer_open = false }
        onDispose { editor_file_opener.before_open = null }
    }
    LaunchedEffect(log_dock_open_trigger) {
        if (log_dock_open_trigger > 0) output_panel_state.reveal(editor_output_tab.Output.key)
    }
    LaunchedEffect(output_panel_state.task_running) {
        if (output_panel_state.task_running) output_panel_state.reveal(editor_output_tab.Output.key)
    }
    LaunchedEffect(Unit) {
        com.jmwl.gostudio.plugins.host.editor_task_store.started.collect { task ->
            if (task.project_root == project_root_path) output_panel_state.task_started()
        }
    }
    LaunchedEffect(plugin_task_running) {
        output_panel_state.plugin_task_running = plugin_task_running
    }
    var dock_was_open by remember { mutableStateOf(false) }
    LaunchedEffect(output_panel_state.dock_level, ime_visible) {
        val dock_open = output_panel_state.dock_level != editor_log_dock_level.COLLAPSED
        if (dock_open && !dock_was_open && !ime_visible) {
            editor.clearFocus()
            editor_focused = false
        }
        dock_was_open = dock_open
    }
    val dock_open_visible =
        output_panel_state.dock_level != editor_log_dock_level.COLLAPSED && !ime_visible
    BackHandler(enabled = show_project_config) { show_project_config = false }
    BackHandler(enabled = side_panel_request != null) { editor_side_panel_host.close(null) }
    LaunchedEffect(search_visible) {
        if (search_visible) {
            search_expanded = false
            search_panel_offset = Offset.Zero
        }
    }
    LaunchedEffect(has_open_file) {
        if (!has_open_file) {
            search_visible = false
        }
    }
    DisposableEffect(editor) {
        val receipt = editor.subscribeEvent(PublishSearchResultEvent::class.java, EventReceiver { event, _ ->
            search_has_match = runCatching {
                val searcher = event.getSearcher()
                searcher.hasQuery() && searcher.matchedPositionCount > 0
            }.getOrDefault(false)
        })
        onDispose { receipt.unsubscribe() }
    }
    LaunchedEffect(search_visible, has_open_file, search_query, search_match_case, search_whole_word, search_regex) {
        if (search_visible && has_open_file) {
            search_has_match = on_search_change(search_query, search_match_case, search_whole_word, search_regex)
        } else {
            search_has_match = false
            on_clear_search()
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.editor_bg)
                .offset { IntOffset(editor_offset_px, 0) }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.statusBarsPadding()) {
                    AnimatedVisibility(
                        visible = toolbar_visible,
                        enter = slideInVertically(
                            animationSpec = tween(motion.BASE, easing = motion.quiet),
                            initialOffsetY = { -it }
                        ) + expandVertically(
                            animationSpec = tween(motion.BASE, easing = motion.quiet),
                            expandFrom = Alignment.Top
                        ),
                        exit = slideOutVertically(
                            animationSpec = tween(motion.BASE, easing = motion.quiet),
                            targetOffsetY = { -it }
                        ) + shrinkVertically(
                            animationSpec = tween(motion.BASE, easing = motion.quiet),
                            shrinkTowards = Alignment.Top
                        )
                    ) {
                        editor_top_bar(
                            project_name = safe_project_name,
                            read_only = read_only,
                            has_open_file = has_open_file,
                            on_toggle_drawer = { drawer_open = !drawer_open },
                            drawer_fraction = { drawer_progress.value },
                            on_build = on_build,
                            on_run = on_run,
                            show_run_build = show_run_build,
                            can_go_back = can_go_back,
                            on_go_back = on_go_back,
                            build_running = output_panel_state.task_running,
                            build_stopping = output_panel_state.task_stopping,
                            on_toggle_read_only = on_toggle_read_only,
                            on_open_ai = { open_ai_from_toolbar() },
                            show_ai_button = ai_entry_visible(ai_entry_action.toolbar, default_assistant),
                            plugin_task_running = plugin_task_running,
                            on_stop_plugin_tasks = on_stop_plugin_tasks,
                            toolbar_commands = toolbar_commands,
                            project_action_commands = project_action_commands,
                            more_commands = more_commands,
                            tools = more_tool_entries,
                            on_run_command = { command -> run_menu_command_from_ui(command, selected_tab_path) },
                            on_open_tool = { active_tool = it }
                        )
                    }
                    if (has_open_file && !show_markdown_preview) {
                        editor_toolbar(
                            can_undo = can_undo,
                            can_redo = can_redo,
                            has_changes = has_changes,
                            can_format = !read_only,
                            format_selection_provider = cursor_selected_provider,
                            search_active = search_visible,
                            on_undo = on_undo,
                            on_redo = on_redo,
                            on_save = on_save,
                            on_format = on_format,
                            on_toggle_call_args = on_toggle_call_args,
                            on_toggle_search = { search_visible = !search_visible },
                            tools = toolbar_tool_entries,
                            on_open_tool = { active_tool = it }
                        )
                    }
                    if (has_open_file) {
                        editor_tabs_bar(
                            tabs = tabs,
                            selected_tab_path = selected_tab_path,
                            toolbar_visible = toolbar_visible,
                            on_toggle_toolbar = on_toggle_toolbar,
                            on_select_tab = on_select_tab,
                            on_pin_tab = on_pin_tab,
                            on_close_tab = on_close_tab,
                            on_close_other_tabs = on_close_other_tabs,
                            on_close_all_tabs = on_close_all_tabs,
                            on_reorder_tabs = on_reorder_tabs
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    if (show_markdown_preview) {
                        markdown_preview_panel(
                            text = editor.text.toString(),
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (has_open_file) {
                        code_editor_panel(
                            editor = editor,
                            modifier = Modifier.fillMaxSize(),
                            on_focus_change = { focused -> editor_focused = focused }
                        )
                        if (!dock_open_visible) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 8.dp, bottom = 6.dp + with(density) { dock_height_px.toDp() })
                            ) {
                                editor_cursor_position_chip(
                                    cursor_line_provider = cursor_line_provider,
                                    cursor_column_provider = cursor_column_provider
                                )
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = search_visible,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp)
                                .offset {
                                    IntOffset(
                                        search_panel_offset.x.roundToInt(),
                                        search_panel_offset.y.roundToInt()
                                    )
                                }
                        ) {
                            editor_search_panel(
                                query = search_query,
                                replacement = search_replace_text,
                                expanded = search_expanded,
                                match_case = search_match_case,
                                whole_word = search_whole_word,
                                regex = search_regex,
                                has_match = search_has_match,
                                replace_enabled = !read_only,
                                on_query_change = { search_query = it },
                                on_replacement_change = { search_replace_text = it },
                                on_expanded_change = { search_expanded = it },
                                on_match_case_change = { search_match_case = it },
                                on_whole_word_change = { enabled ->
                                    search_whole_word = enabled
                                    if (enabled) search_regex = false
                                },
                                on_regex_change = { enabled ->
                                    search_regex = enabled
                                    if (enabled) search_whole_word = false
                                },
                                on_previous = on_search_previous,
                                on_next = on_search_next,
                                on_replace_current = { on_replace_current(search_replace_text) },
                                on_replace_all = { on_replace_all(search_replace_text) },
                                on_close = { search_visible = false },
                                on_drag = { drag_amount -> search_panel_offset += drag_amount }
                            )
                        }
                    } else {
                        empty_editor_placeholder(
                            text = if (loading) "正在加载..." else "未打开任何文件",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    editor_log_dock(
                        state = output_panel_state,
                        plugin_views = editor_limited_views(registry_views, "editor.output"),
                        on_plugin_unavailable = {},
                        file_name = structure_file_name,
                        diagnostics = file_diagnostics,
                        on_diagnostic_click = { diagnostic ->
                            output_panel_state.collapse()
                            on_diagnostic_click(diagnostic)
                        },
                        on_ai_fix_diagnostics = on_ai_fix_diagnostics,
                        show_ai_fix = ai_entry_visible(ai_entry_action.diagnostics, default_assistant),
                        on_height_change = { dock_height_px = it },
                        hidden = ime_visible,
                        on_line_click = on_log_line_click,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (show_symbol_bar) {
                    editor_symbol_bar(
                        on_insert = on_insert_symbol,
                        on_move_cursor = on_move_cursor,
                        symbols = symbol_bar_symbols,
                        snippets = symbol_bar_snippets,
                        on_toggle_comment = on_toggle_comment
                    )
                }
                Spacer(modifier = Modifier.navigationBarsPadding())
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(20.dp)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (drawer_edge_dragging) {
                                drawer_edge_dragging = false
                                if (drawer_progress.value > 0.35f) {
                                    drawer_open = true
                                } else if (!drawer_open) {
                                    coroutine_scope.launch {
                                        drawer_progress.animateTo(0f, tween(motion.SLOW, easing = motion.quiet))
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            if (drawer_edge_dragging) {
                                drawer_edge_dragging = false
                                if (drawer_progress.value > 0.35f) {
                                    drawer_open = true
                                } else if (!drawer_open) {
                                    coroutine_scope.launch {
                                        drawer_progress.animateTo(0f, tween(motion.SLOW, easing = motion.quiet))
                                    }
                                }
                            }
                        }
                    ) { change, drag_amount ->
                        change.consume()
                        if (!drawer_open && side_panel_request == null) {
                            drawer_edge_dragging = true
                            val next = (drawer_progress.value + drag_amount / drawer_width_px)
                                .coerceIn(0f, 1f)
                            coroutine_scope.launch { drawer_progress.snapTo(next) }
                        }
                    }
                }
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(bottom = with(density) { dock_height_px.toDp() })
                .width(20.dp)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { ai_edge_swipe_distance = 0f }
                    ) { change, drag_amount ->
                        change.consume()
                        if (!drawer_open && side_panel_request == null) {
                            ai_edge_swipe_distance += drag_amount
                            if (ai_edge_swipe_distance <= -ai_open_threshold_px) {
                                ai_edge_swipe_distance = 0f
                                open_ai_from_toolbar()
                            }
                        }
                    }
                }
        )
        if (drawer_open || drawer_progress_value > 0f) {
            editor_sidebar(
                drawer_width = drawer_width,
                drawer_offset_px = sidebar_offset_px,
                selected_tool = selected_tool,
                plugin_panels = plugin_panels,
                on_plugin_panel_unavailable = { close_plugin_panel() },
                file_tree_extra_actions = file_tree_extra_actions,
                terminal_state = terminal_state,
                terminal_cwd = terminal_cwd,
                terminal_extra_environment = terminal_extra_environment,
                project_root_path = project_root_path,
                file_nodes = file_nodes,
                expanded_paths = expanded_paths,
                file_tree_loading = file_tree_loading,
                project_exists = project_exists,
                structure_file_name = structure_file_name,
                structure_symbols = structure_symbols,
                on_structure_navigate = { line ->
                    drawer_open = false
                    on_structure_navigate(line)
                },
                on_project_search = on_project_search,
                on_tool_selected = { selected_tool = it },
                on_new_file = { parent_path ->
                    create_dialog_request = editor_create_dialog_request(editor_create_dialog_type.FILE, parent_path)
                },
                on_new_folder = { parent_path ->
                    create_dialog_request = editor_create_dialog_request(editor_create_dialog_type.FOLDER, parent_path)
                },
                on_refresh = on_refresh_files,
                on_rename_node = on_rename_file_tree_node,
                on_delete_node = on_delete_file_tree_node,
                on_directory_click = on_directory_click,
                on_file_click = { path ->
                    drawer_open = false
                    on_file_click(path)
                },
                on_file_position_click = { path, line, column ->
                    drawer_open = false
                    on_file_position_click(path, line, column)
                },
                on_drag = { drag_amount ->
                    drawer_width = (drawer_width.value + drag_amount.x).coerceIn(300f, 480f).dp
                }
            )
        }
        if (drawer_open) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = drawer_width)
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { drawer_open = false })
                    }
            )
        }
        create_dialog_request?.let { request ->
            editor_create_entry_dialog(
                is_folder = request.type == editor_create_dialog_type.FOLDER,
                on_confirm = { name, template ->
                    create_dialog_request = null
                    if (request.type == editor_create_dialog_type.FOLDER) {
                        on_create_folder(request.parent_path, name)
                    } else {
                        on_create_file(request.parent_path, name, template)
                    }
                },
                on_dismiss = { create_dialog_request = null }
            )
        }
        active_tool?.let { tool ->
            com.jmwl.gostudio.ui.dialogs.editor.editor_tool_dialog(
                tool = tool,
                on_dismiss = { active_tool = null }
            )
        }
        AnimatedVisibility(
            visible = show_project_config,
            enter = page_motion.push_enter(),
            exit = page_motion.pop_exit()
        ) {
            editor_project_config_panel(
                project_root_path = project_root_path,
                is_app_project = is_app_project,
                on_close = { show_project_config = false },
                on_apply = on_project_config_apply,
                on_compile = on_project_config_compile,
                on_compile_cancel = on_compile_cancel,
                compile_state = compile_dialog_state,
                modifier = Modifier.fillMaxSize()
            )
        }
        AnimatedVisibility(
            visible = side_panel_request != null,
            enter = page_motion.push_enter(),
            exit = page_motion.pop_exit()
        ) {
            val request = kept_side_panel_request
            if (request != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.editor_bg)
                        .statusBarsPadding()
                ) {
                    val activity = LocalContext.current as? Activity
                    val side_scope = remember(request.token) {
                        plugin_view_scope(
                            plugin = request.plugin,
                            project = editor_project_holder.current,
                            input = request.input,
                            activity = activity,
                            container = com.jmwl.gostudio.pluginapi.UiContainers.EDITOR_SIDE,
                            on_title = {},
                            on_close = { result -> editor_side_panel_host.close(result) }
                        )
                    }
                    plugin_view_host(
                        owner = request.owner,
                        view_id = request.view_id,
                        scope = side_scope,
                        on_unavailable = { editor_side_panel_host.close(null) }
                    )
                }
            }
        }
    }
}
@Composable
private fun markdown_preview_panel(
    text: String,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    Box(
        modifier = modifier
            .background(colors.editor_bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        if (text.isBlank()) {
            Text(
                text = "空白 Markdown 文件",
                color = colors.editor_hint,
                fontSize = 14.sp
            )
        } else {
            markdown_text(
                text = text,
                color = colors.editor_text
            )
        }
    }
}
@Composable
private fun editor_cursor_position_chip(
    cursor_line_provider: () -> Int,
    cursor_column_provider: () -> Int
) {
    cursor_chip(
        line = cursor_line_provider(),
        column = cursor_column_provider()
    )
}