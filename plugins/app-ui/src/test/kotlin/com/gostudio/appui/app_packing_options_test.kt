package com.gostudio.appui

import com.gostudio.appui.runtime.binary_manifest_editor
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ProjectConfig
import org.junit.Test

class app_packing_options_test {

    private fun config_of(vararg entries: Pair<String, Any?>): ProjectConfig = object : ProjectConfig {
        private val values = entries.toMap()
        override fun get(key: String): Any? = values[key]
        override fun set(key: String, value: Any?) = Unit
        override fun save(): Boolean = true
    }

    @Test
    fun `signer is taken from the pack params only when a keystore path is present`() {
        assertThat(pack_signer_of(emptyMap())).isNull()
        assertThat(pack_signer_of(mapOf(PARAM_SIGNING_ALIAS to "app"))).isNull()

        val signer = pack_signer_of(
            mapOf(
                PARAM_SIGNING_KEYSTORE to "/data/signing/store.p12",
                PARAM_SIGNING_STORE_PASSWORD to "store",
                PARAM_SIGNING_ALIAS to "app",
                PARAM_SIGNING_KEY_PASSWORD to "key"
            )
        )!!

        assertThat(signer.keystore.path).isEqualTo("/data/signing/store.p12")
        assertThat(signer.store_password).isEqualTo("store")
        assertThat(signer.alias).isEqualTo("app")
        assertThat(signer.key_password).isEqualTo("key")
    }

    @Test
    fun `permissions come from app dot permissions and old projects keep the shell defaults`() {
        assertThat(manifest_permissions_of(config_of())).isNull()
        assertThat(manifest_permissions_of(config_of("app.permissions" to "android.permission.CAMERA"))).isNull()

        val permissions = manifest_permissions_of(
            config_of(
                "app.permissions" to listOf(
                    "android.permission.CAMERA",
                    "android.permission.WRITE_EXTERNAL_STORAGE",
                    42
                )
            )
        )!!

        assertThat(permissions).containsExactly(
            binary_manifest_editor.manifest_permission("android.permission.CAMERA"),
            binary_manifest_editor.manifest_permission("android.permission.WRITE_EXTERNAL_STORAGE", max_sdk = 28)
        ).inOrder()
    }
}
