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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.ai.ai_client
import com.gostudio.ai.ai_provider
import com.gostudio.ai.ai_settings_state
import com.gostudio.ai.model_capabilities
import com.gostudio.ai.provider_instance
import com.gostudio.ai.with_active_instance
import com.gostudio.ai.with_instance
import com.gostudio.ai.without_instance
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_colors
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.components.page_motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 模型配置子页：按类型分组的实例列表 + Agent 能力全局开关；实例详情与三步添加向导为滑入覆盖层。 */
@Composable
internal fun ai_model_settings_screen(
    scope: UiScope,
    services: PluginContext,
    initial: ai_settings_state,
    on_back: () -> Unit,
    on_change: (ai_settings_state) -> Unit
) {
    val colors = app_theme_provider.colors
    var settings by remember { mutableStateOf(initial) }
    // 覆盖层：实例详情页 / 三步添加向导
    var detail_id by remember { mutableStateOf<String?>(null) }
    var add_open by remember { mutableStateOf(false) }
    var pending_delete by remember { mutableStateOf<provider_instance?>(null) }

    // 系统返回键：详情覆盖层打开时先关详情（向导覆盖层在 ai_add_provider_flow 内部自己处理逐步返回）
    BackHandler(enabled = detail_id != null && !add_open) { detail_id = null }

    LaunchedEffect(detail_id, add_open) {
        if (add_open) return@LaunchedEffect
        scope.setTitle(
            when (val id = detail_id) {
                null -> "模型配置"
                else -> settings.instances.firstOrNull { it.id == id }?.label?.ifBlank { "提供商" } ?: "模型配置"
            }
        )
    }

    // 变更即存（与 OpenMinis 一致：每次改动直接落盘，无底部保存条）
    fun commit(next: ai_settings_state) {
        settings = next
        on_change(next)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                ai_add_button(colors = colors, label = "添加提供商") { add_open = true }
            }

            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
            ) {
            if (settings.instances.isEmpty()) {
                // 空态（对应 OpenMinis "No providers configured"）
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ai_icon("Key", colors.subtitle.copy(alpha = 0.35f), 34.dp)
                    Text("未配置提供商", fontSize = 13.sp, color = colors.subtitle)
                    Text("添加一个提供商开始使用", fontSize = 11.sp, color = colors.subtitle.copy(alpha = 0.7f))
                }
            } else {
                // 按提供商类型分组（对应 OpenMinis 按 ProviderType 分 Section）
                ai_provider.entries.forEach { p ->
                    val of_type = settings.instances.filter { it.provider == p }
                    if (of_type.isEmpty()) return@forEach
                    ai_group_title(colors = colors, title = p.display_name)
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
                    ) {
                        of_type.forEachIndexed { index, inst ->
                            if (index > 0) ai_group_divider()
                            ai_provider_instance_row(
                                instance = inst,
                                is_active = inst.id == settings.active_instance_id,
                                colors = colors,
                                on_open = { detail_id = inst.id },
                                on_set_active = { commit(settings.with_active_instance(inst.id)) }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Agent 能力（全局开关）
            ai_group_title(colors = colors, title = "Agent 能力")
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
            ) {
                ai_switch_card(icon_name = "AutoAwesome", title = "工具调用", description = "让 AI 能读写文件、执行命令", checked = settings.enable_tools, colors = colors, is_top = true, is_bottom = false) { commit(settings.copy(enable_tools = it)) }
                ai_group_divider()
                ai_switch_card(icon_name = "Terminal", title = "执行命令", description = "允许 bash / go build 等命令", checked = settings.enable_bash, colors = colors, is_top = false, is_bottom = false) { commit(settings.copy(enable_bash = it)) }
                ai_group_divider()
                ai_switch_card(icon_name = "Edit", title = "修改文件", description = "允许写入 / 修改项目文件", checked = settings.enable_write, colors = colors, is_top = false, is_bottom = true) { commit(settings.copy(enable_write = it)) }
            }

            Spacer(modifier = Modifier.height(96.dp))
            }
        }

        // 实例详情覆盖层
        detail_id?.let { id ->
            settings.instances.firstOrNull { it.id == id }?.let { inst ->
                AnimatedVisibility(
                    visible = true,
                    enter = page_motion.push_enter(),
                    exit = page_motion.pop_exit()
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(colors.editor_bg)) {
                        ai_provider_detail_screen(
                            scope = scope,
                            services = services,
                            instance = inst,
                            is_active = inst.id == settings.active_instance_id,
                            on_back = { detail_id = null },
                            on_set_active = { commit(settings.with_active_instance(id)) },
                            on_update = { updated -> commit(settings.with_instance(updated)) },
                            on_delete = { pending_delete = inst }
                        )
                    }
                }
            }
        }

        // 三步添加向导覆盖层
        AnimatedVisibility(
            visible = add_open,
            enter = page_motion.push_enter(),
            exit = page_motion.pop_exit()
        ) {
            Box(modifier = Modifier.fillMaxSize().background(colors.editor_bg)) {
                ai_add_provider_flow(
                    scope = scope,
                    services = services,
                    colors = colors,
                    existing = settings.instances,
                    on_close = { add_open = false },
                    on_created = { inst ->
                        commit(settings.with_instance(inst))
                        add_open = false
                        detail_id = inst.id
                    }
                )
            }
        }
    }

    // 删除确认
    pending_delete?.let { inst ->
        AlertDialog(
            onDismissRequest = { pending_delete = null },
            containerColor = colors.dialog_bg,
            title = { Text("删除提供商", color = colors.dialog_text) },
            text = { Text("确定删除「${inst.label.ifBlank { inst.provider.display_name }}」？密钥与模型列表将一并清除。", fontSize = 13.sp, color = colors.subtitle) },
            confirmButton = {
                TextButton(onClick = {
                    commit(settings.without_instance(inst.id))
                    pending_delete = null
                    detail_id = null
                }) { Text("删除", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { pending_delete = null }) { Text("取消", color = colors.subtitle) } }
        )
    }
}

/** 实例列表行（对应 OpenMinis InstanceRow：状态点 + 名称 + 凭证摘要 + 模型数 + 停用徽标） */
@Composable
private fun ai_provider_instance_row(
    instance: provider_instance,
    is_active: Boolean,
    colors: app_colors,
    on_open: () -> Unit,
    on_set_active: () -> Unit
) {
    val interaction_source = remember { MutableInteractionSource() }
    val is_pressed by interaction_source.collectIsPressedAsState()
    val background_color = if (is_pressed) colors.card_pressed else colors.card_bg

    Row(
        modifier = Modifier.fillMaxWidth().background(background_color)
            .clickable(interactionSource = interaction_source, indication = null, onClick = on_open)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 状态点：绿 = 已配置且启用
        Box(
            modifier = Modifier.size(8.dp).clip(CircleShape).background(
                if (instance.is_ready) colors.success else colors.card_text_subtitle.copy(alpha = 0.4f)
            )
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                instance.label.ifBlank { instance.provider.display_name },
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                color = if (instance.enabled) colors.card_text_title else colors.card_text_subtitle,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("API Key", fontSize = 10.sp, color = colors.card_text_subtitle)
                Text("·", fontSize = 10.sp, color = colors.card_text_subtitle.copy(alpha = 0.6f))
                Text(instance.masked_key(), fontSize = 10.sp, color = colors.card_text_subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("${instance.selectable_models().size} 个模型", fontSize = 10.sp, color = colors.card_text_subtitle.copy(alpha = 0.75f))
        }
        if (is_active) {
            ai_instance_pill(text = "使用中", colors = colors, active = true)
        } else if (instance.is_ready) {
            Box(
                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                    .background(colors.title_highlight.copy(alpha = 0.14f))
                    .clickable(onClick = on_set_active)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("使用", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = colors.title_highlight)
            }
        }
        if (!instance.enabled) {
            ai_instance_pill(text = "已停用", colors = colors, active = false)
        }
        ai_icon("KeyboardArrowRight", colors.card_chevron, 18.dp, contentDescription = "配置")
    }
}

/** 小徽标（使用中 / 已停用） */
@Composable
private fun ai_instance_pill(text: String, colors: app_colors, active: Boolean) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(999.dp))
            .background(
                if (active) colors.success.copy(alpha = 0.16f)
                else colors.card_text_subtitle.copy(alpha = 0.14f)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = if (active) colors.success else colors.card_text_subtitle)
    }
}

/** 实例详情页（对应 OpenMinis ProviderInstanceDetailView 的分区顺序：标签/凭证/接口/状态/模型/删除） */
@Composable
private fun ai_provider_detail_screen(
    scope: UiScope,
    services: PluginContext,
    instance: provider_instance,
    is_active: Boolean,
    on_back: () -> Unit,
    on_set_active: () -> Unit,
    on_update: (provider_instance) -> Unit,
    on_delete: () -> Unit
) {
    val colors = app_theme_provider.colors
    val coroutine = rememberCoroutineScope()
    LaunchedEffect(instance.label) {
        scope.setTitle(instance.label.ifBlank { "提供商" })
    }
    var key_visible by remember { mutableStateOf(false) }
    var model_menu_open by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    // 连接测试结果：(成功?, 回复或错误信息, 耗时ms)
    var test_result by remember { mutableStateOf<Triple<Boolean, String, Long>?>(null) }
    var add_model_open by remember { mutableStateOf(false) }
    var add_model_input by remember { mutableStateOf("") }
    // 正在编辑能力的模型 id（null=关闭弹窗）
    var caps_edit_model by remember { mutableStateOf<String?>(null) }

    // ===== 获取模型列表 → 勾选导入弹窗 =====
    var import_open by remember { mutableStateOf(false) }
    var import_fetching by remember { mutableStateOf(false) }
    var import_error by remember { mutableStateOf<String?>(null) }
    var fetched_models by remember { mutableStateOf<List<String>>(emptyList()) }
    var fetch_job by remember { mutableStateOf<Job?>(null) }

    // ===== 已配置模型的批量测试弹窗 =====
    var test_sheet_open by remember { mutableStateOf(false) }

    fun update(transform: (provider_instance) -> provider_instance) = on_update(transform(instance))

    fun temp_settings() = ai_settings_state(
        provider = instance.provider,
        base_url = instance.base_url,
        model = instance.model,
        api_key = instance.api_key
    )

    /** 测任意模型：只换 model 字段，其余连接信息取自本实例 */
    fun settings_for_model(m: String) = temp_settings().copy(model = m)

    /** 拉取 /models 端点；结果交给导入弹窗勾选，不再直接整体覆盖模型列表 */
    fun fetch_model_list() {
        if (instance.api_key.isBlank()) {
            services.ui.toast("请先填写 API Key")
            return
        }
        if (instance.base_url.isBlank()) {
            services.ui.toast("请先填写 Base URL")
            return
        }
        import_fetching = true
        import_error = null
        fetch_job?.cancel()
        fetch_job = coroutine.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ai_client(temp_settings()).fetch_models() }
            }
            import_fetching = false
            result.onSuccess { models ->
                if (models.isEmpty()) {
                    import_error = "端点返回了空列表，可点「手动填入」添加模型 ID"
                } else {
                    fetched_models = models
                }
            }.onFailure { e ->
                import_error = "获取失败: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun open_import_sheet() {
        import_open = true
        fetch_model_list()
    }

    fun open_test_sheet() {
        if (instance.base_url.isBlank() || instance.api_key.isBlank()) {
            services.ui.toast("请先填写 Base URL 与 API Key")
            return
        }
        if (instance.selectable_models().isEmpty()) {
            services.ui.toast("暂无模型可测试")
            return
        }
        test_sheet_open = true
    }

    fun run_test() {
        if (!instance.is_ready) {
            services.ui.toast("请先填写 Base URL / 模型 / API Key")
            return
        }
        testing = true
        test_result = null
        coroutine.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ai_client(temp_settings()).quick_test() }
            }
            testing = false
            result.onSuccess { (reply, ms) ->
                test_result = Triple(true, reply.ifBlank { "(空回复)" }, ms)
            }.onFailure { e ->
                test_result = Triple(false, e.message ?: e.javaClass.simpleName, 0L)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            if (!is_active) {
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                    ai_save_button(colors = colors, label = "设为当前使用") { on_set_active() }
                }
                Spacer(modifier = Modifier.height(18.dp))
            }

            // ===== 标签 =====
            ai_group_title(colors = colors, title = "标签")
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
            ) {
                ai_input_card(icon_name = "Label", title = "实例名称", colors = colors, is_top = true, is_bottom = true) {
                    OutlinedTextField(
                        value = instance.label,
                        onValueChange = { text -> update { it.copy(label = text) } },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(instance.provider.display_name, color = colors.input_hint, fontSize = 13.sp) },
                        singleLine = true, shape = RoundedCornerShape(0.dp), colors = field_colors(colors)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ===== 凭证 =====
            ai_group_title(colors = colors, title = "凭证")
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
            ) {
                ai_input_card(icon_name = "Key", title = "API Key", colors = colors, is_top = true, is_bottom = true) {
                    OutlinedTextField(
                        value = instance.api_key,
                        onValueChange = { text -> update { it.copy(api_key = strip_whitespace(text)) } },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("sk-...", color = colors.input_hint, fontSize = 13.sp) },
                        singleLine = true,
                        visualTransformation = if (key_visible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Box(modifier = Modifier.size(28.dp).clip(CircleShape).clickable { key_visible = !key_visible }, contentAlignment = Alignment.Center) {
                                ai_icon(if (key_visible) "VisibilityOff" else "Visibility", colors.subtitle, 16.dp, contentDescription = if (key_visible) "隐藏" else "显示")
                            }
                        },
                        shape = RoundedCornerShape(0.dp), colors = field_colors(colors)
                    )
                }
            }
            ai_hint_text(colors = colors, text = "密钥已加密存储在设备本地，不会离开设备", success = true)

            Spacer(modifier = Modifier.height(14.dp))

            // ===== 接口 =====
            ai_group_title(colors = colors, title = "接口")
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
            ) {
                ai_input_card(icon_name = "Cloud", title = "Base URL", colors = colors, is_top = true, is_bottom = false) {
                    OutlinedTextField(
                        value = instance.base_url,
                        onValueChange = { text -> update { it.copy(base_url = strip_whitespace(text)) } },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(instance.provider.base_url.ifBlank { "https://api.example.com/v1" }, color = colors.input_hint, fontSize = 13.sp) },
                        singleLine = true, shape = RoundedCornerShape(0.dp), colors = field_colors(colors)
                    )
                }
                ai_group_divider()
                ai_input_card(icon_name = "ModelTraining", title = "默认模型", colors = colors, is_top = false, is_bottom = true) {
                    OutlinedTextField(
                        value = instance.model,
                        onValueChange = { text -> update { it.copy(model = strip_whitespace(text)) } },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(instance.provider.default_model.ifBlank { "如 glm-4.6、deepseek-chat" }, color = colors.input_hint, fontSize = 13.sp) },
                        singleLine = true, shape = RoundedCornerShape(0.dp),
                        trailingIcon = {
                            if (instance.provider.supports_model_list || instance.models.isNotEmpty()) {
                                Box {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        ai_icon("ArrowDropDown", colors.subtitle, 22.dp, contentDescription = "选择模型",
                                            modifier = Modifier.clip(CircleShape).clickable { model_menu_open = true })
                                        if (instance.provider.supports_model_list) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            if (import_fetching) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.title_highlight)
                                            } else {
                                                ai_icon("CloudDownload", colors.title_highlight, 18.dp, contentDescription = "获取模型列表",
                                                    modifier = Modifier.clip(CircleShape).clickable { open_import_sheet() })
                                            }
                                        }
                                    }
                                    val candidates = instance.selectable_models()
                                    DropdownMenu(expanded = model_menu_open, onDismissRequest = { model_menu_open = false }) {
                                        if (candidates.isEmpty()) {
                                            DropdownMenuItem(text = { Text("无候选，点右侧图标获取模型列表", color = colors.subtitle) }, onClick = { model_menu_open = false })
                                        } else {
                                            candidates.forEach { m ->
                                                DropdownMenuItem(text = { Text(m, color = colors.dialog_text) }, onClick = {
                                                    update { it.copy(model = m) }
                                                    model_menu_open = false
                                                })
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        colors = field_colors(colors)
                    )
                }
            }
            ai_hint_text(colors = colors, text = if (instance.provider == ai_provider.ANTHROPIC) "Anthropic Messages API 格式（/messages）。" else "OpenAI 兼容格式（/chat/completions）。")

            Spacer(modifier = Modifier.height(14.dp))

            // ===== 状态 =====
            ai_group_title(colors = colors, title = "状态")
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
            ) {
                ai_switch_card(icon_name = "Visibility", title = "启用", description = "停用后不出现在会话选择器中", checked = instance.enabled, colors = colors, is_top = true, is_bottom = true) { checked -> update { it.copy(enabled = checked) } }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ===== 模型列表（行点击=设为默认；眼睛=隐藏/恢复——隐藏的行置灰保留，可随时点回；✕=移除）=====
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 18.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "模型",
                    fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.title_highlight,
                    modifier = Modifier.weight(1f)
                )
                val hidden_count = instance.hidden_models.count { it in instance.all_models() }
                Text(
                    if (hidden_count > 0) "${instance.selectable_models().size} 个 · 隐藏 $hidden_count" else "${instance.selectable_models().size} 个",
                    fontSize = 10.sp, color = colors.subtitle
                )
                Spacer(modifier = Modifier.width(8.dp))
                if (instance.provider.supports_model_list) {
                    // 获取模型列表：拉取 /models 后弹底部弹窗勾选导入，不直接覆盖已有列表
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(999.dp))
                            .background(colors.title_highlight.copy(alpha = 0.14f))
                            .clickable { open_import_sheet() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (import_fetching) {
                            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp, color = colors.title_highlight)
                        } else {
                            ai_icon("CloudDownload", colors.title_highlight, 13.dp)
                        }
                        Text("获取模型列表", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = colors.title_highlight)
                    }
                }
            }
            val all_models = instance.all_models()
            if (all_models.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp)).background(colors.card_bg)
                ) {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                        Text("暂无模型，点「获取模型列表」或「手动填入」", fontSize = 11.sp, color = colors.subtitle)
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
                ) {
                    all_models.forEachIndexed { index, m ->
                        if (index > 0) ai_group_divider()
                        val hidden = m in instance.hidden_models
                        val row_interaction = remember { MutableInteractionSource() }
                        val row_pressed by row_interaction.collectIsPressedAsState()
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .background(if (row_pressed) colors.card_pressed else colors.card_bg)
                                .clickable(interactionSource = row_interaction, indication = null) {
                                    // 隐藏的模型点行即恢复，避免「隐藏后行消失找不到恢复入口」
                                    if (hidden) update { it.copy(hidden_models = it.hidden_models - m) }
                                    else update { it.copy(model = m) }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(
                                        m,
                                        fontSize = 12.sp,
                                        fontWeight = if (m == instance.model) FontWeight.SemiBold else FontWeight.Normal,
                                        color = when {
                                            hidden -> colors.card_text_subtitle.copy(alpha = 0.55f)
                                            m == instance.model -> colors.title_highlight
                                            else -> colors.card_text_title
                                        },
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    if (hidden) ai_instance_pill(text = "已隐藏", colors = colors, active = false)
                                }
                                if (m == instance.model) {
                                    Text("默认模型", fontSize = 9.sp, color = colors.title_highlight.copy(alpha = 0.8f))
                                }
                                // 能力徽标：上下文长度 / 图片 / 视频（已标注时显示）
                                instance.model_caps[m]?.takeIf { !it.is_empty }?.let { caps ->
                                    Spacer(modifier = Modifier.height(3.dp))
                                    ai_caps_badges(caps, colors)
                                }
                            }
                            // 能力标注：上下文长度 / 多模态输入
                            Box(
                                modifier = Modifier.size(26.dp).clip(CircleShape).clickable { caps_edit_model = m },
                                contentAlignment = Alignment.Center
                            ) {
                                ai_icon(
                                    "Tune",
                                    if (instance.model_caps[m]?.is_empty == false) colors.title_highlight else colors.subtitle,
                                    15.dp, contentDescription = "模型能力"
                                )
                            }
                            // 隐藏/恢复：隐藏的行仍保留在列表中（置灰），点眼睛即恢复
                            Box(
                                modifier = Modifier.size(26.dp).clip(CircleShape).clickable {
                                    update { it.copy(hidden_models = if (hidden) it.hidden_models - m else it.hidden_models + m) }
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                ai_icon(
                                    if (hidden) "VisibilityOff" else "Visibility",
                                    if (hidden) colors.title_highlight else colors.subtitle,
                                    15.dp, contentDescription = if (hidden) "恢复" else "隐藏"
                                )
                            }
                            // 移除：拉取的从缓存删除；纯预置的转为隐藏
                            Box(
                                modifier = Modifier.size(26.dp).clip(CircleShape).clickable {
                                    update {
                                        if (m in it.models) it.copy(models = it.models - m)
                                        else it.copy(hidden_models = it.hidden_models + m)
                                    }
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                ai_icon("Close", colors.danger.copy(alpha = 0.8f), 15.dp, contentDescription = "移除")
                            }
                        }
                    }
                }
            }
            ai_hint_text(colors = colors, text = "眼睛=隐藏/恢复（隐藏仅从候选中排除，行保留可恢复）；调节图标=标注上下文与多模态能力")
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    ai_add_button(colors = colors, label = "手动填入") { add_model_open = true }
                }
                Box(modifier = Modifier.weight(1f)) {
                    ai_add_button(colors = colors, icon_name = "Bolt", label = "测试模型") { open_test_sheet() }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ===== 连接测试（对应 OpenMinis Quick Test）=====
            ai_group_title(colors = colors, title = "连接测试")
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp)).background(colors.card_bg).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("发送一条最小对话请求，验证该模型与密钥真实可用", fontSize = 10.sp, color = colors.card_text_subtitle)
                if (testing) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.title_highlight)
                        Text("测试中…", fontSize = 12.sp, color = colors.subtitle)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(colors.title_highlight.copy(alpha = 0.14f))
                            .clickable { run_test() }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ai_icon("Bolt", colors.title_highlight, 15.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("测试连接", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.title_highlight)
                    }
                }
                test_result?.let { (ok, message, ms) ->
                    if (ok) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ai_icon("Check", colors.success, 14.dp)
                            Text("「$message」 · ${ms}ms", fontSize = 12.sp, color = colors.success, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Text(message, fontSize = 11.sp, color = colors.danger, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // ===== 删除提供商 =====
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp)).background(colors.danger.copy(alpha = 0.10f))) {
                Text(
                    "删除提供商",
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.danger,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = on_delete).padding(vertical = 13.dp),
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(96.dp))
        }
    }

    // 添加自定义模型
    if (add_model_open) {
        AlertDialog(
            onDismissRequest = { add_model_open = false },
            containerColor = colors.dialog_bg,
            title = { Text("添加自定义模型", color = colors.dialog_text) },
            text = {
                OutlinedTextField(
                    value = add_model_input,
                    onValueChange = { add_model_input = strip_whitespace(it) },
                    label = { Text("模型 ID") },
                    singleLine = true,
                    colors = field_colors(colors)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val m = add_model_input.trim()
                    if (m.isNotBlank()) {
                        update { it.copy(models = (it.models + m).distinct(), hidden_models = it.hidden_models - m) }
                    }
                    add_model_input = ""
                    add_model_open = false
                }) { Text("添加", color = colors.title_highlight) }
            },
            dismissButton = {
                TextButton(onClick = {
                    add_model_input = ""
                    add_model_open = false
                }) { Text("取消", color = colors.subtitle) }
            }
        )
    }

    // 模型能力编辑（上下文长度 / 多模态输入）
    caps_edit_model?.let { m ->
        ai_model_caps_dialog(
            colors = colors,
            model_name = m,
            initial = instance.model_caps[m] ?: model_capabilities(),
            on_save = { caps ->
                update {
                    it.copy(model_caps = if (caps.is_empty) it.model_caps - m else it.model_caps + (m to caps))
                }
                caps_edit_model = null
            },
            on_dismiss = { caps_edit_model = null }
        )
    }

    // 已配置模型的批量测试弹窗（逐个/勾选批量，行内展示成败与耗时）
    if (test_sheet_open) {
        ai_model_test_sheet(
            colors = colors,
            import_mode = false,
            models = instance.selectable_models(),
            default_model = instance.model,
            already_imported = emptySet(),
            preselected = emptySet(),
            fetching = false,
            fetch_error = null,
            settings_for = { m -> settings_for_model(m) },
            on_dismiss = { test_sheet_open = false }
        )
    }

    // 获取模型列表 → 勾选导入弹窗（支持全选、批量测试、仅导入成功项）
    if (import_open) {
        ai_model_test_sheet(
            colors = colors,
            import_mode = true,
            models = fetched_models,
            default_model = instance.model,
            already_imported = instance.all_models().toSet(),
            preselected = fetched_models.filter { it !in instance.all_models() }.toSet(),
            fetching = import_fetching,
            fetch_error = import_error,
            settings_for = { m -> settings_for_model(m) },
            on_retry_fetch = { fetch_model_list() },
            on_import = { picked ->
                update { it.copy(models = (it.models + picked).distinct(), hidden_models = it.hidden_models - picked.toSet()) }
                import_open = false
                services.ui.toast("已导入 ${picked.size} 个模型")
            },
            on_dismiss = {
                import_open = false
                fetch_job?.cancel()
                import_fetching = false
            }
        )
    }

    // 离开详情页时取消未完成的 /models 请求
    DisposableEffect(Unit) {
        onDispose { fetch_job?.cancel() }
    }
}

// ==================== 模型测试 / 导入底部弹窗 ====================

/** 单个模型的测试结果：成功带耗时 ms，失败带错误摘要 */
private data class model_test_outcome(val ok: Boolean, val ms: Long = 0L, val error: String = "")

/**
 * 模型测试 / 导入共用底部弹窗：
 * - 测试模式（import_mode=false）：列出实例已配置的模型，行右侧闪电单独测试，
 *   左侧勾选 + 全选后批量逐个测试，行内展示 ✓耗时 / ✗原因，标题下汇总成功/失败数。
 * - 导入模式（import_mode=true）：展示 /models 拉取结果，勾选导入（默认勾上新模型）、
 *   全部导入，同样支持批量测试，测试后可「仅导入成功项」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ai_model_test_sheet(
    colors: app_colors,
    import_mode: Boolean,
    models: List<String>,
    default_model: String,
    already_imported: Set<String>,
    preselected: Set<String>,
    fetching: Boolean,
    fetch_error: String?,
    settings_for: (String) -> ai_settings_state,
    on_retry_fetch: (() -> Unit)? = null,
    on_import: ((List<String>) -> Unit)? = null,
    on_dismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    // 勾选集合（导入模式默认勾上尚未导入的新模型）
    val selected = remember(models, preselected) {
        mutableStateListOf<String>().apply { addAll(models.filter { it in preselected }) }
    }
    // 模型 id -> 测试结果
    val results = remember(models) { mutableStateMapOf<String, model_test_outcome>() }
    var running_model by remember { mutableStateOf<String?>(null) }
    // 批量测试进度 (已完成, 总数)；null = 未在批量测试
    var batch_progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var batch_job by remember { mutableStateOf<Job?>(null) }
    var query by remember { mutableStateOf("") }

    val ok_count = results.values.count { it.ok }
    val fail_count = results.values.count { !it.ok }
    val batch_running = batch_progress != null || running_model != null

    suspend fun run_model_test(m: String): model_test_outcome = withContext(Dispatchers.IO) {
        runCatching { ai_client(settings_for(m)).quick_test(m) }.fold(
            onSuccess = { (_, ms) -> model_test_outcome(ok = true, ms = ms) },
            onFailure = { e -> model_test_outcome(ok = false, error = e.message ?: e.javaClass.simpleName) }
        )
    }

    fun test_one(m: String) {
        if (batch_running) return
        running_model = m
        scope.launch {
            val outcome = run_model_test(m)
            running_model = null
            results[m] = outcome
        }
    }

    // 批量 = 挨个顺序测试（避免并发触发限流），行上实时出结果
    fun test_batch(list: List<String>) {
        if (batch_running || list.isEmpty()) return
        batch_progress = 0 to list.size
        batch_job = scope.launch {
            list.forEachIndexed { index, m ->
                if (!isActive) return@launch
                running_model = m
                val outcome = run_model_test(m)
                if (!isActive) return@launch
                results[m] = outcome
                batch_progress = (index + 1) to list.size
            }
            running_model = null
            batch_progress = null
        }
    }

    fun stop_batch() {
        batch_job?.cancel()
        batch_job = null
        running_model = null
        batch_progress = null
    }

    // 弹窗关闭即取消未完成的批量测试
    DisposableEffect(Unit) {
        onDispose { batch_job?.cancel() }
    }

    val visible_models = if (query.isBlank()) models else models.filter { it.contains(query, ignoreCase = true) }

    ModalBottomSheet(
        onDismissRequest = { stop_batch(); on_dismiss() },
        containerColor = colors.gradient_start,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (import_mode) "导入模型" else "测试模型",
                    fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.title_large,
                    modifier = Modifier.weight(1f)
                )
                if (import_mode && on_retry_fetch != null && !fetching && fetch_error == null) {
                    TextButton(onClick = on_retry_fetch) {
                        Text("重新获取", fontSize = 12.sp, color = colors.title_highlight)
                    }
                }
            }

            when {
                // 导入模式：正在拉取
                fetching -> Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.title_highlight)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("正在获取模型列表…", fontSize = 12.sp, color = colors.subtitle)
                }
                // 导入模式：拉取失败 / 空列表
                fetch_error != null -> Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ai_icon("Close", colors.danger, 20.dp)
                    Text(fetch_error, fontSize = 12.sp, color = colors.danger, textAlign = TextAlign.Center)
                    if (on_retry_fetch != null) {
                        TextButton(onClick = on_retry_fetch) {
                            Text("重试", fontSize = 13.sp, color = colors.title_highlight)
                        }
                    }
                }
                else -> {
                    // 汇总行：批量进度 / 成败统计
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val progress = batch_progress
                        when {
                            progress != null -> {
                                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp, color = colors.title_highlight)
                                Text("测试中 ${progress.first.coerceAtMost(progress.second)}/${progress.second} · 可随时停止", fontSize = 11.sp, color = colors.subtitle)
                            }
                            running_model != null -> Text("测试中…", fontSize = 11.sp, color = colors.subtitle)
                            results.isEmpty() -> Text(
                                if (import_mode) "共 ${models.size} 个模型，勾选后导入（默认勾上新模型）" else "共 ${models.size} 个模型，勾选后可批量测试",
                                fontSize = 11.sp, color = colors.subtitle
                            )
                            else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    ai_icon("Check", colors.success, 12.dp)
                                    Text("$ok_count", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.success)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    ai_icon("Close", colors.danger, 12.dp)
                                    Text("$fail_count", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.danger)
                                }
                                Text("未测 ${models.size - results.size}", fontSize = 11.sp, color = colors.subtitle)
                            }
                        }
                    }

                    // 模型多时支持搜索过滤（部分端点会返回上百个）
                    if (models.size > 15) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("搜索模型…", fontSize = 13.sp, color = colors.input_hint) },
                            leadingIcon = { ai_icon("Search", colors.subtitle, 17.dp) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = field_colors(colors)
                        )
                    }

                    // 全选行（作用于当前过滤结果）
                    val select_all_state = when {
                        visible_models.isEmpty() -> ToggleableState.Off
                        visible_models.all { it in selected } -> ToggleableState.On
                        visible_models.any { it in selected } -> ToggleableState.Indeterminate
                        else -> ToggleableState.Off
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TriStateCheckbox(
                            state = select_all_state,
                            onClick = {
                                if (visible_models.all { it in selected }) selected.removeAll(visible_models.toSet())
                                else selected.addAll(visible_models.filter { it !in selected })
                            },
                            colors = checkbox_colors(colors)
                        )
                        Text("全选", fontSize = 13.sp, color = colors.card_text_title, modifier = Modifier.padding(start = 4.dp))
                        Spacer(modifier = Modifier.weight(1f))
                        Text("已选 ${selected.size}/${models.size}", fontSize = 10.sp, color = colors.subtitle)
                    }

                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                        items(visible_models, key = { it }) { m ->
                            ai_model_test_row(
                                m = m,
                                is_default = m == default_model,
                                imported = import_mode && m in already_imported,
                                selected = m in selected,
                                running = running_model == m,
                                outcome = results[m],
                                batch_running = batch_running,
                                colors = colors,
                                on_toggle_select = {
                                    if (m in selected) selected.remove(m) else selected.add(m)
                                },
                                on_test = { test_one(m) }
                            )
                        }
                    }

                    // ===== 底部动作 =====
                    val progress = batch_progress
                    if (progress != null) {
                        // 批量进行中：唯一动作是停止
                        ai_sheet_action_button(
                            label = "停止测试（${progress.first.coerceAtMost(progress.second)}/${progress.second}）",
                            colors = colors,
                            container = colors.danger.copy(alpha = 0.14f),
                            content_color = colors.danger,
                            on_click = { stop_batch() }
                        )
                    } else {
                        ai_sheet_action_button(
                            label = if (running_model != null) "测试中…" else "批量测试所选 (${selected.size})",
                            colors = colors,
                            container = colors.title_highlight.copy(alpha = 0.14f),
                            content_color = colors.title_highlight,
                            icon_name = "Bolt",
                            enabled = selected.isNotEmpty() && running_model == null,
                            on_click = { test_batch(selected.toList()) }
                        )
                        if (import_mode && on_import != null) {
                            ai_sheet_action_button(
                                label = "导入所选 (${selected.size})",
                                colors = colors,
                                container = colors.title_highlight,
                                content_color = colors.dialog_clone_text,
                                icon_name = "CloudDownload",
                                enabled = selected.isNotEmpty(),
                                on_click = { on_import(selected.toList()) }
                            )
                            if (ok_count > 0) {
                                ai_sheet_action_button(
                                    label = "仅导入成功项 ($ok_count)",
                                    colors = colors,
                                    container = colors.success.copy(alpha = 0.16f),
                                    content_color = colors.success,
                                    icon_name = "Check",
                                    on_click = { on_import(models.filter { results[it]?.ok == true }) }
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/** 弹窗单行：勾选框 + 模型名(默认/已导入徽标) + 行内结果 + 右侧闪电单独测试 */
@Composable
private fun ai_model_test_row(
    m: String,
    is_default: Boolean,
    imported: Boolean,
    selected: Boolean,
    running: Boolean,
    outcome: model_test_outcome?,
    batch_running: Boolean,
    colors: app_colors,
    on_toggle_select: () -> Unit,
    on_test: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card_bg)
            .clickable(onClick = on_toggle_select)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = selected,
            onCheckedChange = null,
            colors = checkbox_colors(colors)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    m,
                    fontSize = 12.sp,
                    fontWeight = if (is_default) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (is_default) colors.title_highlight else colors.card_text_title,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (is_default) ai_caps_chip("默认", colors)
                if (imported) ai_instance_pill(text = "已导入", colors = colors, active = false)
            }
            when {
                running -> Text("测试中…", fontSize = 10.sp, color = colors.subtitle)
                outcome != null && outcome.ok -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    ai_icon("Check", colors.success, 11.dp)
                    Text("${outcome.ms}ms", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = colors.success)
                }
                outcome != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    ai_icon("Close", colors.danger, 11.dp)
                    Text(outcome.error, fontSize = 10.sp, color = colors.danger, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // 单独测试（批量进行中禁用，避免并发请求）
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape)
                .alpha(if (batch_running) 0.4f else 1f)
                .clickable(enabled = !batch_running, onClick = on_test),
            contentAlignment = Alignment.Center
        ) {
            if (running) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.title_highlight)
            } else {
                ai_icon("Bolt", colors.title_highlight, 15.dp, contentDescription = "测试")
            }
        }
    }
}

/** 弹窗底部的整宽动作按钮（容器色/文字色可配，禁用态整体降透明度） */
@Composable
private fun ai_sheet_action_button(
    label: String,
    colors: app_colors,
    container: Color,
    content_color: Color,
    icon_name: String? = null,
    enabled: Boolean = true,
    on_click: () -> Unit
) {
    val interaction_source = remember { MutableInteractionSource() }
    val is_pressed by interaction_source.collectIsPressedAsState()
    val background = if (is_pressed) container.copy(alpha = (container.alpha * 0.8f).coerceIn(0f, 1f)) else container
    Row(
        modifier = Modifier.fillMaxWidth()
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .clickable(interactionSource = interaction_source, indication = null, enabled = enabled, onClick = on_click)
            .padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon_name != null) {
            ai_icon(icon_name, content_color, 15.dp)
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = content_color)
    }
}

/** 弹窗勾选框配色（与主题高亮色一致） */
@Composable
private fun checkbox_colors(colors: app_colors) = CheckboxDefaults.colors(
    checkedColor = colors.title_highlight,
    uncheckedColor = colors.subtitle.copy(alpha = 0.6f),
    checkmarkColor = colors.dialog_clone_text
)

/** 常用上下文窗口快捷档位（tokens） */
private val context_presets = listOf(
    "8K" to 8_000L, "32K" to 32_000L, "128K" to 128_000L, "256K" to 256_000L, "1M" to 1_000_000L
)

/** token 数格式化为 128K / 1.5M 等短标签 */
private fun format_context_tokens(tokens: Long): String = when {
    tokens >= 1_000_000 -> {
        val m = tokens / 1_000_000.0
        if (m % 1.0 == 0.0) "${m.toLong()}M" else String.format(java.util.Locale.US, "%.1fM", m)
    }
    tokens >= 1_000 -> {
        val k = tokens / 1_000.0
        if (k % 1.0 == 0.0) "${k.toLong()}K" else String.format(java.util.Locale.US, "%.1fK", k)
    }
    else -> tokens.toString()
}

/** 模型能力编辑弹窗：上下文长度（tokens）+ 图片/视频输入开关。/models 端点不返回这些信息，靠手动标注 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ai_model_caps_dialog(
    colors: app_colors,
    model_name: String,
    initial: model_capabilities,
    on_save: (model_capabilities) -> Unit,
    on_dismiss: () -> Unit
) {
    var tokens_text by remember(model_name) {
        mutableStateOf(if (initial.context_tokens > 0) initial.context_tokens.toString() else "")
    }
    var image_on by remember(model_name) { mutableStateOf(initial.supports_image) }
    var video_on by remember(model_name) { mutableStateOf(initial.supports_video) }
    val selected_tokens = tokens_text.toLongOrNull() ?: 0L

    AlertDialog(
        onDismissRequest = on_dismiss,
        containerColor = colors.dialog_bg,
        title = { Text("模型能力", color = colors.dialog_text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    model_name,
                    fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                    color = colors.subtitle,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                OutlinedTextField(
                    value = tokens_text,
                    onValueChange = { tokens_text = it.filter { ch -> ch.isDigit() }.take(10) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("上下文长度（tokens）") },
                    placeholder = { Text("留空使用全局默认", fontSize = 13.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = field_colors(colors)
                )
                // 常用窗口长度快捷档位
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    context_presets.forEach { (label, value) ->
                        ai_caps_preset_chip(label, selected = value == selected_tokens, colors = colors) {
                            tokens_text = value.toString()
                        }
                    }
                }
                // 多模态输入
                ai_caps_toggle_row(title = "图片输入", description = "多模态：可接收图片附件", checked = image_on, colors = colors) { image_on = it }
                ai_caps_toggle_row(title = "视频输入", description = "多模态：可接收视频附件", checked = video_on, colors = colors) { video_on = it }
                Text(
                    "上下文长度用于自动压缩过长的历史消息（按 1 token ≈ 4 字符估算）；文本输入为所有模型默认支持。",
                    fontSize = 10.sp, lineHeight = 13.sp, color = colors.subtitle
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                on_save(model_capabilities(
                    context_tokens = selected_tokens,
                    supports_image = image_on,
                    supports_video = video_on
                ))
            }) { Text("保存", color = colors.title_highlight) }
        },
        dismissButton = { TextButton(onClick = on_dismiss) { Text("取消", color = colors.subtitle) } }
    )
}

/** 弹窗里的多模态开关行 */
@Composable
private fun ai_caps_toggle_row(
    title: String,
    description: String,
    checked: Boolean,
    colors: app_colors,
    on_toggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .background(colors.card_bg)
            .clickable { on_toggle(!checked) }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, color = colors.card_text_title)
            Text(description, fontSize = 10.sp, color = colors.card_text_subtitle)
        }
        ai_small_switch(checked = checked, colors = colors)
    }
}

/** 快捷档位 chip（选中态高亮） */
@Composable
internal fun ai_caps_preset_chip(label: String, selected: Boolean, colors: app_colors, on_click: () -> Unit) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(999.dp))
            .background(if (selected) colors.title_highlight else colors.title_highlight.copy(alpha = 0.12f))
            .clickable(onClick = on_click)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            color = if (selected) colors.dialog_clone_text else colors.title_highlight
        )
    }
}

/** 模型行下方的徽标组：上下文长度 / 图片 / 视频 */
@Composable
private fun ai_caps_badges(caps: model_capabilities, colors: app_colors) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (caps.context_tokens > 0) ai_caps_chip(format_context_tokens(caps.context_tokens), colors)
        if (caps.supports_image) ai_caps_chip("图片", colors)
        if (caps.supports_video) ai_caps_chip("视频", colors)
    }
}

/** 单个能力徽标 */
@Composable
private fun ai_caps_chip(text: String, colors: app_colors) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(4.dp))
            .background(colors.title_highlight.copy(alpha = 0.12f))
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Text(text, fontSize = 9.sp, color = colors.title_highlight)
    }
}

/** 三步添加向导（对应 OpenMinis AddProviderView：选择提供商 → 认证方式 → 配置） */
@Composable
private fun ai_add_provider_flow(
    scope: UiScope,
    services: PluginContext,
    colors: app_colors,
    existing: List<provider_instance>,
    on_close: () -> Unit,
    on_created: (provider_instance) -> Unit
) {
    // 0=选择提供商 1=认证方式 2=配置
    var step by remember { mutableStateOf(0) }
    var picked_type by remember { mutableStateOf<ai_provider?>(null) }
    var label_input by remember { mutableStateOf("") }
    var label_edited by remember { mutableStateOf(false) }
    var key_input by remember { mutableStateOf("") }
    var key_visible by remember { mutableStateOf(false) }
    var base_url_input by remember { mutableStateOf("") }
    val type = picked_type

    LaunchedEffect(step, type) {
        scope.setTitle(
            when {
                type != null -> "配置 ${type.display_name}"
                step == 1 -> "认证方式"
                else -> "添加提供商"
            }
        )
    }

    fun default_label(p: ai_provider): String {
        val count = existing.count { it.provider == p }
        return if (count == 0) p.display_name else "${p.display_name} ${count + 1}"
    }

    fun reset_and_back() {
        step = 0
        picked_type = null
        label_input = ""
        label_edited = false
        key_input = ""
        key_visible = false
        base_url_input = ""
    }

    fun finish() {
        val t = type ?: return
        val inst = provider_instance(
            id = java.util.UUID.randomUUID().toString(),
            label = label_input.trim().ifBlank { default_label(t) },
            provider = t,
            base_url = base_url_input.trim().ifBlank { t.base_url },
            model = t.default_model,
            api_key = key_input.trim()
        )
        on_created(inst)
    }

    // 系统返回键与顶栏返回一致：逐步后退（第 2 步→第 1 步→第 0 步→退出向导）
    BackHandler { if (step > 0) reset_and_back() else on_close() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
    ) {
        when {
            // 第一步：选择提供商（对应 typePickerSection）
            step == 0 -> {
                Spacer(modifier = Modifier.height(24.dp))
                ai_group_title(colors = colors, title = "选择提供商")
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
                ) {
                    ai_add_provider_types.forEachIndexed { index, (p, subtitle) ->
                        if (index > 0) ai_group_divider()
                        ai_navigation_card(
                            icon_name = add_provider_icon_name(p),
                            title = p.display_name,
                            description = subtitle,
                            colors = colors,
                            is_top = index == 0,
                            is_bottom = index == ai_add_provider_types.lastIndex,
                            trailing = { ai_chevron(colors) },
                            on_click = {
                                picked_type = p
                                if (!label_edited) label_input = default_label(p)
                                step = 1
                            }
                        )
                    }
                }
                ai_hint_text(colors = colors, text = "同一提供商可添加多个实例（如工作账号与个人账号）。")
            }
            // 第二步：认证方式（GoStudio 仅支持 API Key，单选项）
            step == 1 -> {
                Spacer(modifier = Modifier.height(24.dp))
                val t = type
                ai_group_title(colors = colors, title = "认证方式")
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
                ) {
                    ai_navigation_card(
                        icon_name = "Key",
                        title = "API Key",
                        description = "使用 ${t?.display_name ?: ""} 账号的 API Key 认证",
                        colors = colors,
                        is_top = true,
                        is_bottom = true,
                        trailing = { ai_chevron(colors) },
                        on_click = { step = 2 }
                    )
                }
            }
            // 第三步：配置（对应 configureSection：标签 / API Key / API 地址 / 添加按钮）
            type != null -> {
                val t = type
                Spacer(modifier = Modifier.height(24.dp))
                ai_group_title(colors = colors, title = "标签")
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
                ) {
                    ai_input_card(icon_name = "Label", title = "提供商名称", colors = colors, is_top = true, is_bottom = true) {
                        OutlinedTextField(
                            value = label_input,
                            onValueChange = {
                                label_input = it
                                label_edited = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(default_label(t), color = colors.input_hint, fontSize = 13.sp) },
                            singleLine = true, shape = RoundedCornerShape(0.dp), colors = field_colors(colors)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                ai_group_title(colors = colors, title = "API Key")
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
                ) {
                    ai_input_card(icon_name = "Security", title = "密钥", colors = colors, is_top = true, is_bottom = true) {
                        OutlinedTextField(
                            value = key_input,
                            onValueChange = { key_input = strip_whitespace(it) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("sk-...", color = colors.input_hint, fontSize = 13.sp) },
                            singleLine = true,
                            visualTransformation = if (key_visible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                Box(modifier = Modifier.size(28.dp).clip(CircleShape).clickable { key_visible = !key_visible }, contentAlignment = Alignment.Center) {
                                    ai_icon(if (key_visible) "VisibilityOff" else "Visibility", colors.subtitle, 16.dp, contentDescription = if (key_visible) "隐藏" else "显示")
                                }
                            },
                            shape = RoundedCornerShape(0.dp), colors = field_colors(colors)
                        )
                    }
                }
                ai_hint_text(colors = colors, text = "密钥已加密存储在设备本地，不会离开设备", success = true)

                Spacer(modifier = Modifier.height(14.dp))

                ai_group_title(colors = colors, title = "API 地址（可选）")
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp))
                ) {
                    ai_input_card(icon_name = "Cloud", title = "Base URL", colors = colors, is_top = true, is_bottom = true) {
                        OutlinedTextField(
                            value = base_url_input,
                            onValueChange = { base_url_input = strip_whitespace(it) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(t.base_url.ifBlank { "https://api.example.com/v1" }, color = colors.input_hint, fontSize = 13.sp) },
                            singleLine = true, shape = RoundedCornerShape(0.dp), colors = field_colors(colors)
                        )
                    }
                }
                ai_hint_text(colors = colors, text = "留空使用默认端点，可填兼容中转地址")

                Spacer(modifier = Modifier.height(20.dp))

                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                    ai_save_button(colors = colors, label = "添加提供商") {
                        if (key_input.trim().isBlank()) {
                            services.ui.toast("请先填写 API Key")
                        } else {
                            finish()
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(48.dp))
    }
}

/** 添加向导第一步每个类型的说明（对应 OpenMinis ProviderType.pickerSubtitle） */
private val ai_add_provider_types: List<Pair<ai_provider, String>> = listOf(
    ai_provider.ZHIPU to "智谱开放平台 BigModel · GLM 系列",
    ai_provider.ZHIPU_CODING to "智谱编程套餐（GLM Coding Plan）专用端点",
    ai_provider.DEEPSEEK to "DeepSeek 开放平台 · deepseek-chat / reasoner",
    ai_provider.KIMI to "Moonshot 开放平台 · Kimi 系列",
    ai_provider.OPENAI to "OpenAI 官方或任意兼容中转 · GPT 系列",
    ai_provider.XAI to "xAI 开放平台 · Grok 系列",
    ai_provider.ANTHROPIC to "Anthropic Messages API · Claude 系列",
    ai_provider.CUSTOM to "任意 OpenAI 兼容端点 · 自填 Base URL 与模型"
)

/** 提供商类型的图标（对应 OpenMinis providerIcon，用咱们主题的中性色） */
private fun add_provider_icon_name(p: ai_provider): String = when (p) {
    ai_provider.ZHIPU -> "AutoAwesome"
    ai_provider.ZHIPU_CODING -> "Code"
    ai_provider.DEEPSEEK -> "Waves"
    ai_provider.KIMI -> "DarkMode"
    ai_provider.OPENAI -> "Public"
    ai_provider.XAI -> "Cancel"
    ai_provider.ANTHROPIC -> "Star"
    ai_provider.CUSTOM -> "Tune"
}
