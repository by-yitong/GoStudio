package com.jmwl.gostudio.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.command_def
import com.jmwl.gostudio.pluginruntime.menu_context
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.plugins.host.host_icon_registry
import com.jmwl.gostudio.plugins.host.plugin_host
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.jmwl.gostudio.plugins.host.plugin_host_display_name
import com.jmwl.gostudio.plugins.host.run_menu_command
import com.jmwl.gostudio.plugins.host.toolchain_state
import com.jmwl.gostudio.plugins.host.toolchain_status_store
import com.jmwl.gostudio.ui.components.sub_page_top_bar
import com.jmwl.gostudio.ui.theme.app_colors
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private var toolchain_probe_completed = false

@Composable
fun main_tools_screen(
    on_back: () -> Unit,
    on_toolchain_trigger: (toolchain_trigger) -> Unit = {}
) {
    val colors = app_theme_provider.colors
    val scope = rememberCoroutineScope()
    val registry = plugin_host.runtime.registry
    val toolchains by registry.toolchains.collectAsState()
    val commands by registry.commands.collectAsState()
    val plugin_commands = remember(commands) { registry.menu("tools.page", menu_context()) }
    val states by toolchain_status_store.states.collectAsState()
    val state_of = remember(states) { states.associateBy { it.id } }
    var confirm_uninstall by remember { mutableStateOf<toolchain_def?>(null) }
    var first_probe_done by remember { mutableStateOf(toolchain_probe_completed) }

    LaunchedEffect(Unit) {
        if (toolchain_probe_completed) {
            toolchain_status_store.refresh()
            first_probe_done = true
            return@LaunchedEffect
        }
        try {
            toolchain_status_store.refresh_once()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
        } finally {
            toolchain_probe_completed = true
            first_probe_done = true
        }
    }

    val toolchains_probing = toolchains.isNotEmpty() && states.isEmpty()
    val probing = toolchains_probing || (toolchains.isNotEmpty() && !first_probe_done)
    val core = toolchains.filter { it.category == "core" }
    val language_servers = toolchains.filter { it.category == "languageServer" }
    val development = toolchains.filter { it.category != "core" && it.category != "languageServer" }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = { sub_page_top_bar("开发工具", on_back) }
    ) { padding_values ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding_values)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "管理编译器、语言服务器与开发工具",
                fontSize = 14.sp,
                fontWeight = FontWeight.Light,
                color = colors.subtitle,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            )

            Spacer(modifier = Modifier.height(18.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (core.isNotEmpty()) {
                    main_tools_group_title("核心组件")
                    core.forEach { def ->
                        main_tools_tool_card(
                            def = def,
                            state = state_of[def.id],
                            probing = probing,
                            on_install = {
                                on_toolchain_trigger(toolchain_trigger(title = "安装 ${def.name}", id = def.id))
                            },
                            on_update = {
                                on_toolchain_trigger(toolchain_trigger(title = "更新 ${def.name}", id = def.id))
                            },
                            on_request_uninstall = { confirm_uninstall = def }
                        )
                    }
                }

                if (language_servers.isNotEmpty()) {
                    main_tools_group_title("语言服务器")
                    language_servers.forEach { def ->
                        main_tools_tool_card(
                            def = def,
                            state = state_of[def.id],
                            probing = probing,
                            on_install = {
                                on_toolchain_trigger(toolchain_trigger(title = "安装 ${def.name}", id = def.id))
                            },
                            on_update = {
                                on_toolchain_trigger(toolchain_trigger(title = "更新 ${def.name}", id = def.id))
                            },
                            on_request_uninstall = { confirm_uninstall = def }
                        )
                    }
                }

                if (development.isNotEmpty()) {
                    main_tools_group_title("开发工具")
                    development.forEach { def ->
                        main_tools_tool_card(
                            def = def,
                            state = state_of[def.id],
                            probing = probing,
                            on_install = {
                                on_toolchain_trigger(toolchain_trigger(title = "安装 ${def.name}", id = def.id))
                            },
                            on_update = {
                                on_toolchain_trigger(toolchain_trigger(title = "更新 ${def.name}", id = def.id))
                            },
                            on_request_uninstall = { confirm_uninstall = def }
                        )
                    }
                }

                if (plugin_commands.isNotEmpty()) {
                    main_tools_group_title("插件")
                    plugin_commands.forEach { def ->
                        main_tools_command_card(def = def) {
                            plugin_host.scope.launch {
                                withContext(Dispatchers.Main.immediate) {
                                    run_menu_command(
                                        def,
                                        CommandArgs(project = null, file = null, params = emptyMap()),
                                        save_open_files = false
                                    )
                                }
                            }
                        }
                    }
                }

                main_tools_info_card(
                    icon = Icons.Default.Info,
                    title = "安装说明",
                    lines = listOf(
                        "所有工具通过 apk / go install 安装到 Alpine rootfs",
                        "Go 安装路径：/usr/lib/go，gopls 在 /home/go/bin",
                        "首次安装会测速国内镜像源并配置 apk 源"
                    )
                )
            }
        }
    }

    confirm_uninstall?.let { def ->
        AlertDialog(
            onDismissRequest = { confirm_uninstall = null },
            containerColor = colors.dialog_bg,
            title = { Text("卸载 ${def.name}", color = colors.dialog_text) },
            text = {
                Text(
                    "卸载后,依赖「${def.name}」的插件与项目将无法运行。",
                    color = colors.dialog_hint
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm_uninstall = null
                    on_toolchain_trigger(toolchain_trigger(title = "卸载 ${def.name}", id = def.id, uninstall = true))
                }) {
                    Text("卸载", color = colors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm_uninstall = null }) {
                    Text("取消", color = colors.dialog_hint)
                }
            }
        )
    }
}

private fun toolchain_has_update(def: toolchain_def, state: toolchain_state?): Boolean {
    val declared = def.version?.trim()?.removePrefix("v")?.takeIf { it.isNotEmpty() } ?: return false
    val installed = state?.installed_version?.trim()?.removePrefix("v")?.takeIf { it.isNotEmpty() } ?: return false
    return installed != declared
}

internal enum class toolchain_card_action { PROBING, INSTALL, UPDATE }

internal data class toolchain_card_view(
    val status_text: String,
    val status_danger: Boolean,
    val installed: Boolean,
    val installing: Boolean,
    val show_uninstall: Boolean,
    val action: toolchain_card_action?
)

internal fun toolchain_card_view_of(
    def: toolchain_def,
    state: toolchain_state?,
    probing: Boolean
): toolchain_card_view {
    val status = state?.status ?: ToolchainStatus.NOT_INSTALLED
    val installed = status == ToolchainStatus.INSTALLED
    val installed_version = state?.installed_version.orEmpty()
    val has_update = installed && toolchain_has_update(def, state)
    val installing = status == ToolchainStatus.INSTALLING
    val status_text = when {
        probing -> "检测中"
        installing -> "安装中"
        installed -> when {
            has_update -> "可更新"
            installed_version.isNotBlank() -> "已安装 · $installed_version"
            else -> "已安装"
        }
        else -> "未安装"
    }
    val action = when {
        installing -> null
        probing -> toolchain_card_action.PROBING
        status == ToolchainStatus.NOT_INSTALLED -> toolchain_card_action.INSTALL
        has_update -> toolchain_card_action.UPDATE
        else -> null
    }
    return toolchain_card_view(
        status_text = status_text,
        status_danger = has_update,
        installed = installed,
        installing = installing,
        show_uninstall = installed && (def.uninstall != null || def.uninstall_recipe != null),
        action = action
    )
}

@Composable
private fun main_tools_tool_card(
    def: toolchain_def,
    state: toolchain_state?,
    probing: Boolean,
    on_install: () -> Unit,
    on_update: () -> Unit,
    on_request_uninstall: () -> Unit
) {
    val colors = app_theme_provider.colors
    val view = toolchain_card_view_of(def = def, state = state, probing = probing)
    val installed = view.installed
    val status_text = view.status_text
    val status_danger = view.status_danger

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = colors.card_bg),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                main_tools_icon_box(icon = toolchain_category_icon(def.category), title = def.name, colors = colors)

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = def.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.card_text_title
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                status_danger -> colors.warning.copy(alpha = 0.16f)
                                installed -> colors.dialog_clone_bg.copy(alpha = 0.18f)
                                else -> colors.card_text_subtitle.copy(alpha = 0.12f)
                            }
                        ) {
                            Text(
                                text = status_text,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium,
                                color = when {
                                    status_danger -> colors.warning
                                    installed -> colors.dialog_clone_bg
                                    else -> colors.card_text_subtitle
                                },
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = def.description,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Light,
                        color = colors.card_text_subtitle
                    )
                    if (def.owner != builtin_owner) {
                        Text(
                            text = "由插件 ${plugin_host_display_name(def.owner)} 提供",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Light,
                            color = colors.card_text_subtitle.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (view.installing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.dialog_clone_bg
                    )
                } else {
                    if (view.show_uninstall) {
                        TextButton(onClick = on_request_uninstall) {
                            Text(
                                text = "卸载",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.card_text_subtitle
                            )
                        }
                    }
                    when (view.action) {
                        toolchain_card_action.PROBING -> main_tools_install_button("检测中", on_install, enabled = false)
                        toolchain_card_action.INSTALL -> main_tools_install_button("安装", on_install)
                        toolchain_card_action.UPDATE -> main_tools_install_button("更新", on_update)
                        null -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun main_tools_install_button(text: String, on_click: () -> Unit, enabled: Boolean = true) {
    val colors = app_theme_provider.colors
    Button(
        onClick = on_click,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.dialog_clone_bg,
            contentColor = colors.dialog_clone_text
        ),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        modifier = Modifier.height(34.dp)
    ) {
        Icon(
            Icons.Default.Download,
            contentDescription = null,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun main_tools_command_card(def: command_def, on_click: () -> Unit) {
    val colors = app_theme_provider.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = colors.card_bg),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            main_tools_icon_box(
                icon = host_icon_registry.icon(def.icon) ?: Icons.Default.Extension,
                title = def.title,
                colors = colors
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = def.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.card_text_title
                )
                Text(
                    text = "由插件 ${plugin_host_display_name(def.owner)} 提供",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Light,
                    color = colors.card_text_subtitle
                )
            }
            TextButton(onClick = on_click) {
                Text(
                    text = "运行",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.title_highlight
                )
            }
        }
    }
}

private fun toolchain_category_icon(category: String): ImageVector = when (category) {
    "core" -> Icons.Default.Code
    "languageServer" -> Icons.Default.AutoAwesome
    else -> Icons.Default.Build
}

@Composable
private fun main_tools_info_card(
    icon: ImageVector,
    title: String,
    lines: List<String>
) {
    val colors = app_theme_provider.colors

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = colors.card_bg),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            main_tools_icon_box(icon = icon, title = title, colors = colors)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.card_text_title
                )
                lines.forEach { line ->
                    Text(
                        text = line,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Light,
                        color = colors.card_text_subtitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun main_tools_icon_box(
    icon: ImageVector,
    title: String,
    colors: app_colors
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card_icon_bg.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = title,
            tint = colors.card_icon_bg,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun main_tools_group_title(title: String) {
    val colors = app_theme_provider.colors
    Text(
        text = title,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = colors.title_highlight,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp)
    )
}
