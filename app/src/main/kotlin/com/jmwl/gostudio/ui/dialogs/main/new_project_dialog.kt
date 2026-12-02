package com.jmwl.gostudio.ui.dialogs.main

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.plugins.host.host_icon_registry
import com.jmwl.gostudio.pluginruntime.form_field_def
import com.jmwl.gostudio.pluginruntime.project_template_def
import com.jmwl.gostudio.pluginruntime.template_form_rules
import com.jmwl.gostudio.project.decode_oriented
import com.jmwl.gostudio.project.project_template_engine
import com.jmwl.gostudio.ui.theme.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val select_chip_limit = 6
private const val image_thumb_short_side = 256
private const val new_project_grid_columns = 3
private const val new_project_sheet_min_fraction = 0.5f

@Composable
private fun new_project_sheet_min_height(): Dp =
    (LocalConfiguration.current.screenHeightDp * new_project_sheet_min_fraction).dp

data class template_item(
    val def: project_template_def,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun new_project_dialog(
    on_dismiss: () -> Unit,
    on_create: (
        project_name: String,
        template_id: String,
        field_values: Map<String, String>,
        field_images: Map<String, String>
    ) -> Unit
) {
    val colors = app_theme_provider.colors
    val sheet_state = rememberModalBottomSheetState(
        skipPartiallyExpanded = true
    )
    var current_step by rememberSaveable { mutableStateOf(0) }
    var selected_template_id by rememberSaveable { mutableStateOf<String?>(null) }
    var field_values by rememberSaveable(
        stateSaver = listSaver<Map<String, String>, String>(
            save = { map -> map.entries.flatMap { listOf(it.key, it.value) } },
            restore = { flat -> flat.chunked(2).filter { it.size == 2 }.associate { it[0] to it[1] } }
        )
    ) { mutableStateOf(emptyMap()) }
    var field_images by rememberSaveable(
        stateSaver = listSaver<Map<String, String>, String>(
            save = { map -> map.entries.flatMap { listOf(it.key, it.value) } },
            restore = { flat -> flat.chunked(2).filter { it.size == 2 }.associate { it[0] to it[1] } }
        )
    ) { mutableStateOf(emptyMap()) }
    var edited_fields by rememberSaveable(
        stateSaver = listSaver<List<String>, String>(
            save = { fields -> fields.toList() },
            restore = { saved -> saved.toList() }
        )
    ) { mutableStateOf(emptyList()) }
    var select_picker_field_id by rememberSaveable { mutableStateOf<String?>(null) }
    var picking_image_field_id by rememberSaveable { mutableStateOf<String?>(null) }
    val image_picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val field_id = picking_image_field_id
        picking_image_field_id = null
        if (field_id != null && uri != null) {
            field_images = field_images + (field_id to uri.toString())
        }
    }

    val registry = com.jmwl.gostudio.plugins.host.plugin_host.runtime.registry
    val templates by registry.project_templates.collectAsState()
    val visible_templates = remember(templates) {
        templates.filter { !it.hidden }.map { def ->
            template_item(def, host_icon_registry.icon(def.icon) ?: Icons.Default.Extension)
        }
    }
    val selected_template = remember(selected_template_id, templates) {
        selected_template_id?.let { id -> templates.firstOrNull { it.id == id } }
    }
    val select_picker_field = remember(select_picker_field_id, selected_template) {
        select_picker_field_id?.let { id -> selected_template?.fields?.firstOrNull { it.id == id } }
    }

    var project_name by rememberSaveable { mutableStateOf("") }
    var name_error by rememberSaveable { mutableStateOf(false) }

    fun check_project_name(name: String): Boolean {
        project_name = name
        if (name.isBlank()) {
            name_error = false
            return false
        }
        val pattern = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")
        val is_valid = pattern.matches(name)
        name_error = name.isNotBlank() && !is_valid
        return is_valid
    }

    fun default_field_value(field: form_field_def): String =
        field.default.orEmpty().ifBlank {
            if (field.type == "select" && field.options.isNotEmpty()) field.options.first().value else ""
        }

    fun stored_field_value(field_id: String): String? =
        selected_template?.fields?.firstOrNull { it.id == field_id }
            ?.let { field -> field_values[field.id] ?: default_field_value(field) }

    fun field_state(field: form_field_def): String = form_field_state(
        field = field,
        edited = field.id in edited_fields,
        stored = field_values[field.id],
        default = default_field_value(field)
    ) { stored_field_value(it) }

    fun set_field_value(field_id: String, value: String) {
        field_values = field_values + (field_id to value)
        edited_fields = edited_fields + field_id
    }

    val project_name_value = if (selected_template?.project_name_field != null) {
        selected_template?.fields?.firstOrNull { it.id == selected_template.project_name_field }
            ?.let { field_state(it) } ?: ""
    } else {
        project_name
    }
    val project_name_error = selected_template
        ?.let { template_form_rules.project_name_error(project_name_value, it) }
        ?.takeIf { project_name_value.isNotBlank() }

    fun is_name_valid(): Boolean = project_name_value.isNotBlank() && project_name_error == null

    val field_errors = selected_template?.let { template ->
        project_template_engine.validate_fields(template, mapOf(project_template_engine.project_name_field to project_name_value).let { base ->
            base + template.fields.associate { it.id to field_state(it) }
        })
    } ?: emptyMap()
    val is_create_enabled = is_name_valid() && field_errors.isEmpty() && selected_template != null

    val text_field_colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.dialog_input_border,
        unfocusedBorderColor = colors.dialog_input_hint.copy(alpha = 0.5f),
        focusedTextColor = colors.dialog_input_text,
        unfocusedTextColor = colors.dialog_input_text,
        cursorColor = colors.dialog_input_border,
        focusedLeadingIconColor = colors.dialog_input_icon,
        unfocusedLeadingIconColor = colors.dialog_input_icon_hint,
        focusedLabelColor = colors.dialog_input_border,
        unfocusedLabelColor = colors.dialog_input_hint,
        focusedContainerColor = colors.dialog_input_bg,
        unfocusedContainerColor = colors.dialog_input_bg
    )

    ModalBottomSheet(
        onDismissRequest = on_dismiss,
        sheetState = sheet_state,
        containerColor = colors.dialog_bg,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        dragHandle = null,
        sheetGesturesEnabled = false,
        properties = ModalBottomSheetProperties(
            shouldDismissOnClickOutside = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = new_project_sheet_min_height())
                .imePadding()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (current_step == 1) {
                    IconButton(onClick = { current_step = 0 }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = colors.dialog_text)
                    }
                } else {
                    Spacer(modifier = Modifier.width(36.dp))
                }

                Text(
                    text = if (current_step == 0) "新建项目" else "项目配置",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.dialog_text
                )

                IconButton(
                    onClick = on_dismiss,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", tint = colors.dialog_hint)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            AnimatedContent(
                targetState = current_step,
                transitionSpec = {
                    fadeIn(animationSpec = tween(300)) + scaleIn(initialScale = 0.85f, animationSpec = tween(300)) togetherWith
                        fadeOut(animationSpec = tween(200)) + scaleOut(targetScale = 0.85f, animationSpec = tween(200))
                },
                label = "step"
            ) { step ->
                when (step) {
                    0 -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            visible_templates.chunked(new_project_grid_columns).forEach { row_templates ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    row_templates.forEach { template ->
                                        Card(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(0.95f)
                                                .clip(RoundedCornerShape(20.dp))
                                                .clickable {
                                                    field_values = template.def.fields.associate { field ->
                                                        field.id to default_field_value(field)
                                                    }
                                                    edited_fields = emptyList()
                                                    field_images = emptyMap()
                                                    selected_template_id = template.def.id
                                                    current_step = 1
                                                },
                                            shape = RoundedCornerShape(20.dp),
                                            colors = CardDefaults.cardColors(
                                                containerColor = colors.dialog_card_bg
                                            ),
                                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(12.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .clip(RoundedCornerShape(16.dp))
                                                        .background(colors.dialog_icon.copy(alpha = 0.1f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        template.icon,
                                                        contentDescription = template.def.title,
                                                        tint = colors.dialog_icon.copy(alpha = 0.8f),
                                                        modifier = Modifier.size(24.dp)
                                                    )
                                                }

                                                Spacer(modifier = Modifier.height(8.dp))

                                                Text(
                                                    text = template.def.title,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = colors.dialog_text,
                                                    maxLines = 1
                                                )

                                                Spacer(modifier = Modifier.height(4.dp))

                                                Text(
                                                    text = template.def.description,
                                                    fontSize = 10.sp,
                                                    color = colors.dialog_hint,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 2
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        val template = selected_template
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                        ) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = colors.dialog_icon.copy(alpha = 0.1f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = colors.dialog_icon,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "已选择模板",
                                            fontSize = 12.sp,
                                            color = colors.dialog_hint
                                        )
                                        Text(
                                            text = template?.title ?: "未知",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.dialog_icon
                                        )
                                        if (template != null && template.owner != com.jmwl.gostudio.pluginruntime.builtin_owner) {
                                            val provider_name = com.jmwl.gostudio.plugins.plugin_manager.all()
                                                .firstOrNull { it.id == template.owner }?.manifest?.name ?: template.owner
                                            Text(
                                                text = "由插件 $provider_name 提供",
                                                fontSize = 11.sp,
                                                color = colors.dialog_hint
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            if (template?.project_name_field == null) {
                                OutlinedTextField(
                                    value = project_name,
                                    onValueChange = { check_project_name(it) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Edit,
                                            contentDescription = null,
                                            tint = if (project_name.isNotBlank() && !name_error) colors.dialog_input_icon else colors.dialog_input_icon_hint,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    label = { Text("项目名称", color = colors.dialog_input_hint) },
                                    placeholder = { Text("my_project", color = colors.dialog_input_hint) },
                                    isError = name_error,
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = text_field_colors
                                )
                            }

                            template?.fields?.forEach { field ->
                                Spacer(modifier = Modifier.height(14.dp))
                                template_field_editor(
                                    field = field,
                                    value = field_state(field),
                                    error = (field_errors[field.id]
                                        ?: project_name_error?.takeIf { field.id == template.project_name_field })
                                        .takeIf { field.id in edited_fields || project_name_value.isNotBlank() },
                                    text_field_colors = text_field_colors,
                                    picked_image_uri = field_images[field.id],
                                    default_image = field.default?.let { relative ->
                                        template.directory?.let { File(it, relative) }
                                    },
                                    on_text_change = { set_field_value(field.id, it) },
                                    on_select = { set_field_value(field.id, it) },
                                    on_boolean_change = { checked -> set_field_value(field.id, if (checked) "true" else "false") },
                                    on_open_picker = { select_picker_field_id = field.id },
                                    on_pick_image = {
                                        picking_image_field_id = field.id
                                        image_picker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    on_reset_image = { field_images = field_images - field.id }
                                )
                            }

                            Text(
                                text = "项目保存在应用内部存储（proot 可直接访问，构建/补全更稳定）",
                                fontSize = 11.sp,
                                color = colors.dialog_hint,
                                modifier = Modifier.padding(start = 4.dp)
                            )

                            Spacer(modifier = Modifier.height(20.dp))

                            Button(
                                onClick = {
                                    val chosen = selected_template ?: return@Button
                                    on_create(
                                        project_name_value.trim(),
                                        chosen.id,
                                        chosen.fields.associate { it.id to field_state(it) },
                                        field_images
                                    )
                                    on_dismiss()
                                },
                                enabled = is_create_enabled,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.dialog_clone_bg,
                                    contentColor = colors.dialog_clone_text,
                                    disabledContainerColor = colors.dialog_hint.copy(alpha = 0.3f),
                                    disabledContentColor = colors.dialog_hint
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("创建项目", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }

    select_picker_field?.let { field ->
        val picker_sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { select_picker_field_id = null },
            sheetState = picker_sheet_state,
            containerColor = colors.dialog_bg,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = field.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.dialog_text,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                field.options.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                set_field_value(field.id, option.value)
                                select_picker_field_id = null
                            }
                            .padding(horizontal = 4.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = field_state(field) == option.value,
                            onClick = {
                                set_field_value(field.id, option.value)
                                select_picker_field_id = null
                            },
                            colors = RadioButtonDefaults.colors(selectedColor = colors.dialog_icon)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = option.label,
                            fontSize = 14.sp,
                            color = colors.dialog_text
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun template_field_editor(
    field: form_field_def,
    value: String,
    error: String?,
    text_field_colors: TextFieldColors,
    picked_image_uri: String?,
    default_image: File?,
    on_text_change: (String) -> Unit,
    on_select: (String) -> Unit,
    on_boolean_change: (Boolean) -> Unit,
    on_open_picker: () -> Unit,
    on_pick_image: () -> Unit,
    on_reset_image: () -> Unit
) {
    val colors = app_theme_provider.colors
    if (field.type == "image") {
        template_image_field(
            field = field,
            picked_image_uri = picked_image_uri,
            default_image = default_image,
            error = error,
            on_pick = on_pick_image,
            on_reset = on_reset_image
        )
        return
    }
    Column {
        Text(
            text = field.title,
            fontSize = 13.sp,
            color = colors.dialog_hint,
            modifier = Modifier.padding(start = 4.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        when (field.type) {
            "select" -> {
                if (field.options.size <= select_chip_limit) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        field.options.forEach { option ->
                            FilterChip(
                                selected = value == option.value,
                                onClick = { on_select(option.value) },
                                label = { Text(option.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = colors.dialog_input_bg,
                                    labelColor = colors.dialog_hint,
                                    selectedContainerColor = colors.dialog_icon.copy(alpha = 0.15f),
                                    selectedLabelColor = colors.dialog_icon
                                )
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.dialog_input_bg)
                            .clickable(onClick = on_open_picker)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = field.options.firstOrNull { it.value == value }?.label ?: value.ifBlank { "请选择" },
                            fontSize = 14.sp,
                            color = if (value.isBlank()) colors.dialog_input_hint else colors.dialog_input_text
                        )
                    }
                }
            }
            "boolean" -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = field.placeholder ?: field.title,
                        fontSize = 14.sp,
                        color = colors.dialog_text,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = value == "true",
                        onCheckedChange = on_boolean_change,
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = colors.dialog_icon,
                            checkedThumbColor = colors.dialog_bg
                        )
                    )
                }
            }
            else -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = on_text_change,
                    isError = error != null,
                    placeholder = field.placeholder?.let { hint -> { Text(hint, color = colors.dialog_input_hint) } },
                    supportingText = error?.let { message -> { Text(message, fontSize = 11.sp) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = text_field_colors
                )
            }
        }
    }
}

/** 模板表单中的图片字段（如应用图标）：展示已选图片或模板默认图的缩略，支持点击更换与恢复默认。 */
@Composable
private fun template_image_field(
    field: form_field_def,
    picked_image_uri: String?,
    default_image: File?,
    error: String?,
    on_pick: () -> Unit,
    on_reset: () -> Unit
) {
    val colors = app_theme_provider.colors
    val resolver = LocalContext.current.contentResolver
    val source: Any = picked_image_uri ?: default_image?.takeIf { it.isFile } ?: ""
    val thumbnail by produceState<ImageBitmap?>(initialValue = null, source) {
        value = if (source == "") null else withContext(Dispatchers.IO) {
            runCatching { decode_image_thumb(resolver, source) }.getOrNull()?.asImageBitmap()
        }
    }
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.dialog_icon.copy(alpha = 0.1f))
                    .clickable(onClick = on_pick),
                contentAlignment = Alignment.Center
            ) {
                val image = thumbnail
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = field.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        Icons.Default.Image,
                        contentDescription = field.title,
                        tint = colors.dialog_icon.copy(alpha = 0.6f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = field.title, fontSize = 14.sp, color = colors.dialog_text)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = field.placeholder ?: "点左边图片可以更换",
                    fontSize = 11.sp,
                    color = colors.dialog_hint
                )
            }
            TextButton(onClick = on_pick) {
                Text("更换", color = colors.dialog_icon)
            }
            if (picked_image_uri != null) {
                TextButton(onClick = on_reset) {
                    Text("恢复默认", color = colors.dialog_hint)
                }
            }
        }
        if (error != null) {
            Text(
                text = error,
                fontSize = 11.sp,
                color = colors.danger,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
        }
    }
}

/** 按来源类型解码缩略图：字符串按 URI 走带 EXIF 纠偏的解码，文件直接读盘，其余来源返回 null。 */
private fun decode_image_thumb(resolver: ContentResolver, source: Any): Bitmap? = when (source) {
    is String -> decode_oriented(resolver, Uri.parse(source), image_thumb_short_side)
    is File -> BitmapFactory.decodeFile(source.path)
    else -> null
}
