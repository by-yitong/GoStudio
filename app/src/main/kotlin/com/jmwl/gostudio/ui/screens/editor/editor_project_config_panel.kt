package com.jmwl.gostudio.ui.screens.editor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.project.app_name_problem
import com.jmwl.gostudio.project.package_name_problem
import com.jmwl.gostudio.project.project_app_config
import com.jmwl.gostudio.project.project_build_config
import com.jmwl.gostudio.project.project_ide_config
import com.jmwl.gostudio.project.project_manager
import com.jmwl.gostudio.project.project_signing
import com.jmwl.gostudio.project.project_signing_store
import com.jmwl.gostudio.project.version_code_problem
import com.jmwl.gostudio.project.version_name_problem
import com.jmwl.gostudio.project.write_square_icon_png
import com.jmwl.gostudio.ui.components.page_motion
import com.jmwl.gostudio.ui.components.plugin_settings_fields
import com.jmwl.gostudio.ui.components.project_icon_image
import com.jmwl.gostudio.ui.components.remember_project_icon_bitmap
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.toast.app_toast
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val default_icon_path = "icon.png"
private val config_goos = listOf("linux", "darwin", "android", "windows", "freebsd")
private val config_goarch = listOf("arm64", "amd64", "arm", "386")
private val config_build_types = listOf("Debug", "Release")
private val config_parallel_options = listOf("0" to "自动") + (1..8).map { it.toString() to it.toString() }

@Composable
internal fun editor_project_config_panel(
    project_root_path: String,
    is_app_project: Boolean = false,
    on_close: () -> Unit,
    on_apply: (project_ide_config, (String?) -> Unit) -> Unit,
    on_compile: (project_ide_config) -> Unit = {},
    on_compile_cancel: () -> Unit = {},
    compile_state: editor_compile_dialog_state? = null,
    modifier: Modifier = Modifier
) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val project_root = remember(project_root_path) { File(project_root_path) }

    var saved_config by remember(project_root_path) { mutableStateOf<project_ide_config?>(null) }
    var config by remember(project_root_path) { mutableStateOf(project_ide_config()) }
    var signing by remember(project_root_path) { mutableStateOf<project_signing?>(null) }
    var saving by remember { mutableStateOf(false) }
    var icon_version by remember { mutableIntStateOf(0) }
    var page by remember { mutableStateOf<config_page?>(null) }
    var shown_page by remember { mutableStateOf<config_page?>(null) }
    var editing by remember { mutableStateOf<config_edit?>(null) }

    LaunchedEffect(project_root_path) {
        val loaded = withContext(Dispatchers.IO) {
            project_manager.read_project_ide_config(project_root_path) to
                project_signing_store(context).read(project_root_path)
        }
        saved_config = loaded.first
        config = loaded.first
        signing = loaded.second
    }
    if (page != null) shown_page = page
    BackHandler(enabled = page != null) { page = null }
    val icon_file by produceState<File?>(initialValue = null, config.app.icon_path) {
        value = withContext(Dispatchers.IO) {
            project_manager.image_target_within(project_root, config.app.icon_path.ifBlank { default_icon_path })
        }
    }

    fun save(next: project_ide_config) {
        saving = true
        on_apply(next) { failure ->
            saving = false
            if (failure == null) {
                saved_config = next
                if (config != next) save(config)
            } else {
                config = saved_config ?: next
            }
        }
    }
    fun commit(next: project_ide_config) {
        if (next == config) return
        config = next
        if (!saving) save(next)
    }
    val icon_picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val target = icon_file
        if (target == null) {
            app_toast.show(context, "图标路径不是项目里的文件,先改回 icon.png", app_toast.LENGTH_LONG)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val replaced = withContext(Dispatchers.IO) {
                runCatching { write_square_icon_png(context.contentResolver, uri.toString(), target) }
                    .getOrDefault(false)
            }
            if (replaced) icon_version++
            else app_toast.show(context, "图片读取失败,图标没有换", app_toast.LENGTH_SHORT)
        }
    }

    val loaded = saved_config
    Box(
        modifier = modifier
            .background(colors.editor_bg)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            config_top_bar(title = "项目配置", on_back = null, on_close = on_close)
            if (loaded != null) {
                config_list(
                    project_root_path = project_root_path,
                    project_name = project_root.name,
                    is_app_project = is_app_project,
                    config = config,
                    signing = signing,
                    icon_file = icon_file,
                    icon_version = icon_version,
                    compile_enabled = compile_state?.running != true,
                    on_change = { next -> commit(next) },
                    on_edit = { next -> editing = next },
                    on_pick_icon = {
                        icon_picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    on_open_page = { next -> page = next },
                    on_compile = { on_compile(config) }
                )
            }
        }
        AnimatedVisibility(
            visible = page != null,
            enter = page_motion.push_enter(),
            exit = page_motion.pop_exit()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.editor_bg)
            ) {
                when (val current = shown_page) {
                    config_page.SIGNING -> config_signing_page(
                        project_root = project_root_path,
                        saved = signing,
                        on_saved = { next -> signing = next },
                        on_back = { page = null }
                    )
                    config_page.PERMISSIONS -> config_permissions_page(
                        permissions = config.app.permissions,
                        on_change = { next -> commit(config.copy(app = config.app.copy(permissions = next))) },
                        on_back = { page = null }
                    )
                    null -> Unit
                }
            }
        }
    }

    when (val request = editing) {
        is config_edit.text -> config_text_sheet(request.spec) { editing = null }
        is config_edit.choice -> config_choice_sheet(request.spec) { editing = null }
        null -> Unit
    }
    compile_state?.let { state ->
        editor_compile_log_dialog(state = state, on_cancel = on_compile_cancel)
    }
}

@Composable
internal fun config_list(
    project_root_path: String,
    project_name: String,
    is_app_project: Boolean,
    config: project_ide_config,
    signing: project_signing?,
    icon_file: File?,
    icon_version: Int,
    compile_enabled: Boolean,
    on_change: (project_ide_config) -> Unit,
    on_edit: (config_edit) -> Unit,
    on_pick_icon: () -> Unit,
    on_open_page: (config_page) -> Unit,
    on_compile: () -> Unit
) {
    val colors = app_theme_provider.colors
    fun text(
        title: String,
        value: String,
        placeholder: String = "",
        numeric: Boolean = false,
        problem: ((String) -> String?)? = null,
        on_confirm: (String) -> Unit
    ): () -> Unit = {
        on_edit(
            config_edit.text(
                config_text_spec(
                    title = title,
                    value = value,
                    placeholder = placeholder,
                    on_confirm = on_confirm,
                    numeric = numeric,
                    problem = problem ?: { null }
                )
            )
        )
    }
    fun choice(
        title: String,
        options: List<Pair<String, String>>,
        selected: String,
        on_select: (String) -> Unit
    ): () -> Unit = {
        on_edit(config_edit.choice(config_choice_spec(title = title, options = options, selected = selected, on_select = on_select)))
    }
    fun app(next: project_app_config) = on_change(config.copy(app = next))
    fun build(next: project_build_config) = on_change(config.copy(build = next))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (is_app_project) {
            config_section("应用") {
                config_value_row(
                    title = "应用名称",
                    value = config.app.app_name.ifBlank { project_name },
                    on_click = text(
                        title = "应用名称",
                        value = config.app.app_name.ifBlank { project_name },
                        placeholder = "显示在桌面图标下的名字",
                        problem = ::app_name_problem
                    ) { value -> app(config.app.copy(app_name = value)) }
                )
                config_value_row(
                    title = "包名",
                    value = config.app.package_name.ifBlank { "自动" },
                    on_click = text(
                        title = "包名",
                        value = config.app.package_name,
                        placeholder = "com.example.app,留空自动生成",
                        problem = ::package_name_problem
                    ) { value -> app(config.app.copy(package_name = value)) }
                )
                config_value_row(
                    title = "版本名",
                    value = config.app.version_name,
                    on_click = text(
                        title = "版本名",
                        value = config.app.version_name,
                        placeholder = "1.0.0",
                        problem = ::version_name_problem
                    ) { value -> app(config.app.copy(version_name = value)) }
                )
                config_value_row(
                    title = "版本号",
                    value = config.app.version_code.toString(),
                    on_click = text(
                        title = "版本号",
                        value = config.app.version_code.toString(),
                        numeric = true,
                        problem = ::version_code_problem
                    ) { value -> app(config.app.copy(version_code = value.toInt())) }
                )
                config_row(
                    title = "图标",
                    on_click = on_pick_icon,
                    vertical_padding = 6.dp
                ) {
                    config_icon_thumbnail(icon_file = icon_file, version = icon_version)
                }
                config_value_row(
                    title = "签名",
                    value = signing?.file_name.orEmpty(),
                    blank_text = "默认签名",
                    on_click = { on_open_page(config_page.SIGNING) }
                )
                config_value_row(
                    title = "权限",
                    value = "${config.app.permissions.size} 项",
                    on_click = { on_open_page(config_page.PERMISSIONS) }
                )
            }
        }

        config_section("构建") {
            config_info_row(title = "Go 版本", value = config.go_version)
            config_value_row(
                title = "构建类型",
                value = config.build.build_type,
                on_click = choice(
                    title = "构建类型",
                    options = config_build_types.map { it to it },
                    selected = config.build.build_type
                ) { value -> build(config.build.copy(build_type = value)) }
            )
            config_value_row(
                title = "GOOS",
                value = config.build.goos,
                on_click = choice(title = "GOOS", options = config_goos.map { it to it }, selected = config.build.goos) { value ->
                    build(config.build.copy(goos = value))
                }
            )
            config_value_row(
                title = "GOARCH",
                value = config.build.goarch,
                on_click = choice(title = "GOARCH", options = config_goarch.map { it to it }, selected = config.build.goarch) { value ->
                    build(config.build.copy(goarch = value))
                }
            )
            config_value_row(
                title = "运行入口",
                value = config.build.run_entry,
                on_click = text(
                    title = "运行入口",
                    value = config.build.run_entry,
                    placeholder = "main 包目录或 main.go,如 ./cmd/app"
                ) { value -> build(config.build.copy(run_entry = value)) }
            )
            config_value_row(
                title = "Build Tags",
                value = config.build.build_tags,
                on_click = text(
                    title = "Build Tags",
                    value = config.build.build_tags,
                    placeholder = "netgo osusergo"
                ) { value -> build(config.build.copy(build_tags = value)) }
            )
            config_value_row(
                title = "LDFLAGS",
                value = config.build.ldflags,
                on_click = text(
                    title = "LDFLAGS",
                    value = config.build.ldflags,
                    placeholder = "-s -w;Release 构建没写时会自动加上"
                ) { value -> build(config.build.copy(ldflags = value)) }
            )
            config_value_row(
                title = "并行编译",
                value = parallel_label(config.build.parallel_jobs),
                on_click = choice(
                    title = "并行编译",
                    options = config_parallel_options,
                    selected = config.build.parallel_jobs.coerceIn(0, 8).toString()
                ) { value -> build(config.build.copy(parallel_jobs = value.toInt())) }
            )
        }

        project_config_plugin_settings(project_root_path)

        Column(modifier = Modifier.fillMaxWidth()) {
            config_card_button(
                text = if (compile_enabled) "编译" else "编译中…",
                enabled = compile_enabled,
                on_click = on_compile
            )
            Text(
                text = "交叉编译 ${config.build.goos}/${config.build.goarch},产物导出到 Download/gostudio/bin",
                fontSize = 11.sp,
                color = colors.editor_hint,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp)
            )
        }
    }
}

private fun parallel_label(jobs: Int): String =
    if (jobs <= 0) "自动" else jobs.toString()

@Composable
private fun config_icon_thumbnail(
    icon_file: File?,
    version: Int
) {
    val colors = app_theme_provider.colors
    val bitmap = remember_project_icon_bitmap(icon_file?.absolutePath.orEmpty(), version)
    if (bitmap != null) {
        project_icon_image(bitmap = bitmap, size = 36.dp, corner = 8.dp)
        return
    }
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card_pressed),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Android,
            contentDescription = null,
            tint = colors.card_text_subtitle,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun project_config_plugin_settings(project_root_path: String) {
    val project = com.jmwl.gostudio.plugins.host.editor_project_holder.current
        ?.takeIf { it.root.absolutePath == File(project_root_path).absolutePath }
        ?: return
    val registry = com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry
    val kinds by registry.project_kinds.collectAsState()
    val configurations by registry.configurations.collectAsState()
    val owner = remember(kinds, project) { kinds.firstOrNull { it.id == project.kind }?.owner } ?: return
    val plugin_defs = configurations.filter { it.owner == owner && it.scope == "project" }
    if (plugin_defs.isEmpty()) return

    val service = remember(owner, project) {
        com.jmwl.gostudio.plugins.host.plugin_settings_service.of_project(
            plugin_id = owner,
            project = project
        ) { com.jmwl.gostudio.plugins.host.plugin_host.configuration_defs_of(owner) }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        config_section_label("插件")
        plugin_settings_fields(
            plugin_id = owner,
            defs = plugin_defs,
            settings = service
        )
    }
}
