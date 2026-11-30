package com.jmwl.gostudio.ui.screens.main

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.jmwl.gostudio.plugins.host.ai_entry_action
import com.jmwl.gostudio.plugins.host.ai_entry_route_of
import com.jmwl.gostudio.plugins.host.assistant_registry
import com.jmwl.gostudio.plugins.host.plugin_command_launcher
import com.jmwl.gostudio.plugins.host.plugin_host
import com.jmwl.gostudio.ui.dialogs.common.install_progress_dialog
import com.jmwl.gostudio.ui.toast.app_toast
import com.jmwl.gostudio.ui.dialogs.main.import_source_dialog
import com.jmwl.gostudio.ui.dialogs.main.new_project_dialog
import com.jmwl.gostudio.ui.dialogs.main.toolchain_custom_install_dialog
import com.jmwl.gostudio.ui.screens.editor.editor_settings_screen
import com.jmwl.gostudio.ui.screens.editor.editor_symbol_settings_screen
import com.jmwl.gostudio.ui.screens.editor.editor_theme_settings_screen
import com.jmwl.gostudio.plugins.host.main_plugin_navigator
import com.jmwl.gostudio.plugins.host.plugin_ui_navigator_holder
import com.jmwl.gostudio.ui.components.page_motion
import com.jmwl.gostudio.ui.theme.app_theme_preset
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.theme.app_theme_type
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun main_navigation(
    recent_projects: List<recent_project>,
    current_theme: app_theme_type,
    current_theme_preset: app_theme_preset,
    custom_theme_accent: Int,
    scale_value: Float,
    toolchain_tasks: List<toolchain_trigger>,
    custom_toolchain_dialog: toolchain_custom_install_request?,
    on_back_to_background: () -> Unit,
    on_terminal: () -> Unit,
    on_project_click: (recent_project) -> Unit,
    on_project_copy: (recent_project) -> Unit,
    on_project_delete: (recent_project) -> Unit,
    on_project_export: (recent_project, android.net.Uri) -> Unit,
    on_create_project: (String, String, Map<String, String>, Map<String, String>) -> Unit,
    on_import_project: suspend (android.net.Uri, (String) -> Unit, (Int) -> Unit) -> Boolean,
    on_import_project_zip: suspend (android.net.Uri, (String) -> Unit, (Int) -> Unit) -> Boolean,
    initial_import_zip: android.net.Uri? = null,
    on_toolchain_trigger_change: (toolchain_trigger?) -> Unit,
    on_custom_toolchain_dialog_change: (toolchain_custom_install_request?) -> Unit,
    on_theme_change: (app_theme_type) -> Unit,
    on_theme_preset_change: (app_theme_preset) -> Unit,
    on_custom_theme_accent_change: (Int) -> Unit,
    on_scale_change: (Float) -> Unit,
    on_run_toolchain_task: suspend (toolchain_trigger, (String) -> Unit, (Int) -> Unit) -> Boolean,
    on_toolchain_task_success: (toolchain_trigger) -> Unit
) {
    val colors = app_theme_provider.colors
    val nav_controller = rememberNavController()
    val current_back_stack by nav_controller.currentBackStackEntryAsState()
    val context = LocalContext.current
    val coroutine_scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        main_plugin_navigator.bind(nav_controller, coroutine_scope)
        plugin_ui_navigator_holder.navigator = main_plugin_navigator
        onDispose {
            plugin_ui_navigator_holder.navigator = null
            main_plugin_navigator.unbind()
        }
    }

    var show_new_project_dialog by remember { mutableStateOf(false) }
    val active_toolchain_trigger = toolchain_tasks.firstOrNull()
    var toolchain_dialog_visible by remember(active_toolchain_trigger) { mutableStateOf(true) }

    fun open_ai_settings_entry() {
        val route = ai_entry_route_of(ai_entry_action.settings, assistant_registry.default()) ?: return
        coroutine_scope.launch {
            val launched = plugin_command_launcher.launch(route.owner, route.command_id, null, null, mapOf("source" to "settings"))
            if (!launched) {
                app_toast.show(context, "AI 助手未就绪", app_toast.LENGTH_SHORT)
            }
        }
    }

    fun open_plugin_settings(plugin_id: String) {
        val pages = plugin_host.runtime.registry.settings_pages.value.filter { it.owner == plugin_id }
        if (pages.size == 1) {
            coroutine_scope.launch { main_plugin_navigator.open_page(plugin_id, pages.first().view, null) }
        } else {
            nav_controller.navigate("plugin_settings/$plugin_id")
        }
    }

    // 首页双击返回退出：第一次提示，2 秒内再按才退到后台
    var last_back_press_at by remember { mutableStateOf(0L) }

    // 导入项目：目录（OpenDocumentTree）或 ZIP 压缩包（OpenDocument）两种方式
    var show_import_choice by remember { mutableStateOf(false) }
    var pending_import_uri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pending_import_zip_uri by remember { mutableStateOf<android.net.Uri?>(initial_import_zip) }
    val import_launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) pending_import_uri = uri }
    val import_zip_launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) pending_import_zip_uri = uri }

    BackHandler(enabled = true) {
        if (current_back_stack?.destination?.route != "main") {
            nav_controller.popBackStack()
        } else {
            val now = System.currentTimeMillis()
            if (now - last_back_press_at < 2000) {
                on_back_to_background()
            } else {
                last_back_press_at = now
                app_toast.show(context, "再按一次返回键退出", app_toast.LENGTH_SHORT)
            }
        }
    }

    /** 注册一个主界面页面路由,并把页面内容包进一层不透明底色——页面转场不带淡入淡出,新页滑入时必须盖住旧页,否则会透出上一页。 */
    fun NavGraphBuilder.page(
        route: String,
        arguments: List<NamedNavArgument> = emptyList(),
        content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit
    ) {
        composable(route = route, arguments = arguments) { entry ->
            Box(modifier = Modifier.fillMaxSize().background(colors.gradient_start)) {
                content(entry)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.gradient_start)
    ) {
        NavHost(
            navController = nav_controller,
            startDestination = "main",
            enterTransition = { page_motion.push_enter() },
            exitTransition = { page_motion.push_exit() },
            popEnterTransition = { page_motion.pop_enter() },
            popExitTransition = { page_motion.pop_exit() }
        ) {
            page("main") {
                main_screen(
                    on_new_project = { show_new_project_dialog = true },
                    on_open_project = { show_import_choice = true },
                    recent_projects = recent_projects,
                    on_tools = { nav_controller.navigate("tools") },
                    on_plugins = { nav_controller.navigate("plugins") },
                    on_open_plugin_settings = { plugin_id -> open_plugin_settings(plugin_id) },
                    on_terminal = on_terminal,
                    on_theme_click = { nav_controller.navigate("theme_settings") },
                    on_editor_theme_click = { nav_controller.navigate("editor_theme_settings") },
                    on_editor_click = { nav_controller.navigate("editor_settings") },
                    on_ai_settings_click = { open_ai_settings_entry() },
                    on_about_click = { nav_controller.navigate("about") },
                    on_feedback_click = { nav_controller.navigate("feedback") },
                    on_project_click = on_project_click,
                    on_project_copy = on_project_copy,
                    on_project_delete = on_project_delete,
                    on_project_export = on_project_export
                )
            }

            page("tools") {
                main_tools_screen(
                    on_back = { nav_controller.popBackStack() },
                    on_toolchain_trigger = { trigger -> on_toolchain_trigger_change(trigger) }
                )
            }

            page("plugins") {
                plugins_screen(
                    on_back = { nav_controller.popBackStack() },
                    on_browse = { nav_controller.navigate("plugin_market") },
                    on_open_detail = { plugin_id -> nav_controller.navigate("plugin_detail/$plugin_id") },
                    on_open_log = { plugin_id -> nav_controller.navigate("plugin_log/$plugin_id") }
                )
            }
            page("plugin_market") {
                plugin_market_screen(
                    on_back = { nav_controller.popBackStack() },
                    on_open_detail = { entry_id -> nav_controller.navigate("plugin_market_detail/$entry_id") }
                )
            }
            page(
                route = "plugin_detail/{id}",
                arguments = listOf(androidx.navigation.navArgument("id") { type = androidx.navigation.NavType.StringType })
            ) { entry ->
                val plugin_id = entry.arguments?.getString("id").orEmpty()
                plugin_detail_screen(
                    plugin_id = plugin_id,
                    on_back = { nav_controller.popBackStack() },
                    on_open_log = { nav_controller.navigate("plugin_log/$plugin_id") }
                )
            }
            page(
                route = "plugin_log/{id}",
                arguments = listOf(androidx.navigation.navArgument("id") { type = androidx.navigation.NavType.StringType })
            ) { entry ->
                val plugin_id = entry.arguments?.getString("id").orEmpty()
                plugin_log_screen(
                    plugin_id = plugin_id,
                    on_back = { nav_controller.popBackStack() }
                )
            }
            page(
                route = "plugin_market_detail/{id}",
                arguments = listOf(androidx.navigation.navArgument("id") { type = androidx.navigation.NavType.StringType })
            ) { entry ->
                val entry_id = entry.arguments?.getString("id").orEmpty()
                plugin_market_detail_screen(
                    entry_id = entry_id,
                    on_back = { nav_controller.popBackStack() }
                )
            }
            page("settings") {
                main_settings_screen(
                    on_back = { nav_controller.popBackStack() },
                    on_theme_click = { nav_controller.navigate("theme_settings") },
                    on_editor_theme_click = { nav_controller.navigate("editor_theme_settings") },
                    on_editor_click = { nav_controller.navigate("editor_settings") },
                    on_ai_click = { open_ai_settings_entry() },
                    on_about_click = { nav_controller.navigate("about") },
                    on_feedback_click = { nav_controller.navigate("feedback") },
                    on_plugins_click = { nav_controller.navigate("plugins") },
                    on_open_plugin_settings = { plugin_id -> open_plugin_settings(plugin_id) }
                )
            }
            page(
                route = "plugin_settings/{id}",
                arguments = listOf(androidx.navigation.navArgument("id") { type = androidx.navigation.NavType.StringType })
            ) { entry ->
                val plugin_id = entry.arguments?.getString("id").orEmpty()
                com.jmwl.gostudio.ui.screens.main.plugin_detail_screen(
                    plugin_id = plugin_id,
                    on_back = { nav_controller.popBackStack() },
                    on_open_log = { nav_controller.navigate("plugin_log/$plugin_id") },
                    settings_only = true
                )
            }
            page("about") {
                main_about_screen(
                    on_back = { nav_controller.popBackStack() }
                )
            }
            page("feedback") {
                feedback_history_screen(on_back = { nav_controller.popBackStack() })
            }
            page("theme_settings") {
                main_theme_settings_screen(
                    current_theme = current_theme,
                    current_preset = current_theme_preset,
                    custom_accent = custom_theme_accent,
                    scale_value = scale_value,
                    on_theme_change = on_theme_change,
                    on_preset_change = on_theme_preset_change,
                    on_custom_accent_change = on_custom_theme_accent_change,
                    on_scale_change = on_scale_change,
                    on_back = { nav_controller.popBackStack() }
                )
            }
            page("editor_settings") {
                editor_settings_screen(
                    on_back = { nav_controller.popBackStack() },
                    on_theme_click = { nav_controller.navigate("editor_theme_settings") },
                    on_symbol_bar_click = { nav_controller.navigate("editor_symbol_settings") }
                )
            }
            page("editor_theme_settings") { editor_theme_settings_screen(on_back = { nav_controller.popBackStack() }) }
            page("editor_symbol_settings") { editor_symbol_settings_screen(on_back = { nav_controller.popBackStack() }) }
            page(
                route = "plugin_page/{token}",
                arguments = listOf(androidx.navigation.navArgument("token") { type = androidx.navigation.NavType.StringType })
            ) { entry ->
                val token = entry.arguments?.getString("token").orEmpty()
                plugin_page_screen(token = token, on_close = {
                    val on_top = nav_controller.currentBackStackEntry?.id == entry.id
                    val popped = if (on_top) {
                        nav_controller.popBackStack()
                    } else {
                        nav_controller.popBackStack(route = "plugin_page/{token}", inclusive = true)
                    }
                    android.util.Log.i("plugin_page", "返回上一页: 本页在最上层=$on_top 结果=$popped")
                    popped
                })
            }
        }

        if (active_toolchain_trigger != null && !toolchain_dialog_visible) {
            project_creation_floating_indicator()
            Button(
                onClick = { toolchain_dialog_visible = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(top = 64.dp, end = 16.dp, bottom = 16.dp)
                    .wrapContentSize(),
                colors = ButtonDefaults.buttonColors(containerColor = colors.card_bg)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Download, contentDescription = null, tint = colors.card_text_title, modifier = Modifier.size(16.dp))
                    Text(text = if (toolchain_tasks.size > 1) "后台任务 ${toolchain_tasks.size}" else "后台任务", color = colors.card_text_title)
                }
            }
        } else {
            project_creation_floating_indicator()
        }
    }

    if (show_new_project_dialog) {
        new_project_dialog(
            on_dismiss = { show_new_project_dialog = false },
            on_create = { project_name, template_id, field_values, field_images ->
                show_new_project_dialog = false
                on_create_project(project_name, template_id, field_values, field_images)
            }
        )
    }

    if (show_import_choice) {
        import_source_dialog(
            on_dismiss = { show_import_choice = false },
            on_pick_dir = {
                show_import_choice = false
                import_launcher.launch(null)
            },
            on_pick_zip = {
                show_import_choice = false
                import_zip_launcher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            }
        )
    }

    pending_import_uri?.let { uri ->
        install_progress_dialog(
            title = "导入项目",
            task = { on_log, on_progress -> on_import_project(uri, on_log, on_progress) },
            on_dismiss = { pending_import_uri = null },
            on_success = { pending_import_uri = null },
        )
    }

    pending_import_zip_uri?.let { uri ->
        install_progress_dialog(
            title = "导入 ZIP 项目",
            task = { on_log, on_progress -> on_import_project_zip(uri, on_log, on_progress) },
            on_dismiss = { pending_import_zip_uri = null },
            on_success = { pending_import_zip_uri = null },
        )
    }

    custom_toolchain_dialog?.let { request ->
        toolchain_custom_install_dialog(
            title = request.title,
            on_dismiss = { on_custom_toolchain_dialog_change(null) },
            on_install = { archive_path ->
                on_custom_toolchain_dialog_change(null)
                request.on_install(archive_path)
            }
        )
    }

    active_toolchain_trigger?.let { trigger ->
        install_progress_dialog(
            title = trigger.title,
            task = { on_log, on_progress -> on_run_toolchain_task(trigger, on_log, on_progress) },
            on_dismiss = {
                toolchain_dialog_visible = true
                on_toolchain_trigger_change(null)
            },
            on_success = {
                toolchain_dialog_visible = true
                on_toolchain_task_success(trigger)
            },
            on_minimize = { toolchain_dialog_visible = false },
            visible = toolchain_dialog_visible
        )
    }
}

@Composable
private fun BoxScope.project_creation_floating_indicator() {
    val creation_state by com.jmwl.gostudio.project.project_creation_runner.state.collectAsState()
    val running = creation_state as? com.jmwl.gostudio.project.project_creation_state.running ?: return
    val colors = app_theme_provider.colors
    Button(
        onClick = {},
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(16.dp)
            .wrapContentSize(),
        colors = ButtonDefaults.buttonColors(containerColor = colors.card_bg)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = colors.card_text_title
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "正在创建 ${running.project_name}", color = colors.card_text_title)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun placeholder_screen(title: String, on_back: () -> Unit) {
    val colors = app_theme_provider.colors

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, color = colors.title_large) },
                navigationIcon = {
                    IconButton(onClick = on_back) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = colors.top_button_icon
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        containerColor = Color.Transparent
    ) { padding_values ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding_values),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "$title 页面开发中...", color = colors.subtitle)
        }
    }
}
