package com.jmwl.gostudio.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginruntime.configuration_def
import com.jmwl.gostudio.pluginruntime.plugin_manifest_parser
import com.jmwl.gostudio.pluginruntime.plugin_manifest_v2
import com.jmwl.gostudio.pluginruntime.view_def
import com.jmwl.gostudio.plugins.host.main_plugin_navigator
import com.jmwl.gostudio.plugins.host.plugin_card_model
import com.jmwl.gostudio.plugins.host.plugin_card_models
import com.jmwl.gostudio.plugins.host.plugin_permission_text
import com.jmwl.gostudio.plugins.host.plugin_card_state
import com.jmwl.gostudio.plugins.host.plugin_data_dir_of
import com.jmwl.gostudio.plugins.host.plugin_settings_service
import com.jmwl.gostudio.plugins.host.view_location_label
import com.jmwl.gostudio.ui.components.plugin_settings_fields
import com.jmwl.gostudio.plugins.plugin_instance
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.plugins.tool_defs
import com.jmwl.gostudio.toolchain.toolchain_contributions
import com.jmwl.gostudio.tools.tool_engine
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.toast.app_toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun plugin_detail_screen(
    plugin_id: String,
    on_back: () -> Unit,
    on_open_log: () -> Unit
) {
    val colors = app_theme_provider.colors
    val scope = rememberCoroutineScope()
    var generation_tick by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        val listener = {
            generation_tick++
            Unit
        }
        plugin_manager.add_listener(listener)
        onDispose { plugin_manager.remove_listener(listener) }
    }
    var states_tick by remember { mutableStateOf(0) }
    val runtime_states by com.jmwl.gostudio.plugins.host.plugin_host.runtime.states.collectAsState()
    LaunchedEffect(runtime_states) { states_tick++ }

    val instance = remember(plugin_id, generation_tick) {
        plugin_manager.all().firstOrNull { it.id == plugin_id }
    }
    val card by produceState<plugin_card_model?>(null, instance, generation_tick, states_tick) {
        val target = instance ?: return@produceState
        value = withContext(Dispatchers.IO) { plugin_card_models.of(target) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("插件详情", color = colors.title_large) },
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
    ) { padding ->
        val current_card = card
        if (instance == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("插件不存在或已卸载", fontSize = 14.sp, color = colors.subtitle)
            }
            return@Scaffold
        }
        if (current_card == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = colors.title_highlight)
            }
            return@Scaffold
        }

        val registry = com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry
        val commands by registry.commands.collectAsState()
        val views by registry.views.collectAsState()
        val tools by registry.tools.collectAsState()
        val templates by registry.project_templates.collectAsState()
        val kinds by registry.project_kinds.collectAsState()
        val languages by registry.languages.collectAsState()
        val toolchains by registry.toolchains.collectAsState()
        val configurations by registry.configurations.collectAsState()
        val settings_pages by registry.settings_pages.collectAsState()

        val manifest_v2 by produceState<plugin_manifest_v2?>(null, plugin_id) {
            value = withContext(Dispatchers.IO) { instance.manifest_v2() }
        }
        val skills_state by produceState<List<plugin_skill_summary>?>(null, plugin_id) {
            value = withContext(Dispatchers.IO) { read_plugin_skill_summaries(instance) }
        }
        val data_tool_count by produceState(0, plugin_id) {
            value = withContext(Dispatchers.IO) { instance.tool_defs().size }
        }
        val skills = skills_state.orEmpty()
        var viewing_skill by remember { mutableStateOf<plugin_skill_summary?>(null) }
        var confirm_uninstall by remember { mutableStateOf(false) }
        var toggle_busy by remember { mutableStateOf(false) }
        var reload_busy by remember { mutableStateOf(false) }
        val context_for_toast = androidx.compose.ui.platform.LocalContext.current

        val owner_commands = commands.filter { it.owner == plugin_id }
        val owner_views = views.filter { it.owner == plugin_id }
        val owner_tools = tools.filter { it.owner == plugin_id }
        val owner_templates = templates.filter { it.owner == plugin_id }
        val owner_kinds = kinds.filter { it.owner == plugin_id }
        val owner_languages = languages.filter { it.owner == plugin_id }
        val owner_toolchains = toolchains.filter { it.owner == plugin_id }
        val owner_configurations = configurations.filter { it.owner == plugin_id }
        val owner_settings_pages = settings_pages.filter { it.owner == plugin_id }
        val plugin_scope_settings = owner_configurations.filter { it.scope == "plugin" }
        val other_settings = owner_configurations.filter { it.scope != "plugin" }
        val settings_service by produceState<plugin_settings_service?>(null, plugin_id) {
            value = withContext(Dispatchers.IO) {
                plugin_settings_service.of_plugin(
                    plugin_id,
                    plugin_data_dir_of(plugin_id)
                ) { com.jmwl.gostudio.plugins.host.plugin_host.configuration_defs_of(plugin_id) }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Spacer(Modifier.height(2.dp))

            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.card_icon_bg.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Extension,
                        contentDescription = null,
                        tint = colors.title_highlight,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        instance.manifest.name,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.card_text_title
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("v${instance.manifest.version}", fontSize = 11.sp, color = colors.card_text_subtitle)
                        plugin_source_badge(current_card.source_label, current_card.builtin)
                        plugin_state_badge(current_card.state)
                    }
                    if (instance.manifest.author.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(instance.manifest.author, fontSize = 11.sp, color = colors.card_text_subtitle)
                    }
                }
            }

            if (instance.manifest.description.isNotBlank()) {
                Text(
                    instance.manifest.description,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = colors.card_text_subtitle
                )
            }

            plugin_permission_card(manifest_v2?.permissions.orEmpty(), current_card.builtin, data_only = !instance.is_code)

            plugin_capability_groups(
                instance = instance,
                commands = owner_commands,
                views = owner_views,
                tools = owner_tools,
                templates = owner_templates,
                kinds = owner_kinds,
                languages = owner_languages,
                toolchains = owner_toolchains,
                other_settings = other_settings,
                skills = skills,
                on_view_skill = { viewing_skill = it }
            )

            val settings = settings_service
            if (plugin_scope_settings.isNotEmpty() && settings != null) {
                plugin_detail_section("设置") {
                    plugin_settings_fields(
                        plugin_id = plugin_id,
                        defs = plugin_scope_settings,
                        settings = settings
                    )
                }
            }

            if (owner_settings_pages.isNotEmpty()) {
                plugin_detail_section("插件设置") {
                    owner_settings_pages.forEach { page ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.dialog_input_bg)
                                .clickable {
                                    scope.launch { main_plugin_navigator.open_page(plugin_id, page.view, null) }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                page.title.ifBlank { "插件设置" },
                                fontSize = 13.sp,
                                color = colors.card_text_title,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = colors.card_text_subtitle,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            if (current_card.broken != null) {
                plugin_broken_section(current_card.broken, on_open_log)
            }

            if (plugin_scope_settings.isEmpty() &&
                owner_commands.isEmpty() && owner_views.isEmpty() && owner_tools.isEmpty() &&
                owner_templates.isEmpty() && owner_kinds.isEmpty() && owner_languages.isEmpty() &&
                owner_toolchains.isEmpty() && other_settings.isEmpty() && skills_state?.isEmpty() == true &&
                data_tool_count == 0
            ) {
                Text("该插件没有声明任何能力。", fontSize = 12.sp, color = colors.card_text_subtitle)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            verticalArrangement = Arrangement.Bottom
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.gradient_start.copy(alpha = 0.96f))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (toggle_busy) return@Button
                        toggle_busy = true
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                plugin_manager.set_enabled(plugin_id, !current_card.enabled)
                            }
                            toggle_busy = false
                        }
                    },
                    enabled = !toggle_busy && current_card.state != plugin_card_state.INCOMPATIBLE,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (current_card.enabled) colors.top_button_bg else colors.title_highlight,
                        contentColor = if (current_card.enabled) colors.card_text_title else colors.dialog_clone_text
                    ),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Text(
                        if (toggle_busy) {
                            "处理中…"
                        } else {
                            when (current_card.state) {
                                plugin_card_state.INCOMPATIBLE -> "需要更新 App"
                                plugin_card_state.ENABLED -> "停用"
                                else -> "启用"
                            }
                        },
                        fontSize = 15.sp
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (instance.is_code && current_card.source == com.jmwl.gostudio.plugins.plugin_install_source.LOCAL) {
                        TextButton(
                            enabled = !reload_busy,
                            onClick = {
                                reload_busy = true
                                com.jmwl.gostudio.plugins.host.plugin_host.scope.launch {
                                    com.jmwl.gostudio.plugins.host.plugin_host.reload(plugin_id)
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                        reload_busy = false
                                    }
                                }
                            }
                        ) {
                            Text(
                                if (reload_busy) "重新加载中…" else "重新加载",
                                fontSize = 13.sp,
                                color = colors.card_text_subtitle
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                    }
                    if (!current_card.builtin) {
                        TextButton(onClick = { confirm_uninstall = true }) {
                            Text("卸载", fontSize = 13.sp, color = colors.danger)
                        }
                    }
                }
            }
        }

        if (viewing_skill != null) {
            plugin_skill_full_text_dialog(skill = viewing_skill!!, on_dismiss = { viewing_skill = null })
        }

        if (confirm_uninstall) {
            AlertDialog(
                onDismissRequest = { confirm_uninstall = false },
                title = { Text("卸载插件") },
                text = { Text("确定卸载「${instance.manifest.name}」？插件目录将被删除。") },
                confirmButton = {
                    TextButton(onClick = {
                        confirm_uninstall = false
                        scope.launch {
                            val removed = withContext(Dispatchers.IO) { plugin_manager.uninstall(plugin_id) }
                            if (removed) {
                                on_back()
                            } else {
                                app_toast.show(context_for_toast, "卸载失败,请重试", app_toast.LENGTH_SHORT)
                            }
                        }
                    }) { Text("卸载", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { confirm_uninstall = false }) { Text("取消") }
                }
            )
        }
    }
}

@Composable
private fun plugin_detail_section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = colors_card_subtitle(),
            modifier = Modifier.padding(start = 4.dp)
        )
        content()
    }
}

@Composable
private fun colors_card_subtitle() = app_theme_provider.colors.card_text_subtitle

@Composable
internal fun plugin_source_badge(label: String, builtin: Boolean) {
    val colors = app_theme_provider.colors
    Text(
        label,
        fontSize = 10.sp,
        color = if (builtin) colors.card_text_subtitle else colors.title_highlight,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (builtin) colors.top_button_bg else colors.title_highlight.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

@Composable
private fun plugin_state_badge(state: plugin_card_state) {
    val colors = app_theme_provider.colors
    if (state == plugin_card_state.ENABLED) return
    val (label, tint) = when (state) {
        plugin_card_state.BROKEN -> "出错已停用" to colors.danger
        plugin_card_state.INCOMPATIBLE -> "不兼容" to colors.danger
        plugin_card_state.DISABLED -> "已停用" to colors.card_text_subtitle
        plugin_card_state.ENABLED -> return
    }
    Text(
        label,
        fontSize = 10.sp,
        color = tint,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

@Composable
internal fun plugin_permission_card(permissions: List<String>, builtin: Boolean, data_only: Boolean = false) {
    val colors = app_theme_provider.colors
    val danger_style = !builtin
    val bg = if (danger_style) colors.danger_bg else colors.top_button_bg
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = if (danger_style) colors.danger else colors.card_text_subtitle,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "权限声明",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (danger_style) colors.danger else colors.card_text_title
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (data_only) {
                "数据包不执行代码,只提供技能/工具/模板,由 App 解释执行。"
            } else {
                plugin_permission_text(permissions)
            },
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = colors.card_text_title
        )
    }
}

private data class plugin_capability_row(
    val title: String,
    val subtitle: String,
    val badge: String? = null,
    val badge_danger: Boolean = false,
    val on_click_badge: Boolean = false
)

private data class plugin_capability_group(val title: String, val rows: List<plugin_capability_row>)

@Composable
private fun plugin_capability_groups(
    instance: plugin_instance,
    commands: List<com.jmwl.gostudio.pluginruntime.command_def>,
    views: List<view_def>,
    tools: List<com.jmwl.gostudio.pluginruntime.tool_def>,
    templates: List<com.jmwl.gostudio.pluginruntime.project_template_def>,
    kinds: List<com.jmwl.gostudio.pluginruntime.project_kind_def>,
    languages: List<com.jmwl.gostudio.pluginruntime.language_def>,
    toolchains: List<com.jmwl.gostudio.pluginruntime.toolchain_def>,
    other_settings: List<configuration_def>,
    skills: List<plugin_skill_summary>,
    on_view_skill: (plugin_skill_summary) -> Unit
) {
    val groups by produceState(
        emptyList(), instance.id, commands, views, tools, templates, kinds, languages, toolchains, other_settings, skills
    ) {
        value = withContext(Dispatchers.IO) {
            build_plugin_capability_groups(
                instance, commands, views, tools, templates, kinds, languages, toolchains, other_settings, skills
            )
        }
    }
    if (groups.isEmpty()) return
    val colors = app_theme_provider.colors
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        groups.forEach { group ->
            plugin_detail_section(group.title) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.card_bg)
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    group.rows.forEachIndexed { index, row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(row.title, fontSize = 14.sp, color = colors.card_text_title)
                                if (row.subtitle.isNotBlank()) {
                                    Text(row.subtitle, fontSize = 11.sp, color = colors.card_text_subtitle)
                                }
                            }
                            if (row.badge != null) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    row.badge,
                                    fontSize = 10.sp,
                                    color = if (row.badge_danger) colors.card_text_subtitle else colors.title_highlight,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (row.badge_danger) colors.top_button_bg
                                            else colors.title_highlight.copy(alpha = 0.14f)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            if (row.on_click_badge) {
                                Icon(
                                    Icons.Default.ChevronRight,
                                    contentDescription = "查看全文",
                                    tint = colors.card_text_subtitle,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        if (index < group.rows.lastIndex) {
                            Spacer(
                                Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(colors.dialog_input_bg)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun build_plugin_capability_groups(
    instance: plugin_instance,
    commands: List<com.jmwl.gostudio.pluginruntime.command_def>,
    views: List<view_def>,
    tools: List<com.jmwl.gostudio.pluginruntime.tool_def>,
    templates: List<com.jmwl.gostudio.pluginruntime.project_template_def>,
    kinds: List<com.jmwl.gostudio.pluginruntime.project_kind_def>,
    languages: List<com.jmwl.gostudio.pluginruntime.language_def>,
    toolchains: List<com.jmwl.gostudio.pluginruntime.toolchain_def>,
    other_settings: List<configuration_def>,
    skills: List<plugin_skill_summary>
): List<plugin_capability_group> {
    val groups = mutableListOf<plugin_capability_group>()
    if (commands.isNotEmpty()) {
        groups += plugin_capability_group(
            "命令",
            commands.map { plugin_capability_row(it.title, "") }
        )
    }
    if (views.isNotEmpty()) {
        groups += plugin_capability_group(
            "界面",
            views.map { plugin_capability_row(it.title, view_location_label(it)) }
        )
    }
    val data_tools = if (instance.is_code) emptyList() else instance.tool_defs()
    if (tools.isNotEmpty() || data_tools.isNotEmpty()) {
        val rows = mutableListOf<plugin_capability_row>()
        rows += tools.map { plugin_capability_row(it.name, it.description, badge = "可用") }
        rows += data_tools.map { tool ->
            val supported = tool.kind in tool_engine.supported_kinds
            plugin_capability_row(
                tool.name,
                tool.description,
                badge = if (supported) "可用" else "当前版本不支持",
                badge_danger = !supported
            )
        }
        groups += plugin_capability_group("工具", rows)
    }
    if (templates.isNotEmpty()) {
        groups += plugin_capability_group(
            "项目模板",
            templates.map { plugin_capability_row(it.title, it.description) }
        )
    }
    if (kinds.isNotEmpty()) {
        groups += plugin_capability_group(
            "项目类型",
            kinds.map { kind ->
                plugin_capability_row(
                    kind.title,
                    if (kind.template.isNullOrBlank()) "" else "基于模板 ${kind.template}"
                )
            }
        )
    }
    if (languages.isNotEmpty()) {
        groups += plugin_capability_group(
            "语言",
            languages.map { plugin_capability_row(it.name, it.extensions.joinToString("、")) }
        )
    }
    if (toolchains.isNotEmpty()) {
        groups += plugin_capability_group(
            "工具链",
            toolchains.map { def ->
                val installed = runCatching { toolchain_contributions.installed_version_of(def) }.getOrNull() != null
                plugin_capability_row(
                    def.name,
                    def.description,
                    badge = if (installed) "已安装" else "未安装",
                    badge_danger = !installed
                )
            }
        )
    }
    if (other_settings.isNotEmpty()) {
        groups += plugin_capability_group(
            "设置项",
            other_settings.map { def ->
                plugin_capability_row(def.title, def.description.ifBlank { setting_scope_label(def.scope) })
            }
        )
    }
    if (skills.isNotEmpty()) {
        groups += plugin_capability_group(
            "AI 技能",
            skills.map { skill ->
                plugin_capability_row(skill.name, skill.description, on_click_badge = true)
            }
        )
    }
    return groups
}

fun setting_scope_label(scope: String): String = when (scope) {
    "editor" -> "编辑器级设置"
    "project" -> "项目级设置"
    else -> scope
}

@Composable
private fun plugin_broken_section(record: com.jmwl.gostudio.plugins.plugin_broken_record, on_open_log: () -> Unit) {
    val colors = app_theme_provider.colors
    val time_text = remember(record.at) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(record.at))
    }
    plugin_detail_section("出错详情") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.danger_bg)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(record.reason, fontSize = 12.sp, lineHeight = 18.sp, color = colors.card_text_title)
            Text("发生时间:$time_text", fontSize = 11.sp, color = colors.card_text_subtitle)
            TextButton(onClick = on_open_log, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text("查看日志", fontSize = 12.sp, color = colors.title_highlight)
            }
        }
    }
}

internal data class plugin_skill_summary(val name: String, val description: String, val content: String)

internal fun read_plugin_skill_summaries(instance: plugin_instance): List<plugin_skill_summary> {
    val skills_dir = java.io.File(instance.dir, "skills")
    if (!skills_dir.isDirectory) return emptyList()
    return skills_dir.listFiles()
        ?.filter { it.isDirectory }
        .orEmpty()
        .mapNotNull { sub ->
            val md = java.io.File(sub, "SKILL.md")
            if (!md.isFile) return@mapNotNull null
            runCatching {
                val text = md.readText()
                var name = sub.name.lowercase()
                var description = ""
                if (text.startsWith("---")) {
                    val end = text.indexOf("\n---", 3)
                    if (end > 0) {
                        for (line in text.substring(3, end).lines()) {
                            val idx = line.indexOf(':')
                            if (idx <= 0) continue
                            val key = line.substring(0, idx).trim()
                            val value = line.substring(idx + 1).trim().trim('"').trim('\'')
                            if (key == "name" && value.isNotBlank()) name = value.lowercase()
                            if (key == "description") description = value
                        }
                    }
                }
                plugin_skill_summary(name, description, text)
            }.getOrNull()
        }
}

@Composable
private fun plugin_skill_full_text_dialog(
    skill: plugin_skill_summary,
    on_dismiss: () -> Unit
) {
    val colors = app_theme_provider.colors
    AlertDialog(
        onDismissRequest = on_dismiss,
        containerColor = colors.dialog_bg,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                skill.name,
                color = colors.dialog_text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    skill.content,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.dialog_text
                )
            }
        },
        confirmButton = {
            TextButton(onClick = on_dismiss) {
                Text("关闭", color = colors.dialog_hint)
            }
        }
    )
}

private fun plugin_instance.manifest_v2(): plugin_manifest_v2? {
    if (!is_code) return null
    val text = manifest_text()
    if (text.isBlank()) return null
    return runCatching { plugin_manifest_parser.parse(text) }.getOrNull()
}
