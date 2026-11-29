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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.ai.ai_assistant_runtime
import com.gostudio.ai.skills.ai_skill
import com.gostudio.ai.skills.skill_source
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_colors
import com.jmwl.gostudio.ui.theme.app_theme_provider

@Composable
internal fun ai_skill_settings_screen(
    scope: UiScope,
    services: PluginContext,
    runtime: ai_assistant_runtime,
    project: ProjectHandle?,
    on_back: () -> Unit
) {
    val colors = app_theme_provider.colors
    LaunchedEffect(Unit) { scope.setTitle("Skill 配置") }
    val manager = remember(project) { runtime.skill_settings_manager(project).also { it.discover() } }
    var skills by remember { mutableStateOf(manager.all()) }
    var show_create_dialog by remember { mutableStateOf(false) }
    var viewing_skill by remember { mutableStateOf<ai_skill?>(null) }

    fun reload() { skills = manager.all() }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Spacer(modifier = Modifier.height(20.dp))

        // 创建按钮 + AI 创建提示
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ai_add_button(colors, label = "创建技能") { show_create_dialog = true }
        }
        ai_hint_text(colors = colors, text = "💡 也可在对话里让 AI 自动创建技能（描述需求，如\"创建一个 code-review 技能\"）")

        Spacer(modifier = Modifier.height(16.dp))

        ai_group_title(colors = colors, title = "已安装技能（${skills.size}）")
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))) {
            if (skills.isEmpty()) {
                ai_empty_hint(colors, "暂无技能")
            } else {
                skills.forEachIndexed { index, skill ->
                    if (index > 0) ai_group_divider()
                    ai_skill_card(skill, colors, is_top = index == 0, is_bottom = index == skills.lastIndex,
                        on_view = { viewing_skill = skill },
                        on_delete = {
                            if (manager.delete_skill(skill.name)) { reload(); services.ui.toast("已删除 ${skill.name}") }
                            else services.ui.toast("内置技能不可删除")
                        }
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(40.dp))
    }

    // 创建技能对话框
    if (show_create_dialog) {
        ai_skill_create_dialog(
            colors = colors,
            on_dismiss = { show_create_dialog = false },
            on_create = { name, desc, content ->
                if (manager.create_skill(name, desc, content)) {
                    reload()
                    services.ui.toast("技能 $name 已创建")
                } else {
                    services.ui.toast("创建失败")
                }
                show_create_dialog = false
            }
        )
    }

    // 查看技能内容
    viewing_skill?.let { skill ->
        val content = remember(skill) { manager.read_skill_content(skill.name) }
        AlertDialog(
            onDismissRequest = { viewing_skill = null },
            containerColor = colors.dialog_bg,
            title = { Text(skill.name, color = colors.dialog_text, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(skill.description, fontSize = 12.sp, color = colors.subtitle)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(content ?: "(无法读取)", fontSize = 11.sp, color = colors.card_text_title,
                        modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 300.dp))
                }
            },
            confirmButton = { TextButton(onClick = { viewing_skill = null }) { Text("关闭", color = colors.title_highlight) } }
        )
    }
}

/** Skill 卡片 */
@Composable
private fun ai_skill_card(
    skill: ai_skill,
    colors: app_colors,
    is_top: Boolean, is_bottom: Boolean,
    on_view: () -> Unit,
    on_delete: () -> Unit
) {
    val interaction_source = remember { MutableInteractionSource() }
    val source_label = when (skill.source) {
        skill_source.BUILT_IN -> "内置"
        skill_source.GLOBAL -> "全局"
        skill_source.PROJECT -> "项目"
        skill_source.PLUGIN -> "插件"
    }
    val can_delete = skill.source != skill_source.BUILT_IN &&
        skill.source != skill_source.PLUGIN
    Row(
        modifier = Modifier.fillMaxWidth().background(colors.card_bg)
            .clickable(interactionSource = interaction_source, indication = null, onClick = on_view)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ai_icon_chip("AutoAwesome", colors)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(skill.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.card_text_title)
                Spacer(modifier = Modifier.width(6.dp))
                Surface(shape = RoundedCornerShape(4.dp), color = colors.title_highlight.copy(alpha = 0.15f)) {
                    Text(source_label, fontSize = 9.sp, color = colors.title_highlight, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                }
            }
            Text(skill.description, fontSize = 10.sp, color = colors.card_text_subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (can_delete) {
            Surface(modifier = Modifier.size(28.dp), shape = CircleShape, color = colors.danger_bg.copy(alpha = 0.3f), onClick = on_delete) {
                Box(contentAlignment = Alignment.Center) {
                    ai_icon("Delete", colors.danger, 14.dp, contentDescription = "删除")
                }
            }
        }
    }
}

/** 创建技能对话框 */
@Composable
private fun ai_skill_create_dialog(
    colors: app_colors,
    on_dismiss: () -> Unit,
    on_create: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = on_dismiss,
        containerColor = colors.dialog_bg,
        title = { Text("创建技能", color = colors.dialog_text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("名称（英文）") }, singleLine = true, colors = field_colors(colors))
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("描述（何时触发）") }, singleLine = true, colors = field_colors(colors))
                OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("指令正文") }, minLines = 4, maxLines = 8, colors = field_colors(colors))
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank() && content.isNotBlank()) on_create(name.trim(), desc.trim(), content) }) {
                Text("创建", color = colors.title_highlight)
            }
        },
        dismissButton = { TextButton(onClick = on_dismiss) { Text("取消", color = colors.subtitle) } }
    )
}
