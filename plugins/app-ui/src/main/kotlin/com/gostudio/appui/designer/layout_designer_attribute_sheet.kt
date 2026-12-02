package com.gostudio.appui.designer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gostudio.appui.designer_colors
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_text_field
import java.io.File

internal class attribute_edit_request(
    val tag: String,
    val attr: String,
    val value: String,
    val default_text: String,
    val id_taken: ((String) -> Boolean)? = null
)

internal class attribute_edit_result(val value: String)

@Composable
internal fun attribute_sheet(ui_scope: UiScope) {
    val request = ui_scope.input as? attribute_edit_request
    if (request == null) {
        LaunchedEffect(Unit) { ui_scope.close(null) }
        return
    }
    fun finish(value: String?) = ui_scope.close(value?.let(::attribute_edit_result))
    val spec = property_spec_for(request.attr)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 4.dp)
    ) {
        when (spec.kind) {
            property_kind.BOOLEAN -> pick_one(request, listOf("true" to "开启", "false" to "关闭"), ::finish)
            property_kind.SINGLE_CHOICE -> pick_one(request, spec.options.map { it to option_label(request.attr, it) }, ::finish)
            property_kind.MULTI_CHOICE -> pick_many(request, spec.options.map { it to option_label(request.attr, it) }, ::finish)
            property_kind.SIZE -> size_editor(request, ::finish)
            property_kind.NUMBER, property_kind.DIMENSION -> number_editor(request, spec, ::finish)
            property_kind.COLOR -> color_editor(request, ::finish)
            property_kind.IMAGE -> image_editor(request, ui_scope.project?.root, ::finish)
            property_kind.MULTILINE_TEXT -> text_editor(request, multiple_lines = true, ::finish)
            property_kind.TEXT -> text_editor(request, multiple_lines = false, ::finish)
        }
    }
}

@Composable
internal fun pick_one(request: attribute_edit_request, options: List<Pair<String, String>>, on_pick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (request.value.isNotBlank()) {
            option_row("跟随默认（${request.default_text}）", selected = false) { on_pick("") }
        }
        options.forEach { (value, label) ->
            option_row(label, selected = request.value == value) { on_pick(value) }
        }
    }
}

@Composable
internal fun pick_many(request: attribute_edit_request, options: List<Pair<String, String>>, on_finish: (String?) -> Unit) {
    val picked_now = request.value.split("|", ",", " ").filter { it.isNotBlank() }.toSet()
    var picked by remember { mutableStateOf(picked_now) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        options.forEach { (value, label) ->
            option_row(label, selected = value in picked, multiple = true) {
                picked = if (value in picked) picked - value else picked + value
            }
        }
        sheet_actions(
            show_reset = request.value.isNotBlank(),
            confirm_enabled = true,
            on_reset = { on_finish("") },
            on_confirm = { on_finish(options.filter { it.first in picked }.joinToString("|") { it.first }) }
        )
    }
}

@Composable
internal fun text_editor(request: attribute_edit_request, multiple_lines: Boolean, on_finish: (String?) -> Unit) {
    val is_id = request.attr == "id"
    var text by remember { mutableStateOf(request.value) }
    val duplicated = is_id && text.isNotBlank() && request.id_taken?.invoke(text) == true
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        app_text_field(
            value = text,
            onValueChange = { text = if (is_id) filter_id_input(it) else it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("不填就是「${request.default_text}」") },
            singleLine = !multiple_lines,
            minLines = if (multiple_lines) 3 else 1,
            maxLines = if (multiple_lines) 8 else 1,
            isError = duplicated,
            supportingText = if (duplicated) ({ Text("这个 ID 已经被别的组件用了，生成控件声明会报错") }) else null,
        )
        sheet_actions(
            show_reset = request.value.isNotBlank(),
            confirm_enabled = !duplicated,
            on_reset = { on_finish("") },
            on_confirm = { on_finish(text) }
        )
    }
}

@Composable
private fun number_field(text: String, label: String, valid: Boolean, on_change: (String) -> Unit, modifier: Modifier = Modifier) {
    app_text_field(
        value = text,
        onValueChange = { on_change(filter_numeric_input(it)) },
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
        isError = text.isNotEmpty() && !valid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Center),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun number_editor(request: attribute_edit_request, spec: property_spec, on_finish: (String?) -> Unit) {
    val is_dimension = spec.kind == property_kind.DIMENSION
    val unit = if (is_dimension) spec.unit else ""
    val low = if (is_dimension) spec.min.coerceAtLeast(0f) else spec.min
    val step = if (is_dimension) dimension_step(request.attr) else spec.step
    var text by remember {
        mutableStateOf(if (is_dimension) dimension_number(request.value) else filter_numeric_input(request.value))
    }
    val parsed = text.toFloatOrNull()
    val valid = parsed != null && parsed >= low && parsed <= spec.max

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            step_button(designer_icon("Remove"), "减小", enabled = valid, on_step = { text = stepped_number(text, spec, -step) })
            number_field(
                text = text,
                label = "范围 ${format_number(low)} – ${format_number(spec.max)}$unit",
                valid = valid,
                on_change = { text = it },
                modifier = Modifier.weight(1f)
            )
            step_button(designer_icon("Add"), "增大", enabled = valid, on_step = { text = stepped_number(text, spec, step) })
        }
        if (is_dimension) {
            FlowRow(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(0f, 4f, 8f, 12f, 16f, 24f, 32f, 48f, 64f).filter { it in low..spec.max }.take(8).forEach { value ->
                    choice_chip(text = format_number(value) + unit, selected = parsed == value, on_click = { text = format_number(value) })
                }
            }
        }
        sheet_actions(
            show_reset = request.value.isNotBlank(),
            confirm_enabled = valid,
            on_reset = { on_finish("") },
            on_confirm = { on_finish(format_number(parsed ?: 0f) + unit) }
        )
    }
}

@Composable
internal fun size_editor(request: attribute_edit_request, on_finish: (String?) -> Unit) {
    val size_spec = property_spec(property_kind.DIMENSION, max = 1000f)
    var choice by remember {
        mutableStateOf(if (request.value in SIZE_OPTIONS) request.value else "fixed")
    }
    var text by remember { mutableStateOf(if (request.value in SIZE_OPTIONS) "" else dimension_number(request.value)) }
    val parsed = text.toFloatOrNull()
    val valid = parsed != null && parsed >= 0f && parsed <= 1000f

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (request.value.isNotBlank()) {
            option_row("跟随默认（${request.default_text}）", selected = false) { on_finish("") }
        }
        option_row("自适应：包住里面的内容", selected = choice == "wrap_content") { on_finish("wrap_content") }
        option_row("填满：和父布局一样大", selected = choice == "match_parent") { on_finish("match_parent") }
        option_row("固定尺寸", selected = choice == "fixed") { choice = "fixed" }
        if (choice == "fixed") {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                step_button(
                    designer_icon("Remove"), "减小", enabled = valid,
                    on_step = { text = stepped_number(text, size_spec, -dimension_step(request.attr)) }
                )
                number_field(text = text, label = "单位 dp", valid = valid, on_change = { text = it }, modifier = Modifier.weight(1f))
                step_button(
                    designer_icon("Add"), "增大", enabled = valid,
                    on_step = { text = stepped_number(text, size_spec, dimension_step(request.attr)) }
                )
            }
            sheet_actions(
                show_reset = false,
                confirm_enabled = valid,
                on_reset = {},
                on_confirm = { on_finish(format_number(parsed ?: 0f) + "dp") }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun color_editor(request: attribute_edit_request, on_finish: (String?) -> Unit) {
    val colors = designer_colors()
    var text by remember { mutableStateOf(request.value) }
    val trimmed = text.trim()
    val parsed = if (trimmed.isBlank()) null else runCatching { android.graphics.Color.parseColor(trimmed) }.getOrNull()
    val valid = trimmed.isBlank() || parsed != null

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(parsed?.let { Color(it) } ?: colors.dialog_input_bg)
                    .border(1.dp, colors.editor_divider, RoundedCornerShape(8.dp))
            )
            app_text_field(
                value = text,
                onValueChange = { text = it.trim() },
                modifier = Modifier.weight(1f),
                label = { Text("#RRGGBB 或 #AARRGGBB") },
                singleLine = true,
                isError = !valid,
            )
        }
        option_row("不设置（默认：${request.default_text}）", selected = trimmed.isBlank()) { text = "" }
        FlowRow(
            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DESIGN_COLOR_PRESETS.forEach { preset ->
                val selected = trimmed.equals(preset, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(parse_preview_color(preset, colors.dialog_icon))
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) colors.dialog_icon else colors.dialog_input_border,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { text = preset }
                )
            }
        }
        sheet_actions(
            show_reset = request.value.isNotBlank(),
            confirm_enabled = valid,
            on_reset = { on_finish("") },
            on_confirm = { on_finish(trimmed.uppercase()) }
        )
    }
}

@Composable
internal fun image_editor(request: attribute_edit_request, project_dir: File?, on_finish: (String?) -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(request.value) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && project_dir != null) copy_selected_image(context, uri, project_dir)?.let { text = it }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        app_text_field(
            value = text,
            onValueChange = { text = it.trim() },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("项目里的图片路径，比如 images/logo.png") },
            singleLine = true,
        )
        TextButton(onClick = { launcher.launch("image/*") }, modifier = Modifier.padding(top = 4.dp)) {
            Text("从相册选一张（会拷进项目的 images 目录）", fontSize = 13.sp)
        }
        sheet_actions(
            show_reset = request.value.isNotBlank(),
            confirm_enabled = true,
            on_reset = { on_finish("") },
            on_confirm = { on_finish(text) }
        )
    }
}

@Composable
private fun option_row(title: String, selected: Boolean, multiple: Boolean = false, on_click: () -> Unit) {
    val colors = designer_colors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = on_click)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (multiple) Checkbox(checked = selected, onCheckedChange = null) else RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(4.dp))
        Text(
            text = title,
            fontSize = 14.sp,
            color = if (selected) colors.dialog_text else colors.dialog_hint,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun sheet_actions(show_reset: Boolean, confirm_enabled: Boolean, on_reset: () -> Unit, on_confirm: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (show_reset) {
            TextButton(onClick = on_reset, modifier = Modifier.weight(1f)) { Text("恢复默认") }
        }
        Button(onClick = on_confirm, enabled = confirm_enabled, modifier = Modifier.weight(1f)) { Text("确定") }
    }
}
