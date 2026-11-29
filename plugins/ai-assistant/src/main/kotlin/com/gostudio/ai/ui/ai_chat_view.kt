package com.gostudio.ai.ui

import android.net.Uri
import android.provider.OpenableColumns

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.ai.ai_agent_loop
import com.gostudio.ai.ai_assistant_runtime
import com.gostudio.ai.ai_message_role
import com.gostudio.ai.effective_context_chars
import com.gostudio.ai.model_capabilities_of
import com.gostudio.ai.provider_instance
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.UiContainers
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 待发送的附件（已转换为可直接拼接的文本片段） */
private data class ai_pending_attachment(
    val name: String,
    val content: String
)

private const val ai_attachment_max_text_bytes = 64 * 1024
private const val ai_attachment_max_file_bytes = 8 * 1024 * 1024

/** AI 聊天主视图：消息流、模型切换、附件上传、排队与上下文用量提示、输入区（含自动补全与停止/发送） */
@Composable
fun ai_chat_view(
    scope: UiScope,
    services: PluginContext,
    runtime: ai_assistant_runtime
) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    val coroutine = rememberCoroutineScope()
    val project: ProjectHandle? = scope.project ?: services.workspace.currentProject
    val agent_key = remember(project) { runtime.agent_key_for(project) }
    var agent_state by remember(project) { mutableStateOf<ai_agent_loop?>(null) }
    LaunchedEffect(project) {
        val loaded = runtime.agent_for(project)
        agent_state = loaded
        loaded.initialize()
    }

    val in_editor_side = scope.container == UiContainers.EDITOR_SIDE
    LaunchedEffect(Unit) {
        if (!in_editor_side) scope.setTitle("AI 助手")
    }

    fun open_settings() {
        coroutine.launch {
            if (in_editor_side) services.ui.openScreen("settings") else services.ui.openPage("settings")
        }
    }

    fun open_history() {
        coroutine.launch {
            if (in_editor_side) services.ui.openScreen("history") else services.ui.openPage("history")
        }
    }

    val agent = agent_state
    if (agent == null) {
        Box(modifier = Modifier.fillMaxSize().background(colors.gradient_start))
        return
    }

    var input by rememberSaveable { mutableStateOf("") }
    var cursor_pos by remember { mutableStateOf(0) }
    val is_running by agent.is_running.collectAsState()
    val is_compacting by agent.compaction_running.collectAsState()
    val context_usage by agent.context_usage.collectAsState()
    val queued_count by agent.queued_count.collectAsState()
    // 消息列表经 StateFlow 收集：发射即重组（此前直接读 SnapshotStateList 曾出现回复完成但 UI 卡「思考中」）
    val agent_messages = agent.messages.collectAsState().value
    val list_state = rememberLazyListState()
    // 思考过程开关：顶层读一次（避免每条消息组合里都读存储）
    val show_thinking = remember { runtime.settings.cached_ai_settings().show_thinking_process }
    val auto_expand_thinking = remember { runtime.settings.cached_ai_settings().auto_expand_thinking }
    val last_text_len = agent_messages.lastOrNull()?.text?.length ?: 0
    var show_usage_sheet by remember { mutableStateOf(false) }
    var current_choice by remember {
        mutableStateOf(
            runtime.session_choice_of(agent_key)
                ?: com.gostudio.ai.ai_model_choice.from_settings(runtime.settings.cached_ai_settings())
        )
    }
    var instances by remember { mutableStateOf(runtime.settings.cached_ai_settings().instances) }

    fun reload_instances(): List<provider_instance> {
        val latest = runtime.settings.cached_ai_settings().instances
        instances = latest
        return latest
    }

    fun clear_conversation() {
        coroutine.launch {
            if (services.ui.confirm("清空对话", "确定要清空当前对话吗？此操作不可撤销。", confirmText = "清空")) {
                agent.clear_messages()
            }
        }
    }

    // 新消息 or 流式增长 or 等待气泡出现时自动滚到底
    LaunchedEffect(agent_messages.size, last_text_len, is_running) {
        if (agent_messages.isNotEmpty()) {
            // 等待气泡是列表尾部的额外 item：显示中滚到它，否则滚到最后一条消息
            val waiting = is_running && agent_messages.none { it.streaming }
            list_state.animateScrollToItem(agent_messages.size - if (waiting) 0 else 1)
        }
    }

    val prefill = scope.input as? ai_chat_prefill
    LaunchedEffect(prefill?.token) {
        val target = prefill ?: return@LaunchedEffect
        if (ai_chat_session_state.mark_prefill_handled(target.token)) {
            agent.send_user_message(target.text)
        }
    }

    // 待发送附件
    val attachments = remember { mutableStateListOf<ai_pending_attachment>() }
    var plus_menu_open by remember { mutableStateOf(false) }

    fun append_attachment(name: String, content: String) {
        attachments.add(ai_pending_attachment(name, content))
    }

    fun upload_target_dir(): java.io.File {
        return (if (project != null && project.root.isDirectory) {
            java.io.File(project.root, "ai_uploads")
        } else {
            java.io.File(services.plugin.dataDir, "ai_uploads")
        }).apply { mkdirs() }
    }

    fun query_display_name(uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        }.getOrNull() ?: "file"
    }

    // 上传文件：文本内容直接拼进消息；二进制文件复制进项目 ai_uploads 后附路径
    val file_picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutine.launch(Dispatchers.IO) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.readBytes()
                }
            }.getOrNull()
            if (bytes == null) {
                withContext(Dispatchers.Main) { services.ui.toast("读取文件失败") }
                return@launch
            }
            if (bytes.size > ai_attachment_max_file_bytes) {
                withContext(Dispatchers.Main) { services.ui.toast("文件超过 8MB，无法上传") }
                return@launch
            }
            val name = query_display_name(uri)
            val is_text = bytes.indexOf(0) < 0
            if (is_text) {
                val text = String(bytes, Charsets.UTF_8)
                val clipped = if (text.length > ai_attachment_max_text_bytes) {
                    text.take(ai_attachment_max_text_bytes) + "\n…(内容过长已截断)"
                } else {
                    text
                }
                withContext(Dispatchers.Main) {
                    append_attachment(name, "[附件: $name]\n$clipped\n[附件结束]")
                }
            } else {
                val target = java.io.File(upload_target_dir(), name)
                runCatching { target.writeBytes(bytes) }
                withContext(Dispatchers.Main) {
                    append_attachment(name, "[文件已复制到项目: ${target.absolutePath}]")
                }
            }
        }
    }

    // 上传图片：复制进项目 ai_uploads，消息中附上路径
    val image_picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutine.launch(Dispatchers.IO) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.readBytes()
                }
            }.getOrNull()
            if (bytes == null) {
                withContext(Dispatchers.Main) { services.ui.toast("读取文件失败") }
                return@launch
            }
            if (bytes.size > ai_attachment_max_file_bytes) {
                withContext(Dispatchers.Main) { services.ui.toast("文件超过 8MB，无法上传") }
                return@launch
            }
            var name = query_display_name(uri).ifBlank { "image" }
            if (!name.contains('.')) name += ".png"
            val target = java.io.File(upload_target_dir(), name)
            runCatching { target.writeBytes(bytes) }
            // 模型能力标注了不支持图片时提醒（未标注的不打扰）
            val image_caps = runtime.effective_ai_settings(agent_key)
                .model_capabilities_of(current_choice.model)?.supports_image
            withContext(Dispatchers.Main) {
                append_attachment(name, "[图片已保存到项目: ${target.absolutePath}]")
                if (image_caps == false) {
                    services.ui.toast("当前模型未开启图片输入，图片仅以文件路径附加")
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.gradient_start)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (in_editor_side) {
                IconButton(onClick = { scope.close() }) {
                    ai_icon("ArrowBack", colors.title_large, 24.dp, contentDescription = "返回")
                }
            }
            ai_model_selector(
                services = services,
                current_choice = current_choice,
                instances = instances,
                on_choice = { choice ->
                    runtime.set_session_choice(agent_key, choice)
                    current_choice = choice
                },
                agent_running = is_running,
                context_usage = context_usage,
                on_context_badge_click = { show_usage_sheet = true },
                on_open_settings = { open_settings() },
                on_clear_conversation = { clear_conversation() },
                reload_instances = { reload_instances() },
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { open_history() }, modifier = Modifier.size(38.dp)) {
                ai_icon("History", colors.title_large, 21.dp, contentDescription = "历史会话", fallback_name = "History")
            }
            IconButton(onClick = { open_settings() }, modifier = Modifier.size(38.dp)) {
                ai_icon("Settings", colors.title_large, 21.dp, contentDescription = "AI 设置", fallback_name = "Settings")
            }
        }

        // 消息流
        if (agent_messages.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    // 参考图：居中大字问候
                    Text(
                        text = "你想探索什么？",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.title_large
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = list_state,
                contentPadding = PaddingValues(vertical = 6.dp)
            ) {
                itemsIndexed(agent_messages, key = { _, msg -> msg.uid }) { index, msg ->
                    ai_message_bubble(
                        services = services,
                        message = msg,
                        show_thinking = show_thinking,
                        auto_expand_thinking = auto_expand_thinking,
                        on_copy = { services.clipboard.write(msg.text) },
                        on_share = { share_text(services, msg.text) },
                        on_delete = { agent.delete_message(index) },
                        on_regenerate = if (msg.role == ai_message_role.ASSISTANT) {
                            { agent.regenerate_last() }
                        } else null,
                        on_edit = if (msg.role == ai_message_role.USER) {
                            { new_text -> agent.edit_and_resend_user(index, new_text) }
                        } else null
                    )
                }
                // agent 运行中但还没有流式占位消息（发送后到占位插入前、工具轮次之间）：显示等待气泡
                if (is_running && agent_messages.none { it.streaming }) {
                    item(key = "waiting-bubble") { ai_waiting_bubble() }
                }
                // 上下文压缩进行中（要调一次模型生成摘要，可能数秒）
                if (is_compacting) {
                    item(key = "compacting") { ai_compacting_indicator() }
                }
            }
        }

        // 待发送附件 chips / 排队提示
        if (queued_count > 0 && is_running) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ai_icon("Schedule", colors.subtitle, 12.dp)
                Text(
                    text = "已排队 $queued_count 条消息，当前步骤结束后发送",
                    fontSize = 10.5.sp, color = colors.subtitle
                )
            }
        }
        if (attachments.isNotEmpty()) {
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                attachments.forEachIndexed { index, attachment ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.card_bg
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ai_icon("InsertDriveFile", colors.subtitle, 13.dp)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = attachment.name,
                                fontSize = 11.sp,
                                color = colors.card_text_title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 120.dp)
                            )
                            ai_icon("Close", colors.subtitle, 14.dp, contentDescription = "移除附件",
                                modifier = Modifier.clickable { attachments.removeAt(index) })
                        }
                    }
                }
            }
        }

        // 输入区：单一圆角胶囊（参考图：+ 在内、无边框输入、发送键内嵌右侧）
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .imePadding(),
            shape = RoundedCornerShape(26.dp),
            color = colors.card_bg,
            border = BorderStroke(1.dp, colors.input_border.copy(alpha = 0.5f)),
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                // + 号：选择上传文件/图片
                Box {
                    FilledIconButton(
                        onClick = { plus_menu_open = true },
                        modifier = Modifier.size(38.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = colors.editor_bg,
                            contentColor = colors.top_button_icon
                        )
                    ) {
                        ai_icon("Add", colors.top_button_icon, 20.dp, contentDescription = "添加附件")
                    }
                    DropdownMenu(
                        expanded = plus_menu_open,
                        onDismissRequest = { plus_menu_open = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("上传文件", color = colors.dialog_text, fontSize = 13.sp) },
                            leadingIcon = { ai_icon("InsertDriveFile", colors.subtitle, 18.dp) },
                            onClick = {
                                plus_menu_open = false
                                file_picker.launch("*/*")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("上传图片", color = colors.dialog_text, fontSize = 13.sp) },
                            leadingIcon = { ai_icon("Image", colors.subtitle, 18.dp) },
                            onClick = {
                                plus_menu_open = false
                                image_picker.launch("image/*")
                            }
                        )
                    }
                }

                // 输入框 + 自动补全浮层（Box 锚点）
                Box(modifier = Modifier.weight(1f).heightIn(min = 38.dp)) {
                    if (input.isEmpty()) {
                        Text(
                            text = "有什么我能帮您的吗？",
                            fontSize = 14.sp,
                            color = colors.input_hint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .matchParentSize()
                                .wrapContentHeight(Alignment.CenterVertically)
                                .padding(start = 8.dp)
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            cursor_pos = it.length
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                        textStyle = TextStyle(fontSize = 14.sp, color = colors.input_text),
                        cursorBrush = SolidColor(colors.title_highlight),
                        maxLines = 4
                    )
                    ai_input_completion_overlay(
                        text = input,
                        cursor = cursor_pos,
                        project_dir = project?.root,
                        global_prompts_dir = runtime.global_prompts_dir(),
                        project_prompts_dir = runtime.project_prompts_dir(project),
                        on_select = { insert, trigger_start, _ ->
                            input = input.substring(0, trigger_start) + insert
                            cursor_pos = input.length
                        }
                    )
                }

                if (is_running) {
                    // 运行中：停止（取消本轮，排队消息清空）
                    FilledIconButton(
                        onClick = { agent.cancel() },
                        modifier = Modifier.size(38.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.danger)
                    ) {
                        ai_icon("Close", colors.dialog_clone_text, 22.dp, contentDescription = "停止", fallback_name = "Stop")
                    }
                } else {
                    FilledIconButton(
                        onClick = {
                            val text = input.trim()
                            if (text.isNotEmpty() || attachments.isNotEmpty()) {
                                val attachment_block = attachments.joinToString("\n\n") { it.content }
                                val full_text = listOf(attachment_block, text)
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n\n")
                                agent.send_user_message(full_text)
                                attachments.clear()
                                input = ""
                                cursor_pos = 0
                            }
                        },
                        modifier = Modifier.size(38.dp),
                        shape = CircleShape,
                        enabled = input.isNotBlank() || attachments.isNotEmpty(),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = colors.title_highlight,
                            disabledContainerColor = colors.title_highlight.copy(alpha = 0.3f)
                        )
                    ) {
                        ai_icon("ArrowUpward", colors.dialog_clone_text, 20.dp, contentDescription = "发送", fallback_name = "Send")
                    }
                }
            }
        }
    }

    // 上下文用量详情弹层（徽标点击）
    if (show_usage_sheet) {
        ai_context_usage_sheet(
            usage = context_usage,
            limit_chars = runtime.effective_ai_settings(agent_key).effective_context_chars(),
            on_compact_now = { agent.compact_now() },
            on_dismiss = { show_usage_sheet = false }
        )
    }
}
