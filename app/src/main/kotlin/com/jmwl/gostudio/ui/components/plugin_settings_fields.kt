package com.jmwl.gostudio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.Settings
import com.jmwl.gostudio.pluginruntime.configuration_def
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 插件声明式设置项的通用渲染：布尔 → 开关、字符串 → 输入框、数字 → 数字输入、
 * 单选 → chips(超过 6 项用底部弹层)。改动即时保存到 [settings]。
 */
@Composable
fun plugin_settings_fields(
    plugin_id: String,
    defs: List<configuration_def>,
    settings: Settings,
    on_changed: () -> Unit = {}
) {
    val visible = defs.filter { it.type in setting_field_types }
    if (visible.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(app_theme_provider.colors.card_bg)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        visible.forEach { def ->
            plugin_setting_field(plugin_id = plugin_id, def = def, settings = settings, on_changed = on_changed)
        }
    }
}

private val setting_field_types = setOf("boolean", "string", "number", "select")

internal const val select_sheet_threshold = 6

internal fun select_uses_sheet(option_count: Int): Boolean = option_count > select_sheet_threshold

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun plugin_setting_field(
    plugin_id: String,
    def: configuration_def,
    settings: Settings,
    on_changed: () -> Unit
) {
    when (def.type) {
        "boolean" -> plugin_setting_boolean(plugin_id, def, settings, on_changed)
        "select" -> plugin_setting_select(plugin_id, def, settings, on_changed)
        else -> plugin_setting_text(plugin_id, def, settings, is_number = def.type == "number", on_changed = on_changed)
    }
}

@Composable
private fun plugin_setting_boolean(
    plugin_id: String,
    def: configuration_def,
    settings: Settings,
    on_changed: () -> Unit
) {
    val colors = app_theme_provider.colors
    val scope = rememberCoroutineScope()
    var checked by remember(plugin_id, def.key) {
        mutableStateOf((settings.get(def.key) as? Boolean) ?: (def.default as? Boolean) ?: false)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(def.title, fontSize = 14.sp, color = colors.card_text_title)
            if (def.description.isNotBlank()) {
                Text(def.description, fontSize = 11.sp, color = colors.card_text_subtitle)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = { next ->
                checked = next
                scope.launch(Dispatchers.IO) {
                    runCatching { settings.set(def.key, next) }
                    kotlinx.coroutines.withContext(Dispatchers.Main) { on_changed() }
                }
            },
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.title_highlight,
                checkedThumbColor = colors.dialog_clone_text
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun plugin_setting_select(
    plugin_id: String,
    def: configuration_def,
    settings: Settings,
    on_changed: () -> Unit
) {
    val colors = app_theme_provider.colors
    val scope = rememberCoroutineScope()
    var selected by remember(plugin_id, def.key) {
        mutableStateOf((settings.get(def.key) as? String) ?: (def.default as? String) ?: def.options.firstOrNull()?.value.orEmpty())
    }
    var picker_open by remember(plugin_id, def.key) { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(def.title, fontSize = 14.sp, color = colors.card_text_title)
        if (def.description.isNotBlank()) {
            Text(def.description, fontSize = 11.sp, color = colors.card_text_subtitle)
        }
        Spacer(Modifier.height(6.dp))
        if (select_uses_sheet(def.options.size)) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.dialog_input_bg)
                    .clickable { picker_open = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = def.options.firstOrNull { it.value == selected }?.label ?: selected,
                    fontSize = 13.sp,
                    color = colors.card_text_title,
                    modifier = Modifier.weight(1f)
                )
                Text("▾", fontSize = 12.sp, color = colors.card_text_subtitle)
            }
        } else {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                def.options.forEach { option ->
                    val active = option.value == selected
                    Text(
                        text = option.label,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) colors.title_highlight else colors.card_text_subtitle,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (active) colors.title_highlight.copy(alpha = 0.14f)
                                else colors.dialog_input_bg
                            )
                            .clickable {
                                selected = option.value
                                scope.launch(Dispatchers.IO) {
                                    runCatching { settings.set(def.key, option.value) }
                                    kotlinx.coroutines.withContext(Dispatchers.Main) { on_changed() }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }

    if (picker_open) {
        val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { picker_open = false },
            sheetState = sheet_state,
            containerColor = colors.dialog_bg,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(def.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.dialog_text)
                Spacer(Modifier.height(4.dp))
                def.options.forEach { option ->
                    val active = option.value == selected
                    Text(
                        text = option.label,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) colors.title_highlight else colors.dialog_text,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) colors.title_highlight.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable {
                                selected = option.value
                                picker_open = false
                                scope.launch(Dispatchers.IO) {
                                    runCatching { settings.set(def.key, option.value) }
                                    kotlinx.coroutines.withContext(Dispatchers.Main) { on_changed() }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun plugin_setting_text(
    plugin_id: String,
    def: configuration_def,
    settings: Settings,
    is_number: Boolean,
    on_changed: () -> Unit
) {
    val colors = app_theme_provider.colors
    val scope = rememberCoroutineScope()
    val default = def.default
    fun read_value(): String {
        val current = settings.get(def.key)
        return when {
            current is Number -> number_to_text(current)
            current is String -> current
            default is Number -> number_to_text(default)
            default is String -> default
            else -> ""
        }
    }
    var text by remember(plugin_id, def.key) { mutableStateOf(read_value()) }
    var saved_text by remember(plugin_id, def.key) { mutableStateOf(text) }

    LaunchedEffect(text) {
        if (text == saved_text) return@LaunchedEffect
        delay(500)
        val parsed = parse_setting_value(text, is_number) ?: return@LaunchedEffect
        val value_to_save = parsed
        val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching { settings.set(def.key, value_to_save) }.isSuccess
        }
        if (result) {
            saved_text = text
            on_changed()
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            label = { Text(def.title, fontSize = 12.sp) },
            placeholder = { Text(def.description.ifBlank { def.title }, fontSize = 12.sp, color = colors.dialog_input_hint) },
            keyboardOptions = KeyboardOptions(
                keyboardType = if (is_number) KeyboardType.Number else KeyboardType.Text
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.dialog_input_border,
                unfocusedBorderColor = colors.dialog_input_hint.copy(alpha = 0.5f),
                focusedTextColor = colors.dialog_input_text,
                unfocusedTextColor = colors.dialog_input_text,
                cursorColor = colors.dialog_input_border,
                focusedLabelColor = colors.dialog_input_border,
                unfocusedLabelColor = colors.dialog_input_hint,
                focusedContainerColor = colors.dialog_input_bg,
                unfocusedContainerColor = colors.dialog_input_bg
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

internal fun number_to_text(value: Number): String = when (value) {
    is Long -> value.toString()
    is Int -> value.toString()
    is Double -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
    is Float -> if (value % 1.0f == 0.0f) value.toLong().toString() else value.toString()
    else -> value.toString()
}

fun parse_setting_value(text: String, is_number: Boolean): Any? {
    val trimmed = text.trim()
    if (!is_number) return trimmed
    if (trimmed.isEmpty()) return null
    trimmed.toLongOrNull()?.let { return it }
    return trimmed.toDoubleOrNull()
}
