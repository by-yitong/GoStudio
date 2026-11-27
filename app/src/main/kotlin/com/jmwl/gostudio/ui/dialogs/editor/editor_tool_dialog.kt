package com.jmwl.gostudio.ui.dialogs.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginruntime.form_field_def
import com.jmwl.gostudio.project.atomic_write_string
import com.jmwl.gostudio.plugins.plugin_manager
import com.jmwl.gostudio.tools.tool_engine
import com.jmwl.gostudio.ui.components.select_uses_sheet
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.toast.app_toast
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 「更多」菜单里的一个工具:数据包工具(data_kind 非空)或注册表工具 */
data class editor_tool_entry(
    val plugin_id: String,
    val tool_id: String,
    val name: String,
    val data_kind: String?,
    val icon: String = "",
    val fields: List<form_field_def> = emptyList()
) {
    val key: String get() = "$plugin_id/$tool_id"
}

fun com.jmwl.gostudio.plugins.plugin_tool_def.to_editor_tool_entry(): editor_tool_entry =
    editor_tool_entry(
        plugin_id = plugin_id,
        tool_id = tool_id,
        name = name,
        data_kind = kind,
        icon = icon,
        fields = fields
    )

fun com.jmwl.gostudio.pluginruntime.tool_def.to_editor_tool_entry(): editor_tool_entry =
    editor_tool_entry(
        plugin_id = owner,
        tool_id = id,
        name = name,
        data_kind = null,
        icon = icon,
        fields = fields
    )

internal data class editor_tool_dialog_state(val last_input: String, val options: Map<String, String>)

internal fun merged_tool_options(
    fields: List<form_field_def>,
    saved: Map<String, String>?
): Map<String, String> = buildMap {
    fields.forEach { field ->
        put(field.id, saved?.get(field.id) ?: field.default.orEmpty().ifBlank {
            if (field.type == "select" && field.options.isNotEmpty()) field.options.first().value else ""
        })
    }
}

internal fun tool_field_errors(
    fields: List<form_field_def>,
    values: Map<String, String>
): Map<String, String> {
    val errors = LinkedHashMap<String, String>()
    for (field in fields) {
        val value = values[field.id].orEmpty()
        when (field.type) {
            "select" -> {
                if (field.required && value.isBlank()) {
                    errors[field.id] = "「${field.title}」不能为空"
                } else if (value.isNotBlank() && field.options.none { it.value == value }) {
                    errors[field.id] = "「${field.title}」的值不在选项内"
                }
            }
            "boolean" -> {
                if (value.isNotBlank() && value != "true" && value != "false") {
                    errors[field.id] = "「${field.title}」的值无效"
                }
            }
            else -> {
                val pattern = field.pattern
                if (field.required && value.isBlank()) {
                    errors[field.id] = "「${field.title}」不能为空"
                } else if (value.isNotBlank() && !pattern.isNullOrBlank() &&
                    compiled_tool_pattern(pattern)?.matches(value) == false
                ) {
                    errors[field.id] = "「${field.title}」格式不正确"
                }
            }
        }
    }
    return errors
}

private val tool_pattern_cache = java.util.concurrent.ConcurrentHashMap<String, Regex?>()

private fun compiled_tool_pattern(pattern: String): Regex? =
    tool_pattern_cache.getOrPut(pattern) { runCatching { Regex(pattern) }.getOrNull() }

/** 读工具弹窗状态:优先 tool-state 文件;没有时兼容读一次旧 config.json(只读,不写回) */
internal fun read_tool_dialog_state(state_file: File?, legacy_config: File?): editor_tool_dialog_state? {
    if (state_file != null && state_file.isFile) {
        val root = runCatching { JSONObject(state_file.readText()) }.getOrNull() ?: return null
        val options = mutableMapOf<String, String>()
        root.optJSONObject("options")?.let { options_obj ->
            for (key in options_obj.keys()) options[key] = options_obj.optString(key)
        }
        return editor_tool_dialog_state(root.optString("last_input"), options)
    }
    if (legacy_config != null && legacy_config.isFile) {
        val root = runCatching { JSONObject(legacy_config.readText()) }.getOrNull() ?: return null
        val options = mutableMapOf<String, String>()
        root.optString("struct_name").takeIf { it.isNotBlank() }?.let { options["struct_name"] = it }
        return editor_tool_dialog_state(root.optString("last_input"), options)
    }
    return null
}

internal fun write_tool_dialog_state(file: File, last_input: String, options: Map<String, String>): Boolean {
    return runCatching {
        val options_json = JSONObject()
        for ((key, value) in options) options_json.put(key, value)
        val json = JSONObject()
            .put("last_input", last_input.take(100_000))
            .put("options", options_json)
        file.parentFile?.mkdirs()
        atomic_write_string(file, json.toString())
    }.getOrDefault(false)
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun editor_tool_dialog(
    tool: editor_tool_entry,
    on_dismiss: () -> Unit
) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }

    var state_file by remember(tool.key) { mutableStateOf<File?>(null) }
    var input by remember(tool.key) { mutableStateOf("") }
    var options by remember(tool.key) { mutableStateOf(merged_tool_options(tool.fields, null)) }
    var user_edited by remember(tool.key) { mutableStateOf(false) }
    var output by remember(tool.key) { mutableStateOf("") }
    var error_text by remember(tool.key) { mutableStateOf<String?>(null) }
    var running by remember(tool.key) { mutableStateOf(false) }
    var select_sheet_field by remember(tool.key) { mutableStateOf<form_field_def?>(null) }

    LaunchedEffect(tool.key) {
        val restored = withContext(Dispatchers.IO) {
            val file = plugin_manager.tool_dialog_state_file(tool.plugin_id, tool.tool_id)
            val legacy_config = plugin_manager.dir_of(tool.plugin_id)?.let { dir -> File(dir, "config.json") }
            val saved_state = read_tool_dialog_state(file, legacy_config)
            state_file = file
            saved_state
        }
        if (!user_edited) {
            if (restored != null) {
                input = restored.last_input
                options = merged_tool_options(tool.fields, restored.options)
            }
        }
    }

    fun save_state() {
        val target = state_file ?: return
        val snapshot_input = input
        val snapshot_options = options
        scope.launch(Dispatchers.IO) {
            write_tool_dialog_state(target, snapshot_input, snapshot_options)
        }
    }

    fun dismiss() {
        save_state()
        on_dismiss()
    }

    fun run_tool() {
        if (running) return
        running = true
        error_text = null
        output = ""
        val snapshot_input = input
        val snapshot_options = options.toMap()
        scope.launch {
            val result: Result<String> = if (tool.data_kind != null) {
                withContext(Dispatchers.Default) {
                    tool_engine.run(tool.data_kind, snapshot_input, snapshot_options)
                }
            } else {
                com.jmwl.gostudio.plugins.host.plugin_host.runtime
                    .invoke_tool(tool.plugin_id, tool.tool_id, snapshot_input, snapshot_options)
            }
            running = false
            result.fold(
                onSuccess = {
                    output = it
                    save_state()
                },
                onFailure = { error_text = it.message ?: "运行失败" }
            )
        }
    }

    AlertDialog(
        onDismissRequest = { dismiss() },
        containerColor = colors.dialog_bg,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                text = tool.name,
                color = colors.dialog_text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                val input_colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.dialog_input_border,
                    unfocusedBorderColor = colors.dialog_input_hint.copy(alpha = 0.5f),
                    focusedTextColor = colors.dialog_input_text,
                    unfocusedTextColor = colors.dialog_input_text,
                    cursorColor = colors.dialog_input_border,
                    focusedContainerColor = colors.dialog_input_bg,
                    unfocusedContainerColor = colors.dialog_input_bg
                )

                val field_errors = tool_field_errors(tool.fields, options)
                tool.fields.forEach { field ->
                    when (field.type) {
                        "boolean" -> {
                            val checked = options[field.id] == "true"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    field.title,
                                    fontSize = 13.sp,
                                    color = colors.dialog_text,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = checked,
                                    onCheckedChange = { next ->
                                        user_edited = true
                                        options = options + (field.id to if (next) "true" else "false")
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedTrackColor = colors.title_highlight,
                                        checkedThumbColor = colors.dialog_clone_text
                                    )
                                )
                            }
                        }
                        "select" -> {
                            if (select_uses_sheet(field.options.size)) {
                                Column {
                                    Text(field.title, fontSize = 12.sp, color = colors.dialog_hint)
                                    Spacer(Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.dialog_input_bg)
                                            .clickable {
                                                user_edited = true
                                                select_sheet_field = field
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = field.options.firstOrNull { it.value == options[field.id] }?.label
                                                ?: options[field.id].orEmpty(),
                                            fontSize = 13.sp,
                                            color = colors.dialog_text,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text("▾", fontSize = 12.sp, color = colors.dialog_hint)
                                    }
                                }
                            } else {
                                Column {
                                    Text(field.title, fontSize = 12.sp, color = colors.dialog_hint)
                                    Spacer(Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        field.options.forEach { option ->
                                            val active = options[field.id] == option.value
                                            Text(
                                                text = option.label,
                                                fontSize = 12.sp,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (active) colors.title_highlight else colors.dialog_text,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(
                                                        if (active) colors.title_highlight.copy(alpha = 0.14f)
                                                        else colors.dialog_input_bg
                                                    )
                                                    .clickable {
                                                        user_edited = true
                                                        options = options + (field.id to option.value)
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            OutlinedTextField(
                                value = options[field.id].orEmpty(),
                                onValueChange = {
                                    user_edited = true
                                    options = options + (field.id to it)
                                },
                                isError = field_errors[field.id] != null,
                                singleLine = true,
                                placeholder = {
                                    Text(
                                        field.placeholder?.takeIf { it.isNotBlank() } ?: field.title,
                                        color = colors.dialog_input_hint
                                    )
                                },
                                colors = input_colors,
                                textStyle = androidx.compose.ui.text.TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        user_edited = true
                        input = it
                    },
                    placeholder = { Text("输入内容…", color = colors.dialog_input_hint) },
                    colors = input_colors,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 112.dp, max = 200.dp)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !running,
                        onClick = {
                            val pasted = clipboard.primaryClip
                                ?.getItemAt(0)
                                ?.coerceToText(context)
                                ?.toString()
                                .orEmpty()
                            if (pasted.isNotBlank()) {
                                user_edited = true
                                input = pasted
                                error_text = null
                            } else {
                                app_toast.show(context, "剪贴板为空", app_toast.LENGTH_SHORT)
                            }
                        }
                    ) {
                        Text("粘贴", color = colors.dialog_text, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        enabled = !running && input.isNotBlank() && field_errors.isEmpty(),
                        onClick = { run_tool() }
                    ) {
                        Text(
                            if (running) "运行中…" else "运行",
                            color = colors.dialog_clone_bg,
                            fontSize = 13.sp
                        )
                    }
                }

                if (field_errors.isNotEmpty()) {
                    Text(
                        text = field_errors.values.first(),
                        color = colors.danger,
                        fontSize = 12.sp
                    )
                }

                error_text?.let { message ->
                    Text(
                        text = message,
                        color = colors.danger,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                if (output.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.editor_bg)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = output,
                            color = colors.editor_text,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = output.isNotBlank(),
                onClick = {
                    clipboard.setPrimaryClip(ClipData.newPlainText(tool.name, output))
                    app_toast.show(context, "已复制到剪贴板", app_toast.LENGTH_SHORT)
                }
            ) {
                Text("复制到剪贴板", color = if (output.isNotBlank()) colors.dialog_clone_bg else colors.dialog_hint)
            }
        },
        dismissButton = {
            TextButton(onClick = { dismiss() }) {
                Text("关闭", color = colors.dialog_hint)
            }
        }
    )

    select_sheet_field?.let { field ->
        val sheet_state = androidx.compose.material3.rememberModalBottomSheetState(
            skipPartiallyExpanded = true
        )
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { select_sheet_field = null },
            sheetState = sheet_state,
            containerColor = colors.dialog_bg,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(field.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.dialog_text)
                Spacer(Modifier.height(4.dp))
                field.options.forEach { option ->
                    val active = option.value == options[field.id]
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
                                user_edited = true
                                options = options + (field.id to option.value)
                                select_sheet_field = null
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
