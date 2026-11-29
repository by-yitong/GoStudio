package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class plugin_secrets_service_test {

    @Test
    fun `写入后能读回 列出全部键 删除后读不到`() {
        val secrets = plugin_secrets_service(memory_prefs())

        assertThat(secrets["token"]).isNull()
        secrets.set("token", "abc")
        secrets.set("refresh", "r1")

        assertThat(secrets["token"]).isEqualTo("abc")
        assertThat(secrets.keys()).containsExactly("token", "refresh")

        secrets.remove("token")
        assertThat(secrets["token"]).isNull()
        assertThat(secrets.keys()).containsExactly("refresh")
    }

    @Test
    fun `同一个存储上的两个实例互相可见 不同存储互不可见`() {
        val shared = memory_prefs()
        val first = plugin_secrets_service(shared)
        val second = plugin_secrets_service(shared)
        val isolated = plugin_secrets_service(memory_prefs())

        first.set("key", "v1")
        assertThat(second["key"]).isEqualTo("v1")
        assertThat(isolated["key"]).isNull()
        assertThat(isolated.keys()).isEmpty()
    }

    @Test
    fun `存储文件名单射编码 不同插件 id 不映射到同一文件`() {
        assertThat(plugin_secrets_service.prefs_name_of("com.gostudio.ai"))
            .isEqualTo("plugin_secrets_com_002egostudio_002eai")
        assertThat(plugin_secrets_service.prefs_name_of("com.example.my-plugin"))
            .isEqualTo("plugin_secrets_com_002eexample_002emy_002dplugin")
        assertThat(plugin_secrets_service.prefs_name_of("a.b/c"))
            .isEqualTo("plugin_secrets_a_002eb_002fc")
        assertThat(plugin_secrets_service.prefs_name_of("com.gostudio.ai-x"))
            .isNotEqualTo(plugin_secrets_service.prefs_name_of("com.gostudio.ai_x"))
    }
}
