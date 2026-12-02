package com.gostudio.git

import android.system.Os
import com.jmwl.gostudio.pluginapi.Secrets
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

enum class git_auth_method(val display_name: String) {
    NONE("匿名 / 不登录"),
    HTTPS_TOKEN("HTTPS Token"),
    HTTPS_PASSWORD("HTTPS 账号密码"),
    SSH_KEY("SSH 私钥"),
    GITHUB_OAUTH("GitHub OAuth"),
    SYSTEM("终端 Git 配置")
}

data class git_auth_config(
    val method: git_auth_method = git_auth_method.NONE,
    val host: String = "github.com",
    val username: String = "",
    val token: String = "",
    val password: String = "",
    val ssh_private_key: String = "",
    val ssh_passphrase: String = "",
    val oauth_client_id: String = "",
    val proxy: String = ""
) {
    val is_https: Boolean get() = method == git_auth_method.HTTPS_TOKEN ||
        method == git_auth_method.HTTPS_PASSWORD ||
        method == git_auth_method.GITHUB_OAUTH
}

data class github_device_prompt(
    val verification_uri: String,
    val user_code: String,
    val expires_in: Int
)

/** 凭据文件就位后的容器内路径(某项为 null 表示该方法不需要它)。 */
data class git_credential_paths(
    val https_askpass: String? = null,
    val ssh_key: String? = null,
    val ssh_askpass: String? = null
)

internal const val GIT_AUTH_CONFIG_KEY = "auth_config"
internal const val GIT_AUTH_CONTAINER_DIR = "/home/gostudio/.git-auth"
internal const val GIT_AUTH_LEGACY_PREFIX = "legacy."
internal const val GIT_AUTH_LEGACY_CONFIG_KEY = "legacy.git_auth_config"

/** 生成 HTTPS askpass 脚本内容：凭据以 base64 内嵌，仅当 git 提示的主机与配置一致时才回显用户名/密码，防止凭据泄露给其他主机。 */
internal fun askpass_script_content(host: String, username: String, password: String): String {
    val user = Base64.getEncoder().encodeToString(username.toByteArray(Charsets.UTF_8))
    val pass = Base64.getEncoder().encodeToString(password.toByteArray(Charsets.UTF_8))
    val expected_host = Base64.getEncoder().encodeToString(host.toByteArray(Charsets.UTF_8))
    return """#!/bin/sh
user_b64='$user'
pass_b64='$pass'
expected_host=${'$'}(printf '%s' '$expected_host' | base64 -d | tr 'A-Z' 'a-z')
prompt=${'$'}(printf '%s' "${'$'}1" | tr 'A-Z' 'a-z')
rest=""
case "${'$'}prompt" in
  *"'"*) rest="${'$'}{prompt#*\'}" ;;
  *"@"*) rest="${'$'}{prompt##*@}" ;;
  *) exit 1 ;;
esac
rest="${'$'}{rest%\': }"
case "${'$'}rest" in
  *"//"*)
    case "${'$'}rest" in
      "https://"*) rest="${'$'}{rest#https://}" ;;
      *) exit 1 ;;
    esac
    ;;
esac
case "${'$'}rest" in
  *"@"*) rest="${'$'}{rest##*@}" ;;
esac
case "${'$'}rest" in
  "${'$'}expected_host") ;;
  "${'$'}expected_host":*) ;;
  "${'$'}expected_host"/*) ;;
  *) exit 1 ;;
esac
case "${'$'}prompt" in
  *username*) printf '%s' "${'$'}user_b64" | base64 -d ;;
  *) printf '%s' "${'$'}pass_b64" | base64 -d ;;
esac
"""
}

/** 生成 SSH key 口令 askpass 脚本内容：被调用时输出 base64 解码后的口令。 */
internal fun ssh_askpass_script_content(passphrase: String): String {
    val encoded = Base64.getEncoder().encodeToString(passphrase.toByteArray(Charsets.UTF_8))
    return "#!/bin/sh\nprintf '%s' '$encoded' | base64 -d\n"
}

/** 按登录方式组装 git/ssh 认证环境变量；凭据只经 askpass 脚本与 GIT_SSH_COMMAND 提供，不进命令行。 */
internal fun authentication_environment(
    config: git_auth_config,
    paths: git_credential_paths?
): Map<String, String> {
    val environment = when (config.method) {
        git_auth_method.HTTPS_TOKEN,
        git_auth_method.HTTPS_PASSWORD,
        git_auth_method.GITHUB_OAUTH -> {
            val askpass = paths?.https_askpass
            if (askpass.isNullOrBlank()) emptyMap()
            else linkedMapOf(
                "GIT_ASKPASS" to askpass,
                "GIT_TERMINAL_PROMPT" to "0",
                "DISPLAY" to ":0"
            )
        }
        git_auth_method.SSH_KEY -> {
            val key = paths?.ssh_key
            if (key.isNullOrBlank()) emptyMap()
            else linkedMapOf(
                "GIT_SSH_COMMAND" to ssh_command(key),
                "GIT_TERMINAL_PROMPT" to "0"
            ).apply {
                val askpass = paths?.ssh_askpass
                if (!askpass.isNullOrBlank()) {
                    put("SSH_ASKPASS", askpass)
                    put("SSH_ASKPASS_REQUIRE", "force")
                    put("DISPLAY", ":0")
                }
            }
        }
        git_auth_method.NONE, git_auth_method.SYSTEM -> emptyMap()
    }
    return if (config.proxy.isBlank()) environment else proxy_environment(config.proxy) + environment
}

internal fun proxy_environment(proxy: String): Map<String, String> {
    val address = proxy.trim()
    return linkedMapOf(
        "HTTP_PROXY" to address,
        "HTTPS_PROXY" to address,
        "http_proxy" to address,
        "https_proxy" to address,
        "NO_PROXY" to "localhost,127.0.0.1",
        "no_proxy" to "localhost,127.0.0.1"
    )
}

internal fun git_proxy_problem(proxy: String): String? {
    val address = proxy.trim()
    if (address.isEmpty()) return null
    if (address.any { it.isWhitespace() }) return "代理地址里不能有空格"
    val scheme = address.substringBefore("://", "")
    if (scheme.isEmpty()) return "代理地址要以 http:// 或 socks5:// 开头"
    if (scheme != "http" && scheme != "https" && scheme != "socks5") return "只支持 http、https、socks5 三种代理"
    if (address.substringAfter("://").isBlank() || !address.substringAfter("://").contains(':')) return "代理地址要带端口，例如 http://127.0.0.1:7890"
    return null
}

internal fun ssh_command(key_path: String): String =
    "ssh -i '$key_path' -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new"

/** Git 登录配置的加密存取(经宿主 context.secrets,整个配置序列化成 JSON);首次加载时从 legacy.* 导入旧版凭据。 */
class git_secret_store(private val secrets: Secrets) {

    /** 读取登录配置；没有现成配置时把旧版 legacy.* 键迁移到新键并清掉旧键，返回迁移结果或默认配置。 */
    fun load(): git_auth_config {
        decode(secrets[GIT_AUTH_CONFIG_KEY])?.let { return it }
        val legacy_keys = secrets.keys().filter { it.startsWith(GIT_AUTH_LEGACY_PREFIX) }
        if (legacy_keys.isEmpty()) return git_auth_config()
        val migrated = decode(secrets[GIT_AUTH_LEGACY_CONFIG_KEY])
        if (migrated != null) secrets.set(GIT_AUTH_CONFIG_KEY, encode(migrated))
        legacy_keys.forEach { secrets.remove(it) }
        return migrated ?: git_auth_config()
    }

    fun save(config: git_auth_config) {
        secrets.set(GIT_AUTH_CONFIG_KEY, encode(config))
    }

    fun clear() {
        secrets.remove(GIT_AUTH_CONFIG_KEY)
    }

    /** 把配置序列化成 JSON 字符串，供 Secrets 存取。 */
    internal fun encode(config: git_auth_config): String = JSONObject().apply {
        put("method", config.method.name)
        put("host", config.host)
        put("username", config.username)
        put("token", config.token)
        put("password", config.password)
        put("ssh_private_key", config.ssh_private_key)
        put("ssh_passphrase", config.ssh_passphrase)
        put("oauth_client_id", config.oauth_client_id)
        put("proxy", config.proxy)
    }.toString()

    /** 从 JSON 字符串还原配置；内容为空、非法或登录方式未知时返回 null。 */
    internal fun decode(raw: String?): git_auth_config? {
        if (raw.isNullOrBlank()) return null
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val method = runCatching { git_auth_method.valueOf(json.optString("method")) }.getOrNull()
            ?: return null
        return git_auth_config(
            method = method,
            host = json.optString("host", "github.com").ifBlank { "github.com" },
            username = json.optString("username"),
            token = json.optString("token"),
            password = json.optString("password"),
            ssh_private_key = json.optString("ssh_private_key"),
            ssh_passphrase = json.optString("ssh_passphrase"),
            oauth_client_id = json.optString("oauth_client_id"),
            proxy = json.optString("proxy")
        )
    }
}

/**
 * 把凭据写成容器内可用的脚本 / 密钥文件:优先写到宿主的插件数据目录
 * (.git-auth/)并经 guestPath 换算;换算不出来就用 sh -c 在容器里
 * 写到固定路径 /home/gostudio/.git-auth/。
 */
class git_credential_files(
    private val auth_root: File,
    private val guest_path_of: (String) -> String?,
    private val run_in_container: suspend (String) -> Boolean,
    private val chmod: (String, Int) -> Unit = { path, mode ->
        runCatching { Os.chmod(path, mode) }
    }
) {

    /** 把当前登录方式的凭据落成限权 askpass 脚本与私钥文件,返回容器内路径;该方式无需凭据或写入失败时返回 null。 */
    suspend fun prepare(config: git_auth_config): git_credential_paths? = withContext(Dispatchers.IO) {
        auth_root.mkdirs()
        chmod(auth_root.absolutePath, 448)
        when (config.method) {
            git_auth_method.HTTPS_TOKEN,
            git_auth_method.HTTPS_PASSWORD,
            git_auth_method.GITHUB_OAUTH -> {
                val credential = when (config.method) {
                    git_auth_method.HTTPS_PASSWORD -> config.password
                    else -> config.token
                }
                if (config.username.isBlank() || credential.isBlank()) return@withContext null
                val script = askpass_script_content(
                    host = config.host.trim().lowercase().ifBlank { "github.com" },
                    username = config.username,
                    password = credential
                )
                git_credential_paths(
                    https_askpass = write_file("https-askpass.sh", script, 448)
                )
            }
            git_auth_method.SSH_KEY -> {
                if (config.ssh_private_key.isBlank()) return@withContext null
                val key = write_file("gostudio-git-key", config.ssh_private_key.trimEnd() + "\n", 384)
                    ?: return@withContext null
                val askpass = if (config.ssh_passphrase.isNotBlank()) {
                    write_file("ssh-askpass.sh", ssh_askpass_script_content(config.ssh_passphrase), 448)
                } else null
                git_credential_paths(ssh_key = key, ssh_askpass = askpass)
            }
            git_auth_method.NONE, git_auth_method.SYSTEM -> null
        }
    }

    suspend fun clear_runtime_credentials() {
        withContext(Dispatchers.IO) {
            runCatching {
                auth_root.listFiles()?.forEach { file ->
                    if (file.isFile) {
                        file.writeText("")
                        file.delete()
                    }
                }
            }
        }
        runCatching { run_in_container("rm -rf ${shell_quote(GIT_AUTH_CONTAINER_DIR)}") }
    }

    /** 写单个凭据文件:宿主路径能换算成容器路径就直写,否则把内容 base64 后经 sh -c 写进容器固定目录;失败返回 null。 */
    private suspend fun write_file(name: String, content: String, mode: Int): String? {
        val host_file = File(auth_root, name)
        val guest = guest_path_of(host_file.absolutePath)
        return if (guest != null) {
            runCatching {
                host_file.writeText(content)
                chmod(host_file.absolutePath, mode)
            }.getOrNull() ?: return null
            guest
        } else {
            val guest_dir = "$GIT_AUTH_CONTAINER_DIR"
            val guest_file = "$guest_dir/$name"
            val encoded = Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8))
            val mode_text = "0%03o".format(mode)
            val command = "mkdir -p ${shell_quote(guest_dir)} && printf '%s' ${shell_quote(encoded)} " +
                "| base64 -d > ${shell_quote(guest_file)} && chmod $mode_text ${shell_quote(guest_file)}"
            if (run_in_container(command)) guest_file else null
        }
    }
}

class git_auth_manager(
    private val store: git_secret_store,
    private val credential_files: git_credential_files,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val main_dispatcher: CoroutineDispatcher = Dispatchers.Main
) {

    private val oauth_scopes = "repo read:org gist workflow"

    fun load(): git_auth_config = store.load()

    suspend fun save(config: git_auth_config) {
        store.save(config)
        credential_files.clear_runtime_credentials()
    }

    suspend fun clear() {
        store.clear()
        credential_files.clear_runtime_credentials()
    }

    /**
     * 为容器内的 git 准备认证环境。凭据只写入 0600 权限的临时 askpass 脚本，
     * 不拼进 git 命令，避免 URL、进程参数或日志泄露 Token/密码。
     */
    suspend fun authentication_environment(config: git_auth_config = load()): Map<String, String> =
        authentication_environment(config, credential_files.prepare(config))

    suspend fun ssh_command(config: git_auth_config): String {
        if (config.ssh_private_key.isBlank()) return "ssh"
        val paths = credential_files.prepare(config)
        val key = paths?.ssh_key ?: return "ssh"
        return ssh_command(key)
    }

    fun valid(config: git_auth_config): Boolean = when (config.method) {
        git_auth_method.NONE, git_auth_method.SYSTEM -> true
        git_auth_method.HTTPS_TOKEN, git_auth_method.GITHUB_OAUTH ->
            config.username.isNotBlank() && config.token.isNotBlank()
        git_auth_method.HTTPS_PASSWORD ->
            config.username.isNotBlank() && config.password.isNotBlank()
        git_auth_method.SSH_KEY -> config.ssh_private_key.isNotBlank()
    }

    suspend fun login_with_github_device(
        client_id: String,
        on_prompt: suspend (github_device_prompt) -> Unit
    ): Result<git_auth_config> = withContext(Dispatchers.IO) {
        runCatching {
            require(client_id.isNotBlank()) { "OAuth Client ID 不能为空" }
            val code_response = post_form(
                url = "https://github.com/login/device/code",
                form = mapOf(
                    "client_id" to client_id.trim(),
                    "scope" to oauth_scopes
                )
            )
            val device_code = code_response["device_code"]
                ?: throw IllegalStateException(device_error(code_response))
            val user_code = code_response["user_code"]
                ?: throw IllegalStateException("GitHub 未返回设备码")
            val verification_uri = code_response["verification_uri"]
                ?: throw IllegalStateException("GitHub 未返回验证地址")
            val interval = code_response["interval"]?.toIntOrNull()?.coerceAtLeast(1) ?: 5
            val expires_in = code_response["expires_in"]?.toIntOrNull() ?: 900
            withContext(main_dispatcher) {
                on_prompt(github_device_prompt(verification_uri, user_code, expires_in))
            }

            val deadline = System.currentTimeMillis() + expires_in * 1000L
            while (System.currentTimeMillis() < deadline) {
                delay(interval * 1000L)
                val token_response = post_form(
                    url = "https://github.com/login/oauth/access_token",
                    form = mapOf(
                        "client_id" to client_id.trim(),
                        "device_code" to device_code,
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"
                    )
                )
                val token = token_response["access_token"]
                if (!token.isNullOrBlank()) {
                    return@runCatching git_auth_config(
                        method = git_auth_method.GITHUB_OAUTH,
                        host = "github.com",
                        username = github_username(token).getOrDefault("github-user"),
                        token = token,
                        oauth_client_id = client_id.trim()
                    )
                }
                when (token_response["error"]) {
                    null -> throw IllegalStateException("GitHub OAuth 响应格式错误")
                    "authorization_pending" -> Unit
                    "slow_down" -> delay(interval * 1000L)
                    "expired_token" -> throw IllegalStateException("设备码已过期，请重新登录")
                    "access_denied" -> throw IllegalStateException("已取消 GitHub 授权")
                    else -> throw IllegalStateException(device_error(token_response))
                }
            }
            throw IllegalStateException("GitHub OAuth 登录超时")
        }
    }

    suspend fun github_username(token: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(token.isNotBlank()) { "Token 不能为空" }
            val request = Request.Builder()
                .url("https://api.github.com/user")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                require(response.isSuccessful) {
                    "GitHub 返回 ${response.code}${if (body.isBlank()) "" else ": ${body.take(200)}"}"
                }
                val map = JSONObject(body)
                val login = map.optString("login")
                if (login.isBlank()) throw IllegalStateException("GitHub 未返回用户名")
                login
            }
        }
    }

    private suspend fun post_form(url: String, form: Map<String, String>): Map<String, String> {
        val builder = FormBody.Builder()
        form.forEach { (key, value) -> builder.add(key, value) }
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(builder.build())
            .build()
        return client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            require(response.isSuccessful) { "GitHub 返回 ${response.code}" }
            val json = JSONObject(body)
            val result = linkedMapOf<String, String>()
            json.keys().forEach { key -> result[key] = json.optString(key) }
            result
        }
    }

    private fun device_error(response: Map<String, String>): String =
        response["error_description"] ?: response["error"] ?: "GitHub OAuth 登录失败"
}
