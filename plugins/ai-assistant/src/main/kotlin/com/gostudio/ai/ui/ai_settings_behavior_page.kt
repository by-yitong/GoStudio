package com.gostudio.ai.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.ai.ai_settings_state
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_colors
import com.jmwl.gostudio.ui.theme.app_theme_provider

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ai_behavior_settings_screen(
    scope: UiScope,
    initial: ai_settings_state,
    on_back: () -> Unit,
    on_save: (ai_settings_state) -> Unit
) {
    val colors = app_theme_provider.colors
    var settings by remember { mutableStateOf(initial) }
    val tones = listOf("friendly" to "友好", "professional" to "专业", "concise" to "简洁")
    val depths = listOf(0 to "标准", 1 to "深入", 2 to "极致")

    LaunchedEffect(Unit) { scope.setTitle("AI 行为") }

    // 本地副本与进入页面时的初始状态不一致 = 有未保存修改
    val dirty = settings != initial
    var confirm_discard by remember { mutableStateOf(false) }

    // 返回（顶栏返回键）：有未保存修改先确认，避免误触丢改动
    fun back_requested() {
        if (dirty) confirm_discard = true else on_back()
    }

    BackHandler(enabled = dirty) { confirm_discard = true }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(modifier = Modifier.height(24.dp))

            // 思考深度
            ai_group_title(colors = colors, title = "思考深度")
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
                depths.forEachIndexed { index, (value, label) ->
                    if (index > 0) ai_group_divider()
                    ai_radio_card(
                        icon_name = "Psychology",
                        title = label,
                        description = when (value) { 0 -> "平衡速度与质量（10 轮）"; 1 -> "更深入的多步推理（20 轮）"; else -> "最大推理深度（40 轮）" },
                        selected = settings.thinking_depth == value,
                        colors = colors,
                        is_top = index == 0,
                        is_bottom = index == depths.lastIndex
                    ) {
                        settings = settings.copy(
                            thinking_depth = value,
                            max_agent_iterations = when (value) { 0 -> 10; 1 -> 20; else -> 40 }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 交流语气
            ai_group_title(colors = colors, title = "交流语气")
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
                tones.forEachIndexed { index, (value, label) ->
                    if (index > 0) ai_group_divider()
                    ai_radio_card(
                        icon_name = "RecordVoiceOver",
                        title = label,
                        description = when (value) { "friendly" -> "亲切、易懂、带鼓励"; "professional" -> "严谨、专业、重准确"; else -> "精炼、直击要点" },
                        selected = settings.conversation_tone == value,
                        colors = colors,
                        is_top = index == 0,
                        is_bottom = index == tones.lastIndex
                    ) { settings = settings.copy(conversation_tone = value) }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 自定义提示词
            ai_group_title(colors = colors, title = "自定义提示词")
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
                ai_input_card(icon_name = "Edit", title = "追加系统提示", colors = colors, is_top = true, is_bottom = true) {
                    OutlinedTextField(
                        value = settings.custom_system_prompt,
                        onValueChange = { settings = settings.copy(custom_system_prompt = it) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("追加到默认系统提示之后，例如：始终先解释再改代码", color = colors.input_hint, fontSize = 13.sp) },
                        minLines = 3, maxLines = 6,
                        shape = RoundedCornerShape(0.dp), colors = field_colors(colors)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 思考过程
            ai_group_title(colors = colors, title = "思考过程")
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
                ai_switch_card(icon_name = "Visibility", title = "显示思考过程", description = "展示 AI 读文件、执行命令等中间步骤", checked = settings.show_thinking_process, colors = colors, is_top = true, is_bottom = false) { settings = settings.copy(show_thinking_process = it) }
                ai_group_divider()
                ai_switch_card(icon_name = "UnfoldMore", title = "自动展开", description = "思考过程默认展开（否则折叠只显示标题）", checked = settings.auto_expand_thinking, colors = colors, is_top = false, is_bottom = true) { settings = settings.copy(auto_expand_thinking = it) }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 上下文管理（自动压缩）
            ai_group_title(colors = colors, title = "上下文管理")
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
                ai_switch_card(
                    icon_name = "Compress",
                    title = "自动压缩历史",
                    description = "用量超阈值时把较早的对话摘要成检查点，继续长会话",
                    checked = settings.auto_compact,
                    colors = colors,
                    is_top = true,
                    is_bottom = !settings.auto_compact
                ) { settings = settings.copy(auto_compact = it) }
                if (settings.auto_compact) {
                    ai_group_divider()
                    Column(modifier = Modifier.fillMaxWidth().background(colors.card_bg).padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text("触发阈值", fontSize = 12.sp, color = colors.card_text_title, fontWeight = FontWeight.Medium)
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(70 to "70%", 80 to "80%", 90 to "90%").forEach { (value, label) ->
                                ai_caps_preset_chip(
                                    label = label,
                                    selected = settings.compact_threshold_percent == value,
                                    colors = colors
                                ) { settings = settings.copy(compact_threshold_percent = value) }
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "上下文用量超过模型窗口的该比例时触发（模型级上下文标注优先于全局上限）",
                            fontSize = 10.sp, lineHeight = 13.sp, color = colors.card_text_subtitle
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                ai_save_button(colors = colors, label = "保存设置") { on_save(settings) }
            }

            Spacer(modifier = Modifier.height(40.dp))
        }
    }

    // 返回时有未保存修改：保存 / 放弃 二选一（点空白处留在本页）
    if (confirm_discard) {
        AlertDialog(
            onDismissRequest = { confirm_discard = false },
            containerColor = colors.dialog_bg,
            title = { Text("未保存的修改", color = colors.dialog_text) },
            text = { Text("AI 行为的改动尚未保存，离开将丢失。", fontSize = 13.sp, color = colors.subtitle) },
            confirmButton = {
                TextButton(onClick = {
                    confirm_discard = false
                    on_save(settings)
                }) { Text("保存", color = colors.title_highlight) }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirm_discard = false
                    on_back()
                }) { Text("放弃修改", color = colors.danger) }
            }
        )
    }
}
