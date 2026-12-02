package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.Secrets
import org.junit.Test

private class proxy_fake_secrets : Secrets {
    private val values = linkedMapOf<String, String>()
    override fun get(key: String): String? = values[key]
    override fun set(key: String, value: String) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
    override fun keys(): Set<String> = values.keys.toSet()
}

class git_proxy_test {

    @Test
    fun `a proxy address is handed to git whatever the login method`() {
        val config = git_auth_config(method = git_auth_method.NONE, proxy = " http://127.0.0.1:7890 ")

        val environment = authentication_environment(config, null)

        assertThat(environment["HTTPS_PROXY"]).isEqualTo("http://127.0.0.1:7890")
        assertThat(environment["https_proxy"]).isEqualTo("http://127.0.0.1:7890")
        assertThat(environment["HTTP_PROXY"]).isEqualTo("http://127.0.0.1:7890")
        assertThat(environment["NO_PROXY"]).isEqualTo("localhost,127.0.0.1")
    }

    @Test
    fun `without a proxy the environment is exactly what the login method needs`() {
        assertThat(authentication_environment(git_auth_config(), null)).isEmpty()
        assertThat(authentication_environment(git_auth_config(proxy = "   "), null)).isEmpty()
    }

    @Test
    fun `the proxy address is checked before it is used`() {
        assertThat(git_proxy_problem("")).isNull()
        assertThat(git_proxy_problem("http://127.0.0.1:7890")).isNull()
        assertThat(git_proxy_problem("socks5://127.0.0.1:1080")).isNull()
        assertThat(git_proxy_problem("127.0.0.1:7890")).contains("开头")
        assertThat(git_proxy_problem("ftp://127.0.0.1:21")).contains("只支持")
        assertThat(git_proxy_problem("http://127.0.0.1")).contains("端口")
        assertThat(git_proxy_problem("http://127.0.0.1 :7890")).contains("空格")
    }

    @Test
    fun `the proxy address survives saving and loading`() {
        val store = git_secret_store(proxy_fake_secrets())
        val config = git_auth_config(method = git_auth_method.NONE, proxy = "http://127.0.0.1:7890")

        store.save(config)

        assertThat(store.load()).isEqualTo(config)
    }

    @Test
    fun `settings saved before the proxy existed still load`() {
        val secrets = proxy_fake_secrets()
        secrets.set(
            GIT_AUTH_CONFIG_KEY,
            """{"method":"NONE","host":"github.com","username":"","token":"","password":"","ssh_private_key":"","ssh_passphrase":"","oauth_client_id":""}"""
        )

        assertThat(git_secret_store(secrets).load()).isEqualTo(git_auth_config())
    }
}
