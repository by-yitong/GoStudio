package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.Secrets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

private class fake_secrets : Secrets {
    private val values = linkedMapOf<String, String>()
    override fun get(key: String): String? = values[key]
    override fun set(key: String, value: String) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
    override fun keys(): Set<String> = values.keys.toSet()
}

private fun fake_client(
    code: Int,
    body: String,
    threads: MutableList<String>? = null
): OkHttpClient = OkHttpClient.Builder()
    .addInterceptor { chain ->
        threads?.add(Thread.currentThread().name)
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .body(body.toResponseBody(null))
            .build()
    }
    .build()

class git_auth_manager_test {

    private fun new_store(): git_secret_store = git_secret_store(fake_secrets())

    private fun new_files(
        auth_root: File,
        guest_path_of: (String) -> String? = { null },
        container_commands: MutableList<String> = mutableListOf()
    ): git_credential_files = git_credential_files(
        auth_root = auth_root,
        guest_path_of = guest_path_of,
        run_in_container = { command ->
            container_commands.add(command)
            true
        }
    )

    private fun b64(value: String): String =
        Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    @Test
    fun `https token environment points to askpass script`() {
        val env = authentication_environment(
            git_auth_config(method = git_auth_method.HTTPS_TOKEN, username = "u", token = "t"),
            git_credential_paths(https_askpass = "/guest/https-askpass.sh")
        )
        assertThat(env.keys).containsExactly("GIT_ASKPASS", "GIT_TERMINAL_PROMPT", "DISPLAY").inOrder()
        assertThat(env["GIT_ASKPASS"]).isEqualTo("/guest/https-askpass.sh")
        assertThat(env["GIT_TERMINAL_PROMPT"]).isEqualTo("0")
        assertThat(env["DISPLAY"]).isEqualTo(":0")
    }

    @Test
    fun `https environment is empty when credential files are missing`() {
        val config = git_auth_config(method = git_auth_method.HTTPS_TOKEN, username = "u", token = "t")
        assertThat(authentication_environment(config, null)).isEmpty()
        assertThat(authentication_environment(config, git_credential_paths())).isEmpty()
    }

    @Test
    fun `ssh environment embeds key path and optional askpass`() {
        val base = authentication_environment(
            git_auth_config(method = git_auth_method.SSH_KEY, ssh_private_key = "KEY"),
            git_credential_paths(ssh_key = "/guest/gostudio-git-key")
        )
        assertThat(base.keys).containsExactly("GIT_SSH_COMMAND", "GIT_TERMINAL_PROMPT").inOrder()
        assertThat(base["GIT_SSH_COMMAND"]).isEqualTo(ssh_command("/guest/gostudio-git-key"))

        val with_passphrase = authentication_environment(
            git_auth_config(method = git_auth_method.SSH_KEY, ssh_private_key = "KEY", ssh_passphrase = "pp"),
            git_credential_paths(ssh_key = "/guest/gostudio-git-key", ssh_askpass = "/guest/ssh-askpass.sh")
        )
        assertThat(with_passphrase.keys).containsExactly(
            "GIT_SSH_COMMAND", "GIT_TERMINAL_PROMPT", "SSH_ASKPASS", "SSH_ASKPASS_REQUIRE", "DISPLAY"
        ).inOrder()
        assertThat(with_passphrase["SSH_ASKPASS"]).isEqualTo("/guest/ssh-askpass.sh")
        assertThat(with_passphrase["SSH_ASKPASS_REQUIRE"]).isEqualTo("force")
    }

    @Test
    fun `ssh environment is empty without key file`() {
        val env = authentication_environment(
            git_auth_config(method = git_auth_method.SSH_KEY, ssh_private_key = "KEY"),
            null
        )
        assertThat(env).isEmpty()
    }

    @Test
    fun `none and system methods need no environment`() {
        assertThat(authentication_environment(git_auth_config(), null)).isEmpty()
        assertThat(
            authentication_environment(
                git_auth_config(method = git_auth_method.SYSTEM),
                git_credential_paths(https_askpass = "/x")
            )
        ).isEmpty()
    }

    @Test
    fun `askpass script embeds base64 credentials and lowercase guard`() {
        val script = askpass_script_content(host = "github.com", username = "alice", password = "s3cret")
        assertThat(script).startsWith("#!/bin/sh")
        assertThat(script).contains("user_b64='${b64("alice")}'")
        assertThat(script).contains("pass_b64='${b64("s3cret")}'")
        assertThat(script)
            .contains("expected_host=\$(printf '%s' '${b64("github.com")}' | base64 -d | tr 'A-Z' 'a-z')")
        assertThat(script).contains("prompt=\$(printf '%s' \"\$1\" | tr 'A-Z' 'a-z')")
        assertThat(script).contains("\"\$expected_host\":*")
        assertThat(script).contains("\"\$expected_host\"/*")
        assertThat(script).contains("rest=\"\${rest#https://}\"")
        assertThat(script).contains("*) exit 1 ;;")
        assertThat(script).contains("*username*) printf '%s' \"\$user_b64\" | base64 -d ;;")
    }

    @Test
    fun `askpass script has no unassigned shell variables`() {
        val script = askpass_script_content(host = "github.com", username = "alice", password = "s3cret")
        val assigned = setOf("prompt", "rest", "expected_host", "user_b64", "pass_b64")
        val referenced = Regex("\\\$([A-Za-z_][A-Za-z0-9_]*)").findAll(script)
            .map { it.groupValues[1] }
            .toSet()
        assertThat(referenced - assigned).isEmpty()
        assertThat(script).contains("expected_host=\$(")
        assertThat(script).contains("user_b64='")
        assertThat(script).contains("pass_b64='")
        assertThat(script).contains("rest=\"\"")
    }

    @Test
    fun `askpass script answers matching prompts via sh`() {
        val script = askpass_script_content(host = "github.com", username = "alice", password = "s3cret")
        val dir = Files.createTempDirectory("git-askpass").toFile()
        val file = File(dir, "https-askpass.sh")
        file.writeText(script)
        try {
            fun run(prompt: String): Pair<Int, String> {
                val process = ProcessBuilder("/bin/sh", file.absolutePath, prompt).start()
                val code = process.waitFor()
                val out = process.inputStream.readBytes().decodeToString()
                return code to out
            }
            assertThat(run("Username for 'https://github.com': ")).isEqualTo(0 to "alice")
            assertThat(run("Password for 'https://alice@github.com': ")).isEqualTo(0 to "s3cret")
            assertThat(run("Password for 'https://GitHub.com/owner/repo': ")).isEqualTo(0 to "s3cret")
            assertThat(run("Password for 'https://github.com:8443/owner/repo': ")).isEqualTo(0 to "s3cret")
            assertThat(run("git@github.com:owner/repo")).isEqualTo(0 to "s3cret")
        } finally {
            file.delete()
            dir.delete()
        }
    }

    @Test
    fun `askpass script rejects spoofed hosts and plain http via sh`() {
        val script = askpass_script_content(host = "github.com", username = "alice", password = "s3cret")
        val dir = Files.createTempDirectory("git-askpass").toFile()
        val file = File(dir, "https-askpass.sh")
        file.writeText(script)
        try {
            fun exits_nonzero(prompt: String) {
                val process = ProcessBuilder("/bin/sh", file.absolutePath, prompt).start()
                assertThat(process.waitFor()).isNotEqualTo(0)
                assertThat(process.inputStream.readBytes().decodeToString()).isEmpty()
            }
            exits_nonzero("Username for 'https://github.com.evil.example/repo': ")
            exits_nonzero("Username for 'https://evil.example/github.com/repo': ")
            exits_nonzero("Password for 'http://github.com/repo': ")
            exits_nonzero("git@github.com.evil.example:owner/repo")
            exits_nonzero("https://github.com.invalid/")
        } finally {
            file.delete()
            dir.delete()
        }
    }

    @Test
    fun `ssh askpass script embeds base64 passphrase`() {
        val script = ssh_askpass_script_content("phrase")
        assertThat(script).isEqualTo("#!/bin/sh\nprintf '%s' '${b64("phrase")}' | base64 -d\n")
    }

    @Test
    fun `secret store roundtrips config through encrypted storage`() {
        val store = new_store()
        assertThat(store.load()).isEqualTo(git_auth_config())
        val config = git_auth_config(
            method = git_auth_method.SSH_KEY,
            host = "gitlab.com",
            username = "u",
            token = "t",
            password = "p",
            ssh_private_key = "KEY\nLINE",
            ssh_passphrase = "pp",
            oauth_client_id = "cid"
        )
        store.save(config)
        assertThat(store.load()).isEqualTo(config)
        store.clear()
        assertThat(store.load()).isEqualTo(git_auth_config())
    }

    @Test
    fun `secret store tolerates broken payload`() {
        val secrets = fake_secrets()
        secrets.set(GIT_AUTH_CONFIG_KEY, "{not json")
        assertThat(git_secret_store(secrets).load()).isEqualTo(git_auth_config())
        secrets.set(GIT_AUTH_CONFIG_KEY, """{"method":"NO_SUCH_METHOD"}""")
        assertThat(git_secret_store(secrets).load()).isEqualTo(git_auth_config())
        assertThat(git_secret_store(fake_secrets()).load()).isEqualTo(git_auth_config())
    }

    @Test
    fun `load imports legacy config once and deletes legacy keys`() {
        val secrets = fake_secrets()
        val legacy_config = """{"method":"HTTPS_TOKEN","host":"github.com","username":"alice","token":"ghp_old"}"""
        secrets.set(GIT_AUTH_LEGACY_CONFIG_KEY, legacy_config)
        secrets.set("legacy.some_flag", "true")
        secrets.set("legacy.count", "42")
        val store = git_secret_store(secrets)
        assertThat(store.load()).isEqualTo(
            git_auth_config(
                method = git_auth_method.HTTPS_TOKEN,
                host = "github.com",
                username = "alice",
                token = "ghp_old"
            )
        )
        assertThat(secrets[GIT_AUTH_CONFIG_KEY]).isEqualTo(store.encode(store.load()))
        assertThat(secrets.keys().none { it.startsWith(GIT_AUTH_LEGACY_PREFIX) }).isTrue()
    }

    @Test
    fun `load keeps legacy keys when new config already exists`() {
        val secrets = fake_secrets()
        val current = git_auth_config(method = git_auth_method.SSH_KEY, ssh_private_key = "KEY")
        val store = git_secret_store(secrets)
        store.save(current)
        secrets.set(GIT_AUTH_LEGACY_CONFIG_KEY, """{"method":"HTTPS_TOKEN","token":"old"}""")
        assertThat(store.load()).isEqualTo(current)
        assertThat(secrets[GIT_AUTH_LEGACY_CONFIG_KEY]).isEqualTo("""{"method":"HTTPS_TOKEN","token":"old"}""")
    }

    @Test
    fun `load falls back to defaults and clears legacy on broken json`() {
        val secrets = fake_secrets()
        secrets.set(GIT_AUTH_LEGACY_CONFIG_KEY, "{not json")
        secrets.set("legacy.other", "x")
        val store = git_secret_store(secrets)
        assertThat(store.load()).isEqualTo(git_auth_config())
        assertThat(secrets.keys().none { it.startsWith(GIT_AUTH_LEGACY_PREFIX) }).isTrue()
    }

    @Test
    fun `load returns defaults when nothing stored`() {
        assertThat(git_secret_store(fake_secrets()).load()).isEqualTo(git_auth_config())
    }

    @Test
    fun `valid checks required fields per method`() {
        val auth = git_auth_manager(new_store(), new_files(Files.createTempDirectory("git-auth").toFile()))
        assertThat(auth.valid(git_auth_config())).isTrue()
        assertThat(auth.valid(git_auth_config(method = git_auth_method.SYSTEM))).isTrue()
        assertThat(
            auth.valid(git_auth_config(method = git_auth_method.HTTPS_TOKEN, username = "u", token = "t"))
        ).isTrue()
        assertThat(
            auth.valid(git_auth_config(method = git_auth_method.HTTPS_TOKEN, username = "", token = "t"))
        ).isFalse()
        assertThat(
            auth.valid(git_auth_config(method = git_auth_method.HTTPS_PASSWORD, username = "u", password = "p"))
        ).isTrue()
        assertThat(
            auth.valid(git_auth_config(method = git_auth_method.SSH_KEY, ssh_private_key = "KEY"))
        ).isTrue()
        assertThat(auth.valid(git_auth_config(method = git_auth_method.SSH_KEY))).isFalse()
    }

    @Test
    fun `credential files use restrictive permissions`() = runBlocking {
        val auth_root = Files.createTempDirectory("git-auth").toFile()
        val chmod_calls = mutableMapOf<String, Int>()
        val files = git_credential_files(
            auth_root = auth_root,
            guest_path_of = { path ->
                if (path.startsWith(auth_root.absolutePath))
                    "/home/gostudio/plugin-data/com.gostudio.git/.git-auth" + path.removePrefix(auth_root.absolutePath)
                else null
            },
            run_in_container = { true },
            chmod = { path, mode -> chmod_calls[File(path).name] = mode }
        )
        files.prepare(
            git_auth_config(
                method = git_auth_method.SSH_KEY,
                ssh_private_key = "KEY",
                ssh_passphrase = "pp"
            )
        )
        assertThat(chmod_calls[auth_root.name]).isEqualTo(448)
        assertThat(chmod_calls["gostudio-git-key"]).isEqualTo(384)
        assertThat(chmod_calls["ssh-askpass.sh"]).isEqualTo(448)
        assertThat(File(auth_root, "gostudio-git-key").readText()).isEqualTo("KEY\n")
    }

    @Test
    fun `credential files write host side and map to guest path`() = runBlocking {
        val auth_root = Files.createTempDirectory("git-auth").toFile()
        val guest_prefix = "/home/gostudio/plugin-data/com.gostudio.git/.git-auth"
        val files = new_files(auth_root, guest_path_of = { path ->
            if (path.startsWith(auth_root.absolutePath)) guest_prefix + path.removePrefix(auth_root.absolutePath)
            else null
        })
        val paths = files.prepare(
            git_auth_config(method = git_auth_method.HTTPS_TOKEN, username = "u", token = "t")
        )
        val script = File(auth_root, "https-askpass.sh")
        assertThat(script.isFile).isTrue()
        assertThat(script.readText()).isEqualTo(askpass_script_content("github.com", "u", "t"))
        assertThat(paths?.https_askpass).isEqualTo("$guest_prefix/https-askpass.sh")
    }

    @Test
    fun `credential files fall back to container writer when guest path unavailable`() = runBlocking {
        val auth_root = Files.createTempDirectory("git-auth").toFile()
        val commands = mutableListOf<String>()
        val files = new_files(auth_root, container_commands = commands)
        val paths = files.prepare(
            git_auth_config(method = git_auth_method.HTTPS_PASSWORD, username = "u", password = "p")
        )
        assertThat(paths?.https_askpass).isEqualTo("$GIT_AUTH_CONTAINER_DIR/https-askpass.sh")
        assertThat(commands).hasSize(1)
        assertThat(commands[0]).contains("mkdir -p")
        assertThat(commands[0]).contains("base64 -d")
        assertThat(commands[0]).contains("chmod 0700")
        assertThat(commands[0]).contains(b64(askpass_script_content("github.com", "u", "p")))
    }

    @Test
    fun `https prepare skips when username or credential blank`() = runBlocking {
        val auth_root = Files.createTempDirectory("git-auth").toFile()
        val files = new_files(auth_root)
        assertThat(
            files.prepare(git_auth_config(method = git_auth_method.HTTPS_TOKEN, username = "", token = "t"))
        ).isNull()
        assertThat(
            files.prepare(git_auth_config(method = git_auth_method.HTTPS_TOKEN, username = "u", token = ""))
        ).isNull()
        assertThat(
            files.prepare(git_auth_config(method = git_auth_method.NONE))
        ).isNull()
    }

    @Test
    fun `clear runtime credentials deletes host files and container dir`() = runBlocking {
        val auth_root = Files.createTempDirectory("git-auth").toFile()
        File(auth_root, "https-askpass.sh").writeText("x")
        File(auth_root, "gostudio-git-key").writeText("k")
        val commands = mutableListOf<String>()
        val files = new_files(auth_root, container_commands = commands)
        files.clear_runtime_credentials()
        assertThat(auth_root.listFiles().orEmpty()).isEmpty()
        assertThat(commands).contains("rm -rf /home/gostudio/.git-auth")
    }

    @Test
    fun `manager environment composes prepare output for https token`() = runBlocking {
        val auth_root = Files.createTempDirectory("git-auth").toFile()
        val guest_prefix = "/home/gostudio/plugin-data/com.gostudio.git/.git-auth"
        val files = git_credential_files(
            auth_root = auth_root,
            guest_path_of = { path ->
                if (path.startsWith(auth_root.absolutePath)) guest_prefix + path.removePrefix(auth_root.absolutePath)
                else null
            },
            run_in_container = { true }
        )
        val auth = git_auth_manager(new_store(), files)
        val env = auth.authentication_environment(
            git_auth_config(method = git_auth_method.HTTPS_TOKEN, username = "u", token = "t")
        )
        assertThat(env["GIT_ASKPASS"]).isEqualTo("$guest_prefix/https-askpass.sh")
    }

    @Test
    fun `github username reads login off the calling thread`() = runBlocking {
        val threads = mutableListOf<String>()
        val auth = git_auth_manager(
            new_store(),
            new_files(Files.createTempDirectory("git-auth").toFile()),
            client = fake_client(200, """{"login":"octo"}""", threads)
        )
        val result = auth.github_username("tok")
        assertThat(result.getOrThrow()).isEqualTo("octo")
        assertThat(threads).hasSize(1)
        assertThat(threads.single()).isNotEqualTo(Thread.currentThread().name)
    }

    @Test
    fun `github username reports http failure with code`() = runBlocking {
        val auth = git_auth_manager(
            new_store(),
            new_files(Files.createTempDirectory("git-auth").toFile()),
            client = fake_client(401, "bad credentials")
        )
        val result = auth.github_username("tok")
        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).contains("GitHub 返回 401")
    }

    @Test
    fun `github username rejects blank token without network`() = runBlocking {
        val threads = mutableListOf<String>()
        val auth = git_auth_manager(
            new_store(),
            new_files(Files.createTempDirectory("git-auth").toFile()),
            client = fake_client(200, "{}", threads)
        )
        val result = auth.github_username(" ")
        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).isEqualTo("Token 不能为空")
        assertThat(threads).isEmpty()
    }

    @Test
    fun `device login exchanges code and builds oauth config`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                val body = when {
                    path.endsWith("/device/code") ->
                        """{"device_code":"dc1","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device","interval":"0","expires_in":"60"}"""
                    path.endsWith("/oauth/access_token") ->
                        """{"access_token":"tok1","token_type":"bearer"}"""
                    else -> """{"login":"octo"}"""
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("test")
                    .body(body.toResponseBody(null))
                    .build()
            }
            .build()
        val auth = git_auth_manager(
            new_store(),
            new_files(Files.createTempDirectory("git-auth").toFile()),
            client = client,
            main_dispatcher = Dispatchers.Unconfined
        )
        val prompts = mutableListOf<github_device_prompt>()
        val config = auth.login_with_github_device("cid") { prompts.add(it) }.getOrThrow()
        assertThat(prompts).hasSize(1)
        assertThat(prompts.single().user_code).isEqualTo("ABCD-1234")
        assertThat(prompts.single().verification_uri).isEqualTo("https://github.com/login/device")
        assertThat(config.method).isEqualTo(git_auth_method.GITHUB_OAUTH)
        assertThat(config.token).isEqualTo("tok1")
        assertThat(config.username).isEqualTo("octo")
        assertThat(config.oauth_client_id).isEqualTo("cid")
    }
}
