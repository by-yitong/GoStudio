package com.gostudio.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.ai.ai_assistant_runtime
import com.gostudio.ai.mcp.ai_mcp_manager
import com.gostudio.ai.mcp.mcp_framing
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_colors
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun ai_mcp_settings_screen(
    scope: UiScope,
    services: PluginContext,
    runtime: ai_assistant_runtime,
    project: ProjectHandle?,
    on_back: () -> Unit
) {
    val colors = app_theme_provider.colors
    val coroutine = rememberCoroutineScope()
    LaunchedEffect(Unit) { scope.setTitle("MCP 配置") }
    var manager_state by remember(project) { mutableStateOf<ai_mcp_manager?>(null) }
    LaunchedEffect(project) {
        manager_state = runtime.mcp_settings_manager(project)
    }
    val manager = manager_state
    if (manager == null) {
        Box(modifier = Modifier.fillMaxSize())
        return
    }
    var global_configs by remember { mutableStateOf(manager.list_global_configs()) }
    var project_configs by remember { mutableStateOf(manager.list_project_configs()) }
    var show_raw by remember { mutableStateOf(false) }
    var raw_global by remember { mutableStateOf("") }
    var raw_project by remember { mutableStateOf("") }
    var show_add_dialog by remember { mutableStateOf(false) }
    var add_target_global by remember { mutableStateOf(true) }
    var log_server by remember { mutableStateOf<String?>(null) }

    fun reload() {
        global_configs = manager.list_global_configs()
        project_configs = manager.list_project_configs()
    }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Spacer(modifier = Modifier.height(16.dp))

            // 模式切换：表单 / 原始 JSON
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ai_mode_tab("表单", !show_raw, colors) { show_raw = false }
                ai_mode_tab("原始 JSON", show_raw, colors) {
                    raw_global = runCatching { manager.global_config_file().readText() }.getOrDefault("{\n  \"mcpServers\": {}\n}")
                    raw_project = manager.project_config_file()?.let { runCatching { it.readText() }.getOrDefault("{\n  \"mcpServers\": {}\n}") } ?: ""
                    show_raw = true
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (!show_raw) {
                // ===== 表单模式 =====
                // 全局服务器
                ai_group_title(colors = colors, title = "全局服务器（~/.ai/mcp.json）")
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
                    if (global_configs.isEmpty()) {
                        ai_empty_hint(colors, "暂无全局服务器")
                    } else {
                        global_configs.forEachIndexed { index, cfg ->
                            if (index > 0) ai_group_divider()
                            ai_mcp_server_card(cfg, colors, is_top = index == 0, is_bottom = index == global_configs.lastIndex,
                                on_click = { log_server = cfg.name },
                                on_delete = {
                                    manager.save_configs(manager.global_config_file(), global_configs.filter { it.name != cfg.name })
                                    reload()
                                }
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                    ai_add_button(colors) { add_target_global = true; show_add_dialog = true }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 项目服务器
                ai_group_title(colors = colors, title = if (project != null) "项目服务器（.ai/mcp.json）" else "项目服务器（需在项目中配置）")
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
                    if (project_configs.isEmpty()) {
                        ai_empty_hint(colors, "暂无项目服务器")
                    } else {
                        project_configs.forEachIndexed { index, cfg ->
                            if (index > 0) ai_group_divider()
                            ai_mcp_server_card(cfg, colors, is_top = index == 0, is_bottom = index == project_configs.lastIndex,
                                on_click = { log_server = cfg.name },
                                on_delete = {
                                    manager.project_config_file()?.let { f ->
                                        manager.save_configs(f, project_configs.filter { it.name != cfg.name })
                                        reload()
                                    }
                                }
                            )
                        }
                    }
                }
                if (project != null) {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                        ai_add_button(colors) { add_target_global = false; show_add_dialog = true }
                    }
                }
                ai_hint_text(colors = colors, text = "点服务器行可查看该 server 的运行日志（stderr）")
            } else {
                // ===== 原始 JSON 模式 =====
                ai_group_title(colors = colors, title = "全局 mcp.json")
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
                    OutlinedTextField(
                        value = raw_global,
                        onValueChange = { raw_global = it },
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        minLines = 6, maxLines = 12,
                        textStyle = TextStyle(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(8.dp), colors = field_colors(colors)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
                    ai_save_button(colors = colors, label = "保存全局") {
                        coroutine.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { manager.global_config_file().writeText(raw_global) }
                            }
                            reload()
                            services.ui.toast("已保存")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (project != null) {
                    ai_group_title(colors = colors, title = "项目 mcp.json")
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
                        OutlinedTextField(
                            value = raw_project,
                            onValueChange = { raw_project = it },
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            minLines = 6, maxLines = 12,
                            textStyle = TextStyle(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                            shape = RoundedCornerShape(8.dp), colors = field_colors(colors)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
                        ai_save_button(colors = colors, label = "保存项目") {
                            coroutine.launch {
                                withContext(Dispatchers.IO) {
                                    manager.project_config_file()?.let { runCatching { it.writeText(raw_project) } }
                                }
                                reload()
                                services.ui.toast("已保存")
                            }
                        }
                    }
                }
            }
        Spacer(modifier = Modifier.height(40.dp))
    }

    // 添加 server 对话框
    if (show_add_dialog) {
        ai_mcp_add_dialog(
            colors = colors,
            is_global = add_target_global,
            on_dismiss = { show_add_dialog = false },
            on_confirm = { cfg ->
                if (add_target_global) {
                    manager.save_configs(manager.global_config_file(), global_configs + cfg)
                } else {
                    manager.project_config_file()?.let { manager.save_configs(it, project_configs + cfg) }
                }
                reload()
                show_add_dialog = false
            }
        )
    }

    log_server?.let { name ->
        ai_mcp_log_sheet(
            server_name = name,
            log_flow = manager.stderr_log(name),
            on_dismiss = { log_server = null }
        )
    }
}

/** MCP server 卡片（名称 + command + 删除）；点行查看运行日志 */
@Composable
private fun ai_mcp_server_card(
    cfg: ai_mcp_manager.mcp_server_config,
    colors: app_colors,
    is_top: Boolean,
    is_bottom: Boolean,
    on_click: () -> Unit,
    on_delete: () -> Unit
) {
    val interaction_source = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier.fillMaxWidth().background(colors.card_bg)
            .clickable(interactionSource = interaction_source, indication = null, onClick = on_click)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ai_icon_chip("Hub", colors)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Text(cfg.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.card_text_title)
            Text(cfg.command + if (cfg.args.isNotEmpty()) " " + cfg.args.joinToString(" ") else "",
                fontSize = 10.sp, color = colors.card_text_subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Surface(
            modifier = Modifier.size(28.dp), shape = CircleShape,
            color = colors.danger_bg.copy(alpha = 0.3f), onClick = on_delete
        ) {
            Box(contentAlignment = Alignment.Center) {
                ai_icon("Delete", colors.danger, 14.dp, contentDescription = "删除")
            }
        }
    }
}

/** 添加 MCP server 对话框：名称 / 命令 / 参数 / 环境变量 / 消息分帧 */
@Composable
private fun ai_mcp_add_dialog(
    colors: app_colors,
    is_global: Boolean,
    on_dismiss: () -> Unit,
    on_confirm: (ai_mcp_manager.mcp_server_config) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var args_text by remember { mutableStateOf("") }
    var env_text by remember { mutableStateOf("") }
    var framing by remember { mutableStateOf(mcp_framing.CONTENT_LENGTH) }
    AlertDialog(
        onDismissRequest = on_dismiss,
        containerColor = colors.dialog_bg,
        title = { Text(if (is_global) "添加全局服务器" else "添加项目服务器", color = colors.dialog_text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("名称") }, singleLine = true, colors = field_colors(colors))
                OutlinedTextField(value = command, onValueChange = { command = it }, label = { Text("命令 (command)") }, singleLine = true, colors = field_colors(colors))
                OutlinedTextField(value = args_text, onValueChange = { args_text = it }, label = { Text("参数 (空格分隔)") }, singleLine = true, colors = field_colors(colors))
                OutlinedTextField(value = env_text, onValueChange = { env_text = it }, label = { Text("环境变量 (KEY=value,逗号分隔)") }, singleLine = true, colors = field_colors(colors))
                Text("消息分帧", fontSize = 12.sp, color = colors.dialog_text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ai_mode_tab("带长度头（默认）", framing == mcp_framing.CONTENT_LENGTH, colors) { framing = mcp_framing.CONTENT_LENGTH }
                    ai_mode_tab("按行", framing == mcp_framing.NEWLINE, colors) { framing = mcp_framing.NEWLINE }
                }
                Text("多数服务用默认即可；连不上时再试按行", fontSize = 10.sp, color = colors.subtitle)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                mcp_config_from_form(name, command, args_text, env_text, framing)?.let(on_confirm)
            }) { Text("添加", color = colors.title_highlight) }
        },
        dismissButton = { TextButton(onClick = on_dismiss) { Text("取消", color = colors.subtitle) } }
    )
}

/** 把表单输入（名称/命令/参数串/环境变量串/分帧方式）解析成 server 配置；名称或命令为空返回 null */
internal fun mcp_config_from_form(
    name: String,
    command: String,
    args_text: String,
    env_text: String,
    framing: mcp_framing
): ai_mcp_manager.mcp_server_config? {
    val trimmed_name = name.trim()
    val trimmed_command = command.trim()
    if (trimmed_name.isEmpty() || trimmed_command.isEmpty()) return null
    val args = args_text.split(" ").filter { it.isNotBlank() }
    val env = env_text.split(",").mapNotNull {
        val idx = it.indexOf('=')
        if (idx > 0) it.substring(0, idx).trim() to it.substring(idx + 1).trim() else null
    }.toMap()
    return ai_mcp_manager.mcp_server_config(trimmed_name, trimmed_command, args, env, framing)
}

/** MCP server 运行日志底部弹层：实时显示 stderr 输出，自动滚到最新，支持刷新与清空显示 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ai_mcp_log_sheet(
    server_name: String,
    log_flow: StateFlow<List<String>>,
    on_dismiss: () -> Unit
) {
    val colors = app_theme_provider.colors
    val lines by log_flow.collectAsState()
    var cleared by remember(server_name) { mutableStateOf(false) }
    val visible = if (cleared) emptyList() else lines
    val list_state = rememberLazyListState()
    LaunchedEffect(visible.size) {
        if (visible.isNotEmpty()) list_state.animateScrollToItem(visible.size - 1)
    }

    ModalBottomSheet(
        onDismissRequest = on_dismiss,
        containerColor = colors.gradient_start,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    server_name,
                    fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.title_large,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { cleared = false }) {
                    Text("刷新", fontSize = 12.sp, color = colors.title_highlight)
                }
                TextButton(onClick = { cleared = true }) {
                    Text("清空显示", fontSize = 12.sp, color = colors.subtitle)
                }
            }
            if (visible.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("暂无日志", fontSize = 12.sp, color = colors.subtitle)
                    Text("server 启动或运行后，标准错误输出会显示在这里", fontSize = 10.sp, color = colors.subtitle.copy(alpha = 0.7f))
                }
            } else {
                LazyColumn(state = list_state, modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    itemsIndexed(visible) { _, line ->
                        Text(
                            line,
                            fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                            color = colors.card_text_subtitle,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
