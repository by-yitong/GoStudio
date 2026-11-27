package com.jmwl.gostudio.ui.screens.editor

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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.ui.screens.ai.ai_markdown_text
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.theme.motion
import com.jmwl.gostudio.ui.dialogs.editor.editor_create_entry_dialog
import com.jmwl.gostudio.ui.dialogs.editor.editor_create_file_template
import com.jmwl.gostudio.ui.dialogs.editor.to_editor_tool_entry
import com.jmwl.gostudio.plugins.host.run_menu_command
import com.jmwl.gostudio.plugins.enabled_tools
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.tools.tool_engine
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
    /**
     * 光标状态以 provider/StateFlow 传入，在最小的叶子组合里读取：
     * 若直接以 Int/Boolean 参数传入，每次光标移动都会让整个 editor_screen 重组
     * （顶栏/标签栏/输出面板全部重新执行），造成主线程过慢、拖动光标卡顿。
     */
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
    on_project_config_apply: (project_ide_config, () -> Unit) -> Unit,
    /** 项目配置页「编译」：按面板当前配置交叉编译并导出 */
    on_project_config_compile: (project_ide_config) -> Unit = {},
    on_compile_cancel: () -> Unit = {},
    compile_dialog_state: editor_compile_dialog_state? = null,
    is_app_project: Boolean = false,
    on_select_tab: (String) -> Unit,
    on_pin_tab: (String) -> Unit,
    on_close_tab: (String) -> Unit,
    on_close_other_tabs: (String) -> Unit,
    on_close_all_tabs: () -> Unit,
    on_build: () -> Unit,
    on_run: () -> Unit,
    /** 当前项目有插件任务在跑:运行按钮显示停止 */
    plugin_task_running: Boolean = false,
    on_stop_plugin_tasks: () -> Unit = {},
    /** 菜单上下文的项目类型(当前项目配置里的 template,内置 go) */
    menu_project_kind: String? = null,
    /** project_kind_resolver 判定出的项目类型;决定运行按钮可见性与动作列表 */
    project_kind: com.jmwl.gostudio.pluginruntime.project_kind_def? = null,
    /** 外部想打开项目配置页时 +1 */
    project_config_open_trigger: Int = 0,
    /** 外部想切换 Markdown 预览时 +1 */
    markdown_preview_toggle_trigger: Int = 0,
    on_save: () -> Unit,
    on_format: () -> Unit,
    /** 浮动条「展开/折叠参数」：把光标所在调用的参数展开为 Go 多行风格/折叠回单行 */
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
    /** 符号栏方向键：左/右/上/下移动光标一格 */
    on_move_cursor: (editor_cursor_move) -> Unit,
    /** 符号栏第一行符号与第二行快捷片段（来自编辑器设置，可自定义） */
    symbol_bar_symbols: List<String> = default_symbol_bar_symbols,
    symbol_bar_snippets: List<Pair<String, String>> = default_symbol_bar_snippets,
    /** 长按符号栏 // ：注释/取消注释当前行 */
    on_toggle_comment: () -> Unit = {},
    /** 错误面板「AI 修复」：把当前文件全部诊断发给 AI 修复 */
    on_ai_fix_diagnostics: () -> Unit = {},
    on_create_file: (String, String, editor_create_file_template) -> Unit,
    on_create_folder: (String, String) -> Unit,
    on_refresh_files: (String) -> Unit,
    on_rename_file_tree_node: (String, String) -> Unit,
    on_delete_file_tree_node: (String) -> Unit,
    on_directory_click: (String) -> Unit,
    on_file_click: (String) -> Unit,
    on_file_position_click: (String, Int, Int) -> Unit,
    structure_file_name: String? = null,
    structure_symbols: List<com.jmwl.gostudio.editor.core.editor_outline_symbol> = emptyList(),
    on_structure_navigate: (Int) -> Unit = {},
    on_project_search: suspend (String) -> List<editor_project_search_hit> = { emptyList() },
    file_diagnostics: List<com.jmwl.gostudio.lsp.gopls.gopls_diagnostic> = emptyList(),
    on_diagnostic_click: (com.jmwl.gostudio.lsp.gopls.gopls_diagnostic) -> Unit = {},
    ai_agent: com.jmwl.gostudio.ai.ai_agent_loop? = null,
    on_open_ai_settings: () -> Unit = {},
    ai_current_choice: com.jmwl.gostudio.ai.ai_model_choice = com.jmwl.gostudio.ai.ai_model_choice(
        provider = com.jmwl.gostudio.ai.ai_provider.ZHIPU, model = "", base_url = "", api_key = "", label = "未配置"
    ),
    ai_instances: List<com.jmwl.gostudio.ai.provider_instance> = emptyList(),
    on_ai_model_choice: (com.jmwl.gostudio.ai.ai_model_choice) -> Unit = {},
    ai_global_prompts_dir: java.io.File? = null,
    ai_project_prompts_dir: java.io.File? = null,
    /** 递增触发器：外部想让 AI 弹窗打开时把这个值 +1 */
    ai_open_trigger: Int = 0,
    /** 递增触发器：外部想让左侧日志栏打开时把这个值 +1（构建/打包前自动弹出） */
    sidebar_log_open_trigger: Int = 0,
    /** 递增触发器：App 编译完成并进入运行界面后切走编译日志 */
    sidebar_log_close_trigger: Int = 0,
    /** AI 设置覆盖层打开或正在退出时，禁用 AI 页自身返回处理 */
    ai_settings_visible: Boolean = false
) {
    val colors = app_theme_provider.colors
    var drawer_open by remember { mutableStateOf(false) }
    var drawer_width by remember { mutableStateOf(300.dp) }
    var selected_tool by remember { mutableStateOf(editor_sidebar_keys.FILE) }
    val coroutine_scope = rememberCoroutineScope()
    var search_visible by remember { mutableStateOf(false) }
    val is_markdown_file = selected_tab_path?.lowercase()?.let {
        it.endsWith(".md") || it.endsWith(".markdown")
    } == true
    // Markdown 文件默认进入预览；切换文件时重新初始化模式。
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
    var show_ai_page by remember { mutableStateOf(false) }
    var show_project_config by remember { mutableStateOf(false) }
    // 全屏 Git 页（提交历史/分支），由 Git 面板顶栏入口打开
    var show_git_page by remember { mutableStateOf(false) }
    var git_page_initial_tab by remember { mutableStateOf(git_page_tab.HISTORY) }

    val menu_context = com.jmwl.gostudio.pluginruntime.menu_context(
        project_kind = menu_project_kind,
        file = selected_tab_path
    )
    val registry_commands_for_menu = com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry.commands.collectAsState().value
    val building_for_menu by com.jmwl.gostudio.plugins.host.editor_build_state.building.collectAsState()
    val more_commands = remember(menu_context, registry_commands_for_menu, building_for_menu) {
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

    var data_tools by remember { mutableStateOf(plugin_manager.enabled_tools(tool_engine.supported_kinds)) }
    DisposableEffect(Unit) {
        val listener = {
            data_tools = plugin_manager.enabled_tools(tool_engine.supported_kinds)
            Unit
        }
        plugin_manager.add_listener(listener)
        onDispose { plugin_manager.remove_listener(listener) }
    }
    val registry_tools = editor_plugin_registry_tools()
    val tool_entries = data_tools.map { it.to_editor_tool_entry() } +
        registry_tools.map { it.to_editor_tool_entry() }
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

    LaunchedEffect(ai_open_trigger) {
        if (ai_open_trigger > 0) show_ai_page = true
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

    // 抽屉打开时返回键先关闭抽屉
    BackHandler(enabled = drawer_open) { drawer_open = false }

    LaunchedEffect(sidebar_log_open_trigger) {
        if (sidebar_log_open_trigger > 0) {
            selected_tool = editor_sidebar_keys.LOG
            drawer_open = true
        }
    }
    LaunchedEffect(sidebar_log_close_trigger) {
        if (sidebar_log_close_trigger > 0) {
            selected_tool = editor_sidebar_keys.FILE
            drawer_open = false
        }
    }

    // AI 页面打开时返回键先关闭页面
    BackHandler(enabled = show_ai_page) { show_ai_page = false }

    // 项目配置页打开时返回键先关闭页面
    BackHandler(enabled = show_project_config) { show_project_config = false }

    // 全屏 Git 页打开时返回键先关闭页面
    BackHandler(enabled = show_git_page) { show_git_page = false }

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
                            build_running = output_panel_state.task_running,
                            build_stopping = output_panel_state.task_stopping,
                            on_toggle_read_only = on_toggle_read_only,
                            on_open_ai = { show_ai_page = true },
                            plugin_task_running = plugin_task_running,
                            on_stop_plugin_tasks = on_stop_plugin_tasks,
                            toolbar_commands = toolbar_commands,
                            project_action_commands = project_action_commands,
                            more_commands = more_commands,
                            tools = tool_entries,
                            on_run_command = { command -> run_menu_command_from_ui(command, selected_tab_path) },
                            on_open_tool = { active_tool = it }
                        )
                    }
                    // 顶栏正下方的编辑工具栏：收编原右上角浮动条（热区过小且遮挡代码）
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
                            tools = tool_entries,
                            on_open_tool = { active_tool = it }
                        )
                    }
                    // 文件标签栏保持在顶部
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
                            on_close_all_tabs = on_close_all_tabs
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

                        // 左下角行列号（独立叶子：光标移动只重组这一小块）
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 8.dp, bottom = 6.dp)
                        ) {
                            editor_cursor_position_chip(
                                cursor_line_provider = cursor_line_provider,
                                cursor_column_provider = cursor_column_provider
                            )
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
                }

                // 符号栏作为编辑器布局的一部分，让 CodeEditor 的可用高度同步收缩。
                // 这样自动补全弹窗只会出现在编辑器区域内，不会压到键盘上方的符号输入区。
                if (show_symbol_bar) {
                    editor_symbol_bar(
                        on_insert = on_insert_symbol,
                        on_move_cursor = on_move_cursor,
                        symbols = symbol_bar_symbols,
                        snippets = symbol_bar_snippets,
                        on_toggle_comment = on_toggle_comment
                    )
                }

                // 底部只留导航条安全距离
                Spacer(modifier = Modifier.navigationBarsPadding())
            }
        }

        // 左缘右滑：跟手拉出左侧抽屉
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
                        if (!drawer_open && !show_ai_page) {
                            drawer_edge_dragging = true
                            val next = (drawer_progress.value + drag_amount / drawer_width_px)
                                .coerceIn(0f, 1f)
                            coroutine_scope.launch { drawer_progress.snapTo(next) }
                        }
                    }
                }
        )

        // 右缘左滑：打开 AI 聊天窗口
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(20.dp)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { ai_edge_swipe_distance = 0f }
                    ) { change, drag_amount ->
                        change.consume()
                        if (!show_ai_page && !drawer_open) {
                            ai_edge_swipe_distance += drag_amount
                            if (ai_edge_swipe_distance <= -ai_open_threshold_px) {
                                ai_edge_swipe_distance = 0f
                                show_ai_page = true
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
                output_panel_state = output_panel_state,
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
                file_diagnostics = file_diagnostics,
                on_diagnostic_click = on_diagnostic_click,
                on_ai_fix_diagnostics = on_ai_fix_diagnostics,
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
                on_open_git_page = { tab ->
                    git_page_initial_tab = tab
                    show_git_page = true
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

        // AI 助手全屏页面（点击顶栏 AI 图标进入）
        AnimatedVisibility(
            visible = show_ai_page,
            enter = slideInHorizontally(
                animationSpec = tween(motion.BASE, easing = motion.quiet),
                initialOffsetX = { it }
            ) + androidx.compose.animation.fadeIn(),
            exit = slideOutHorizontally(
                animationSpec = tween(motion.BASE, easing = motion.quiet),
                targetOffsetX = { it }
            ) + androidx.compose.animation.fadeOut()
        ) {
            val agent = ai_agent
            if (agent != null) {
                com.jmwl.gostudio.ui.screens.ai.ai_chat_page(
                    agent = agent,
                    on_close = { show_ai_page = false },
                    on_open_settings = {
                        // 保持 AI 页面在下层：设置页关闭后返回这里，而不是退出到工作区
                        on_open_ai_settings()
                    },
                    current_choice = ai_current_choice,
                    instances = ai_instances,
                    on_model_choice = on_ai_model_choice,
                    project_dir = java.io.File(project_root_path),
                    global_prompts_dir = ai_global_prompts_dir,
                    project_prompts_dir = ai_project_prompts_dir,
                    back_handler_enabled = !ai_settings_visible,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                show_ai_page = false
            }
        }

        // 项目配置全屏页（顶栏「更多」菜单进入；原为左侧抽屉工具页签）
        AnimatedVisibility(
            visible = show_project_config,
            enter = slideInHorizontally(
                animationSpec = tween(motion.BASE, easing = motion.quiet),
                initialOffsetX = { it }
            ) + androidx.compose.animation.fadeIn(),
            exit = slideOutHorizontally(
                animationSpec = tween(motion.BASE, easing = motion.quiet),
                targetOffsetX = { it }
            ) + androidx.compose.animation.fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.editor_bg)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "项目配置",
                        color = colors.editor_text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 18.dp)
                    )
                    IconButton(onClick = { show_project_config = false }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = colors.editor_toolbar_icon
                        )
                    }
                }
                editor_project_config_panel(
                    project_root_path = project_root_path,
                    is_app_project = is_app_project,
                    on_apply = on_project_config_apply,
                    on_compile = on_project_config_compile,
                    on_compile_cancel = on_compile_cancel,
                    compile_state = compile_dialog_state,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 全屏 Git 页（提交历史/分支），侧栏 Git 面板顶栏入口进入；与 AI 页覆盖层同层级
        if (show_git_page) {
            editor_git_page(
                project_root_path = project_root_path,
                initial_tab = git_page_initial_tab,
                on_close = { show_git_page = false }
            )
        }
    }
}

/**
 * Markdown 工作区预览：复用 AI 会话的轻量 Markdown 渲染器。
 */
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
            ai_markdown_text(
                text = text,
                color = colors.editor_text
            )
        }
    }
}

/**
 * 左下角行列号 chip：独立的叶子组合，光标移动只重组它。
 */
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
