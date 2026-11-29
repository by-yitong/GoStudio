package com.gostudio.ai.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.ai.ai_assistant_runtime
import com.gostudio.ai.ai_settings_state
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_colors
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.components.page_motion

/**
 * AI 设置主页：菜单式 4 入口（模型配置 / AI 行为 / MCP 配置 / Skill 配置）。
 * 点进入各自子页。子页用 AnimatedVisibility 滑入覆盖。
 */
@Composable
fun ai_settings_view(
    scope: UiScope,
    services: PluginContext,
    runtime: ai_assistant_runtime
) {
    val colors = app_theme_provider.colors
    var sub_page by remember { mutableStateOf<String?>(null) }
    var settings by remember { mutableStateOf(runtime.settings.cached_ai_settings()) }
    val project: ProjectHandle? = scope.project ?: services.workspace.currentProject

    // 系统返回键：子页打开时先回 AI 主页，而不是退出整个设置路由
    BackHandler(enabled = sub_page != null) { sub_page = null }

    LaunchedEffect(sub_page) {
        scope.setTitle(
            when (sub_page) {
                "model" -> "模型配置"
                "behavior" -> "AI 行为"
                "mcp" -> "MCP 配置"
                "skill" -> "Skill 配置"
                else -> "AI 助手设置"
            }
        )
    }

    fun commit(next: ai_settings_state) {
        settings = next
        if (!runtime.settings.save_ai_settings(next)) services.ui.toast("保存失败")
    }

    Box(modifier = Modifier.fillMaxSize().imePadding().background(colors.editor_bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                ai_navigation_card(
                    icon_name = "SmartToy",
                    title = "模型配置",
                    description = run {
                        val active = settings.instances.firstOrNull { it.id == settings.active_instance_id }
                            ?: settings.instances.firstOrNull()
                        val name = active?.label?.ifBlank { active.provider.display_name } ?: settings.provider.display_name
                        "$name · ${settings.model}"
                    },
                    colors = colors,
                    is_top = true,
                    is_bottom = false,
                    trailing = { ai_chevron(colors) },
                    on_click = { sub_page = "model" }
                )
                ai_group_divider()
                ai_navigation_card(
                    icon_name = "Psychology",
                    title = "AI 行为",
                    description = "思考深度、提示词、语气、思考过程",
                    colors = colors,
                    is_top = false,
                    is_bottom = false,
                    trailing = { ai_chevron(colors) },
                    on_click = { sub_page = "behavior" }
                )
                ai_group_divider()
                ai_navigation_card(
                    icon_name = "Hub",
                    title = "MCP 配置",
                    description = "外部工具服务器",
                    colors = colors,
                    is_top = false,
                    is_bottom = false,
                    trailing = { ai_chevron(colors) },
                    on_click = { sub_page = "mcp" }
                )
                ai_group_divider()
                ai_navigation_card(
                    icon_name = "AutoAwesome",
                    title = "Skill 配置",
                    description = "技能管理与创建",
                    colors = colors,
                    is_top = false,
                    is_bottom = true,
                    trailing = { ai_chevron(colors) },
                    on_click = { sub_page = "skill" }
                )
            }

            Spacer(modifier = Modifier.height(40.dp))
        }

        // 子页覆盖层
        sub_page?.let { page ->
            AnimatedVisibility(
                visible = true,
                enter = page_motion.push_enter(),
                exit = page_motion.pop_exit()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.editor_bg)
                ) {
                    when (page) {
                        "model" -> ai_model_settings_screen(
                            scope = scope,
                            services = services,
                            initial = settings,
                            on_back = { sub_page = null },
                            on_change = { new_settings ->
                                settings = new_settings
                                // 模型配置是“变更即存”：只持久化，不退出设置页。
                                if (!runtime.settings.save_ai_settings(new_settings)) services.ui.toast("保存失败")
                            }
                        )
                        "behavior" -> ai_behavior_settings_screen(
                            scope = scope,
                            initial = settings,
                            on_back = { sub_page = null },
                            on_save = { new_settings ->
                                commit(new_settings)
                                sub_page = null
                            }
                        )
                        "mcp" -> ai_mcp_settings_screen(
                            scope = scope,
                            services = services,
                            runtime = runtime,
                            project = project,
                            on_back = { sub_page = null }
                        )
                        "skill" -> ai_skill_settings_screen(
                            scope = scope,
                            services = services,
                            runtime = runtime,
                            project = project,
                            on_back = { sub_page = null }
                        )
                    }
                }
            }
        }
    }
}

/** 菜单卡片的尾部箭头 */
@Composable
internal fun ai_chevron(colors: app_colors) {
    ai_icon("KeyboardArrowRight", colors.card_chevron, 18.dp, contentDescription = "进入")
}

@Composable
internal fun ai_mode_tab(label: String, active: Boolean, colors: app_colors, on_click: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) colors.title_highlight else colors.card_bg,
        onClick = on_click
    ) {
        Text(label, fontSize = 12.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = if (active) colors.dialog_clone_text else colors.subtitle,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
    }
}

@Composable
internal fun ai_empty_hint(colors: app_colors, text: String) {
    Box(modifier = Modifier.fillMaxWidth().background(colors.card_bg).padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 12.sp, color = colors.subtitle)
    }
}

@Composable
internal fun ai_add_button(
    colors: app_colors,
    label: String = "添加",
    icon_name: String = "Add",
    on_click: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = colors.title_highlight.copy(alpha = 0.12f),
        onClick = on_click
    ) {
        Row(modifier = Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            ai_icon(icon_name, colors.title_highlight, 16.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text(label, color = colors.title_highlight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun ai_group_title(colors: app_colors, title: String) {
    Text(
        text = title,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = colors.title_highlight,
        modifier = Modifier.padding(start = 22.dp, bottom = 10.dp)
    )
}

@Composable
internal fun ai_group_divider() {
    Spacer(modifier = Modifier.height(1.dp))
}

/** 图标圆角徽章 */
@Composable
internal fun ai_icon_chip(icon_name: String, colors: app_colors) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card_icon_bg.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) {
        ai_icon(icon_name, colors.card_icon_bg, 16.dp)
    }
}

/** 带图标 + 标题 + 副标题 + 尾部控件的导航卡片 */
@Composable
internal fun ai_navigation_card(
    icon_name: String,
    title: String,
    description: String,
    colors: app_colors,
    is_top: Boolean,
    is_bottom: Boolean,
    trailing: @Composable () -> Unit,
    on_click: () -> Unit
) {
    val interaction_source = remember { MutableInteractionSource() }
    val is_pressed by interaction_source.collectIsPressedAsState()
    val background_color = if (is_pressed) colors.card_pressed else colors.card_bg

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background_color)
            .clickable(
                interactionSource = interaction_source,
                indication = null,
                onClick = on_click
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ai_icon_chip(icon_name, colors)
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.card_text_title
            )
            Text(
                text = description,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Light,
                color = colors.card_text_subtitle
            )
        }
        trailing()
    }
}

/** 带图标 + 标题 + 输入框的卡片（用于 base_url / model / key） */
@Composable
internal fun ai_input_card(
    icon_name: String,
    title: String,
    colors: app_colors,
    is_top: Boolean,
    is_bottom: Boolean,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.card_bg)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ai_icon_chip(icon_name, colors)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.card_text_title
            )
        }
        content()
    }
}

/** 带图标 + 标题 + 副标题 + 开关的卡片 */
@Composable
internal fun ai_switch_card(
    icon_name: String,
    title: String,
    description: String,
    checked: Boolean,
    colors: app_colors,
    is_top: Boolean,
    is_bottom: Boolean,
    on_checked_change: (Boolean) -> Unit
) {
    val interaction_source = remember { MutableInteractionSource() }
    val is_pressed by interaction_source.collectIsPressedAsState()
    val background_color = if (is_pressed) colors.card_pressed else colors.card_bg

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background_color)
            .clickable(
                interactionSource = interaction_source,
                indication = null
            ) { on_checked_change(!checked) }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ai_icon_chip(icon_name, colors)
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.card_text_title
            )
            Text(
                text = description,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Light,
                color = colors.card_text_subtitle
            )
        }
        ai_small_switch(checked = checked, colors = colors)
    }
}

/** 小开关 */
@Composable
internal fun ai_small_switch(checked: Boolean, colors: app_colors) {
    Box(
        modifier = Modifier
            .size(width = 34.dp, height = 20.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (checked) colors.card_icon_bg.copy(alpha = 0.36f)
                else colors.card_text_subtitle.copy(alpha = 0.18f)
            )
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .size(14.dp)
                .clip(CircleShape)
                .background(if (checked) colors.card_icon_bg else colors.card_text_subtitle)
        )
    }
}

/** 单选卡片（用于思考深度/语气选择） */
@Composable
internal fun ai_radio_card(
    icon_name: String,
    title: String,
    description: String,
    selected: Boolean,
    colors: app_colors,
    is_top: Boolean,
    is_bottom: Boolean,
    on_select: () -> Unit
) {
    val interaction_source = remember { MutableInteractionSource() }
    val is_pressed by interaction_source.collectIsPressedAsState()
    val background_color = if (is_pressed) colors.card_pressed else colors.card_bg

    Row(
        modifier = Modifier.fillMaxWidth().background(background_color)
            .clickable(interactionSource = interaction_source, indication = null, onClick = on_select)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ai_icon_chip(icon_name, colors)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.card_text_title)
            Text(description, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Light, color = colors.card_text_subtitle)
        }
        if (selected) {
            ai_icon("Check", colors.title_highlight, 18.dp, contentDescription = "已选中")
        }
    }
}

@Composable
internal fun ai_hint_text(colors: app_colors, text: String, success: Boolean = false) {
    Text(
        text = text,
        fontSize = 10.sp,
        color = if (success) colors.success else colors.subtitle,
        modifier = Modifier.padding(start = 22.dp, top = 8.dp, end = 22.dp)
    )
}

@Composable
internal fun ai_save_button(colors: app_colors, label: String = "保存设置", on_click: () -> Unit) {
    val interaction_source = remember { MutableInteractionSource() }
    val is_pressed by interaction_source.collectIsPressedAsState()
    val background_color = if (is_pressed) colors.title_highlight.copy(alpha = 0.85f) else colors.title_highlight

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(background_color)
            .clickable(
                interactionSource = interaction_source,
                indication = null,
                onClick = on_click
            )
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ai_icon("Security", colors.dialog_clone_text, 18.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            color = colors.dialog_clone_text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/** 密钥/URL/模型 ID 里不存在合法空白，输入（含粘贴）时把空格、换行、制表符直接滤掉 */
internal fun strip_whitespace(s: String): String = s.filterNot { it.isWhitespace() }

@Composable
internal fun field_colors(colors: app_colors) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = colors.input_text,
    unfocusedTextColor = colors.input_text,
    focusedBorderColor = Color.Transparent,
    unfocusedBorderColor = Color.Transparent,
    cursorColor = colors.title_highlight,
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent
)
