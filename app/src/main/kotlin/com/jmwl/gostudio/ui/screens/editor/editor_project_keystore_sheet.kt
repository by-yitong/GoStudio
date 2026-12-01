package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.project.create_signing_keystore
import com.jmwl.gostudio.project.default_keystore_name
import com.jmwl.gostudio.project.project_signing
import com.jmwl.gostudio.project.signing_keystore_request
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun config_create_keystore_sheet(
    project_name: String,
    on_created: (File, project_signing) -> Unit,
    on_dismiss: () -> Unit
) {
    var busy by remember { mutableStateOf(false) }
    config_sheet(on_dismiss = { if (!busy) on_dismiss() }) {
        config_create_keystore_body(
            project_name = project_name,
            on_created = on_created,
            on_dismiss = on_dismiss,
            on_busy = { busy = it }
        )
    }
}

@Composable
internal fun config_create_keystore_body(
    project_name: String,
    on_created: (File, project_signing) -> Unit,
    on_dismiss: () -> Unit,
    on_busy: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = app_theme_provider.colors
    var file_name by remember { mutableStateOf(default_keystore_name(project_name)) }
    var alias by remember { mutableStateOf("release") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val input_problem = when {
        file_name.trim().isEmpty() -> "请填写文件名"
        alias.isBlank() -> "请填写别名"
        password.isEmpty() -> "请填写口令"
        password != confirm -> "两次输入的口令不一样"
        else -> null
    }
    fun set_busy(value: Boolean) {
        busy = value
        on_busy(value)
    }
    fun create() {
        if (busy) return
        if (input_problem != null) {
            attempted = true
            return
        }
        set_busy(true)
        problem = null
        scope.launch {
            val target = File(File(context.cacheDir, "signing-pick"), System.nanoTime().toString())
            val failure = withContext(Dispatchers.IO) {
                create_signing_keystore(
                    target = target,
                    request = signing_keystore_request(alias = alias, common_name = project_name, password = password)
                )
            }
            set_busy(false)
            if (failure == null) {
                on_created(target, project_signing(file_name.trim(), alias.trim(), password, ""))
            } else {
                problem = failure
            }
        }
    }
    val shown_problem = problem ?: if (attempted) input_problem else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        config_sheet_title("新建签名文件")
        config_field(label = "文件名", value = file_name, on_value_change = { file_name = it })
        config_field(label = "别名", value = alias, on_value_change = { alias = it })
        config_field(
            label = "口令",
            value = password,
            on_value_change = { password = it },
            placeholder = "密钥库和密钥共用这一个口令",
            password = true
        )
        config_field(
            label = "确认口令",
            value = confirm,
            on_value_change = { confirm = it },
            password = true,
            on_done = { create() }
        )
        shown_problem?.let { message ->
            Text(text = message, fontSize = 12.sp, lineHeight = 17.sp, color = colors.danger)
        }
        Text(
            text = "在本机生成一把 2048 位 RSA 密钥,证书有效期 25 年。口令请记牢:签名文件或口令丢了," +
                "用它签过名的 App 就不能再覆盖安装。",
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = colors.dialog_hint
        )
        config_sheet_actions(
            on_cancel = { if (!busy) on_dismiss() },
            confirm_text = "创建",
            confirm_enabled = !busy && input_problem == null,
            on_confirm = { create() }
        )
    }
}
