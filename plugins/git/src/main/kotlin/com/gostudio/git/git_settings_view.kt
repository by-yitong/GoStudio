package com.gostudio.git

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_colors
import com.jmwl.gostudio.ui.theme.app_text_field
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun git_settings_view(
    scope: UiScope,
    context: PluginContext,
    auth: git_auth_manager,
    manager: git_manager
) {
    val activity = LocalContext.current
    val coroutine_scope = rememberCoroutineScope()
    val colors = app_theme_provider.colors
    var config by remember { mutableStateOf(auth.load()) }
    var test_url by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var oauth_running by remember { mutableStateOf(false) }
    var device_prompt by remember { mutableStateOf<github_device_prompt?>(null) }
    var token_visible by remember { mutableStateOf(false) }
    var password_visible by remember { mutableStateOf(false) }
    var key_visible by remember { mutableStateOf(false) }
    var passphrase_visible by remember { mutableStateOf(false) }

    val key_launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                config = config.copy(
                    ssh_private_key = activity.contentResolver.openInputStream(uri)?.use {
                        it.readBytes().decodeToString()
                    }.orEmpty(),
                    method = git_auth_method.SSH_KEY
                )
                message = "SSH 私钥已导入"
            }.onFailure { message = "私钥读取失败：${it.message}" }
        }
    }

    fun open_url(url: String) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { message = "请手动打开：$url" }
    }

    fun start_oauth() {
        if (oauth_running) return
        oauth_running = true
        message = "正在请求 GitHub 设备码..."
        coroutine_scope.launch {
            auth.login_with_github_device(config.oauth_client_id) { prompt ->
                withContext(Dispatchers.Main) {
                    device_prompt = prompt
                    message = "请在 GitHub 页面输入 ${prompt.user_code}"
                    open_url(prompt.verification_uri)
                }
            }.onSuccess { logged_in ->
                device_prompt = null
                auth.save(logged_in)
                config = logged_in
                message = "GitHub OAuth 登录成功：${logged_in.username}"
            }.onFailure { error ->
                device_prompt = null
                message = error.message ?: "GitHub OAuth 登录失败"
            }
            oauth_running = false
        }
    }

    fun test() {
        if (testing) return
        testing = true
        message = "正在测试 Git 登录..."
        coroutine_scope.launch {
            val result = manager.test_authentication(config, test_url)
            message = result.second.ifBlank { if (result.first) "认证成功" else "认证失败" }
            testing = false
        }
    }

    LaunchedEffect(Unit) { scope.setTitle("Git 登录") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
            Text(
                "登录后可克隆、拉取、推送私有仓库。凭据使用系统加密存储保存，Git 命令日志不显示密码。",
                fontSize = 13.sp,
                color = colors.subtitle
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                git_auth_method.entries.forEach { method ->
                    selectable_auth_card(
                        title = method.display_name,
                        description = auth_description(method),
                        selected = config.method == method,
                        colors = colors,
                        onClick = { config = config.copy(method = method) }
                    )
                }
            }

            git_setting_card(colors) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("登录信息", color = colors.card_text_title, fontSize = 16.sp)
                    if (config.method != git_auth_method.NONE) {
                        git_field(
                            value = config.host,
                            on_value_change = { config = config.copy(host = it) },
                            label = "Git 服务器",
                            placeholder = "github.com",
                            colors = colors
                        )
                    }

                    when (config.method) {
                        git_auth_method.HTTPS_TOKEN, git_auth_method.GITHUB_OAUTH -> {
                            git_field(config.username, { config = config.copy(username = it) }, "用户名", "GitHub 用户名", colors)
                            git_field(
                                config.token,
                                { config = config.copy(token = it) },
                                if (config.method == git_auth_method.GITHUB_OAUTH) "OAuth Token" else "Personal Access Token",
                                "ghp_ / github_pat_...",
                                colors,
                                secret = !token_visible,
                                trailing = {
                                    IconButton(onClick = { token_visible = !token_visible }) {
                                        git_icon(
                                            if (token_visible) "VisibilityOff" else "Visibility",
                                            colors.dialog_hint,
                                            24.dp
                                        )
                                    }
                                }
                            )
                        }
                        git_auth_method.HTTPS_PASSWORD -> {
                            git_field(config.username, { config = config.copy(username = it) }, "用户名", "Git 用户名", colors)
                            git_field(
                                config.password,
                                { config = config.copy(password = it) },
                                "密码 / Token",
                                "密码或访问令牌",
                                colors,
                                secret = !password_visible,
                                trailing = {
                                    IconButton(onClick = { password_visible = !password_visible }) {
                                        git_icon(
                                            if (password_visible) "VisibilityOff" else "Visibility",
                                            colors.dialog_hint,
                                            24.dp
                                        )
                                    }
                                }
                            )
                        }
                        git_auth_method.SSH_KEY -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { key_launcher.launch(arrayOf("*/*")) }) { Text("导入私钥") }
                                OutlinedButton(onClick = { key_visible = !key_visible }) {
                                    Text(if (key_visible) "隐藏" else "查看")
                                }
                            }
                            app_text_field(
                                value = config.ssh_private_key,
                                onValueChange = { config = config.copy(ssh_private_key = it) },
                                label = { Text("OpenSSH 私钥") },
                                placeholder = { Text("-----BEGIN OPENSSH PRIVATE KEY-----") },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp),
                                visualTransformation = if (key_visible) VisualTransformation.None else PasswordVisualTransformation(),
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                            git_field(
                                config.ssh_passphrase,
                                { config = config.copy(ssh_passphrase = it) },
                                "私钥口令（可选）",
                                "encrypted key passphrase",
                                colors,
                                secret = !passphrase_visible,
                                trailing = {
                                    IconButton(onClick = { passphrase_visible = !passphrase_visible }) {
                                        git_icon(
                                            if (passphrase_visible) "VisibilityOff" else "Visibility",
                                            colors.dialog_hint,
                                            24.dp
                                        )
                                    }
                                }
                            )
                        }
                        git_auth_method.GITHUB_OAUTH -> {
                            git_field(
                                config.oauth_client_id,
                                { config = config.copy(oauth_client_id = it) },
                                "OAuth Client ID",
                                "GitHub OAuth App 的 Client ID",
                                colors
                            )
                            Button(enabled = !oauth_running, onClick = ::start_oauth) {
                                Text(if (oauth_running) "等待授权..." else "设备码登录 GitHub")
                            }
                            Text(
                                "在 GitHub 创建 OAuth App 时启用 Device Flow，然后填入它的 Client ID。",
                                fontSize = 12.sp,
                                color = colors.subtitle
                            )
                            device_prompt?.let { prompt ->
                                Text(
                                    "打开 ${prompt.verification_uri}，输入 ${prompt.user_code}",
                                    fontSize = 13.sp,
                                    color = colors.title_highlight
                                )
                            }
                        }
                        else -> Unit
                    }
                }
            }

            git_setting_card(colors) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("代理", color = colors.card_text_title, fontSize = 16.sp)
                    git_field(
                        config.proxy,
                        { config = config.copy(proxy = it) },
                        "代理地址（可选）",
                        "http://127.0.0.1:7890",
                        colors
                    )
                    val proxy_problem = git_proxy_problem(config.proxy)
                    Text(
                        proxy_problem
                            ?: "手机连不上 GitHub 时填这里：先在手机上运行代理应用，再填它的地址和端口。克隆、拉取、推送、取分支列表都会走这个代理；留空不使用。",
                        fontSize = 12.sp,
                        color = if (proxy_problem == null) colors.subtitle else colors.danger
                    )
                }
            }

            if (config.method == git_auth_method.NONE ||
                config.method == git_auth_method.SYSTEM ||
                config.method == git_auth_method.HTTPS_PASSWORD
            ) {
                git_setting_card(colors) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("认证测试", color = colors.card_text_title, fontSize = 16.sp)
                        git_field(test_url, { test_url = it }, "测试仓库地址", "https://github.com/owner/private-repo.git", colors)
                        Button(enabled = !testing, onClick = ::test) { Text(if (testing) "测试中..." else "测试登录") }
                    }
                }
            } else {
                Button(enabled = !testing, onClick = ::test, modifier = Modifier.fillMaxWidth()) {
                    Text(if (testing) "测试中..." else "测试登录")
                }
            }

            if (message.isNotBlank()) {
                Text(message, fontSize = 13.sp, color = colors.title_highlight)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    enabled = auth.valid(config) && git_proxy_problem(config.proxy) == null,
                    onClick = {
                        coroutine_scope.launch {
                            auth.save(config)
                            message = "Git 登录配置已保存"
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("保存") }
                OutlinedButton(
                    onClick = {
                        coroutine_scope.launch {
                            auth.clear()
                            config = git_auth_config()
                            test_url = ""
                            message = "已退出 Git 登录"
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("退出登录") }
            }
    }
}

private fun auth_description(method: git_auth_method): String = when (method) {
    git_auth_method.NONE -> "匿名访问公开仓库"
    git_auth_method.HTTPS_TOKEN -> "GitHub/Gitee/GitLab PAT，推荐用于私有仓库"
    git_auth_method.HTTPS_PASSWORD -> "HTTPS Basic 认证（GitHub 已不支持账号密码，请用 Token）"
    git_auth_method.SSH_KEY -> "OpenSSH 私钥，支持口令；适合 push/pull"
    git_auth_method.GITHUB_OAUTH -> "GitHub 设备码授权，需要 OAuth App Client ID"
    git_auth_method.SYSTEM -> "复用终端 ~/.gitconfig、credential helper 与默认 SSH Key"
}

@Composable
private fun git_setting_card(colors: app_colors, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.card_bg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun git_field(
    value: String,
    on_value_change: (String) -> Unit,
    label: String,
    placeholder: String,
    colors: app_colors,
    secret: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    app_text_field(
        value = value,
        onValueChange = on_value_change,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri),
        trailingIcon = trailing,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun selectable_auth_card(
    title: String,
    description: String,
    selected: Boolean,
    colors: app_colors,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.card_pressed else colors.card_bg,
        border = if (selected) BorderStroke(1.dp, colors.title_highlight) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = onClick)
            Column(Modifier.padding(start = 4.dp)) {
                Text(title, fontSize = 15.sp, color = colors.card_text_title)
                Text(description, fontSize = 12.sp, color = colors.subtitle)
            }
        }
    }
}
