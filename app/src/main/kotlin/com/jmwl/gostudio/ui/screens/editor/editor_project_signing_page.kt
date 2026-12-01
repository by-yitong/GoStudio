package com.jmwl.gostudio.ui.screens.editor

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.project.project_signing
import com.jmwl.gostudio.project.project_signing_store
import com.jmwl.gostudio.runtime.build_exporter
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.toast.app_toast
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun config_signing_page(
    project_root: String,
    saved: project_signing?,
    on_saved: (project_signing?) -> Unit,
    on_back: () -> Unit
) {
    val colors = app_theme_provider.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var file_name by remember { mutableStateOf(saved?.file_name.orEmpty()) }
    var picked by remember { mutableStateOf<File?>(null) }
    var alias by remember { mutableStateOf(saved?.alias.orEmpty()) }
    var store_password by remember { mutableStateOf(saved?.store_password.orEmpty()) }
    var key_password by remember { mutableStateOf(saved?.key_password.orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirm_clear by remember { mutableStateOf(false) }
    var choosing_source by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<config_edit?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val copied = withContext(Dispatchers.IO) { copy_picked_keystore(context, uri) }
            busy = false
            if (copied == null) {
                problem = "签名文件读取失败,请换一个文件"
            } else {
                withContext(Dispatchers.IO) { picked?.delete() }
                picked = copied.first
                file_name = copied.second
                alias = ""
                problem = null
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { picked?.delete() }
    }
    val current = project_signing(file_name, alias, store_password, key_password)
    val dirty = picked != null || current != saved

    fun persist(signing: project_signing, file: File?) {
        busy = true
        problem = null
        scope.launch {
            val failure = withContext(Dispatchers.IO) {
                project_signing_store(context).save(project_root, signing, file)
            }
            busy = false
            if (failure == null) {
                withContext(Dispatchers.IO) { file?.delete() }
                picked = null
                on_saved(signing)
                on_back()
            } else {
                problem = failure
            }
        }
    }
    fun use_created(file: File, signing: project_signing) {
        creating = false
        file_name = signing.file_name
        alias = signing.alias
        store_password = signing.store_password
        key_password = signing.key_password
        scope.launch {
            val previous = picked
            picked = file
            withContext(Dispatchers.IO) { previous?.delete() }
            persist(signing, file)
        }
    }
    fun export() {
        val name = saved?.file_name.orEmpty().ifBlank { "signing.p12" }
        busy = true
        scope.launch {
            val exported = withContext(Dispatchers.IO) {
                build_exporter.export_to_downloads(
                    context = context,
                    source = project_signing_store(context).keystore_file(project_root),
                    display_name = name,
                    subdir = "signing"
                )
            }
            busy = false
            app_toast.show(
                context,
                exported.fold({ "签名文件已导出到 $it" }, { "导出失败: ${it.message}" }),
                app_toast.LENGTH_LONG
            )
        }
    }
    fun clear() {
        confirm_clear = false
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) {
                project_signing_store(context).clear(project_root)
                picked?.delete()
            }
            busy = false
            picked = null
            on_saved(null)
            on_back()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.editor_bg)
    ) {
        config_top_bar(title = config_page.SIGNING.title, on_back = on_back, on_close = null)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            config_section("签名文件") {
                config_value_row(title = "文件", value = file_name, blank_text = "未选择") {
                    if (!busy) choosing_source = true
                }
                config_value_row(title = "别名", value = alias, blank_text = "文件里的第一个条目") {
                    editing = config_edit.text(
                        config_text_spec(
                            title = "别名",
                            value = alias,
                            placeholder = "留空用文件里的第一个条目",
                            on_confirm = { value -> alias = value }
                        )
                    )
                }
            }
            config_section("口令") {
                config_value_row(
                    title = "密钥库口令",
                    value = if (store_password.isEmpty()) "" else "••••••••",
                    blank_text = "未填写"
                ) {
                    editing = config_edit.text(
                        config_text_spec(
                            title = "密钥库口令",
                            value = store_password,
                            placeholder = "签名文件的口令",
                            password = true,
                            problem = { value -> if (value.isBlank()) "请填写密钥库口令" else null },
                            on_confirm = { value -> store_password = value }
                        )
                    )
                }
                config_value_row(
                    title = "密钥口令",
                    value = if (key_password.isEmpty()) "" else "••••••••",
                    blank_text = "同密钥库口令"
                ) {
                    editing = config_edit.text(
                        config_text_spec(
                            title = "密钥口令",
                            value = key_password,
                            placeholder = "留空同密钥库口令",
                            password = true,
                            on_confirm = { value -> key_password = value }
                        )
                    )
                }
            }
            problem?.let { message ->
                Text(
                    text = message,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = colors.danger,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            config_accent_button(
                text = "保存",
                enabled = !busy && dirty && store_password.isNotEmpty() && file_name.isNotBlank(),
                fill = true,
                on_click = { persist(current, picked) }
            )
            if (saved != null) {
                config_card_button(text = "导出签名文件", enabled = !busy, on_click = { export() })
                TextButton(
                    onClick = { confirm_clear = true },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "改用默认签名", fontSize = 14.sp, color = colors.danger)
                }
            }
            Text(
                text = "可以用现成的 JKS / PKCS12 / BKS 文件,也可以在这里新建一个。它和口令一起存在 App 私有目录," +
                    "不会放进项目文件夹;卸载 App 或清除数据会删掉,新建的记得导出一份备份。" +
                    "换过签名的安装包不能覆盖安装,要先卸载旧版。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = colors.editor_hint,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp)
            )
        }
    }

    when (val request = editing) {
        is config_edit.text -> config_text_sheet(request.spec) { editing = null }
        else -> Unit
    }
    if (choosing_source) {
        config_choice_sheet(
            config_choice_spec(
                title = "签名文件",
                options = listOf("pick" to "从文件选择", "create" to "新建签名文件"),
                selected = "",
                on_select = { value ->
                    if (value == "create") creating = true else picker.launch(arrayOf("*/*"))
                }
            )
        ) {
            choosing_source = false
        }
    }
    if (creating) {
        config_create_keystore_sheet(
            project_name = File(project_root).name,
            on_created = { file, signing -> use_created(file, signing) },
            on_dismiss = { creating = false }
        )
    }
    if (confirm_clear) {
        AlertDialog(
            onDismissRequest = { confirm_clear = false },
            containerColor = colors.dialog_bg,
            shape = RoundedCornerShape(14.dp),
            title = {
                Text(
                    text = "改用默认签名",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.dialog_text
                )
            },
            text = {
                Text(
                    text = "清除后这个项目打包改用内置的默认签名。用现在的签名装过的 App,要先卸载才能装新打的包。",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = colors.dialog_text
                )
            },
            confirmButton = {
                TextButton(onClick = { clear() }) {
                    Text(text = "确定", fontSize = 14.sp, color = colors.dialog_clone_bg)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm_clear = false }) {
                    Text(text = "取消", fontSize = 14.sp, color = colors.dialog_hint)
                }
            }
        )
    }
}

private fun copy_picked_keystore(context: Context, uri: Uri): Pair<File, String>? = runCatching {
    val target = File(File(context.cacheDir, "signing-pick"), System.nanoTime().toString())
    target.parentFile?.mkdirs()
    val copied = context.contentResolver.openInputStream(uri)?.use { input ->
        target.outputStream().use { input.copyTo(it) }
    } ?: return null
    if (copied == 0L) {
        target.delete()
        return null
    }
    target to keystore_display_name(context.contentResolver, uri)
}.getOrNull()

private fun keystore_display_name(resolver: ContentResolver, uri: Uri): String {
    val name = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    val plain = name.substringAfterLast('/').substringAfterLast('\\').trim()
    return plain.ifEmpty { "签名文件" }.take(80)
}
