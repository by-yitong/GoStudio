package com.gostudio.appui

import com.gostudio.appui.runtime.apk_packer
import com.gostudio.appui.runtime.binary_manifest_editor
import com.jmwl.gostudio.pluginapi.ProjectConfig
import java.io.File

internal const val PARAM_SIGNING_KEYSTORE = "signing.keystore"
internal const val PARAM_SIGNING_STORE_PASSWORD = "signing.store_password"
internal const val PARAM_SIGNING_ALIAS = "signing.alias"
internal const val PARAM_SIGNING_KEY_PASSWORD = "signing.key_password"

internal fun pack_signer_of(params: Map<String, String>): apk_packer.pack_signer? {
    val keystore = params[PARAM_SIGNING_KEYSTORE]?.takeIf { it.isNotBlank() } ?: return null
    return apk_packer.pack_signer(
        keystore = File(keystore),
        store_password = params[PARAM_SIGNING_STORE_PASSWORD].orEmpty(),
        alias = params[PARAM_SIGNING_ALIAS].orEmpty(),
        key_password = params[PARAM_SIGNING_KEY_PASSWORD].orEmpty()
    )
}

internal fun manifest_permissions_of(config: ProjectConfig): List<binary_manifest_editor.manifest_permission>? {
    val names = config["app.permissions"] as? List<*> ?: return null
    return names.filterIsInstance<String>().map { binary_manifest_editor.manifest_permission(it, max_sdk_of(it)) }
}

internal fun max_sdk_of(permission: String): Int? = when (permission) {
    "android.permission.WRITE_EXTERNAL_STORAGE" -> 28
    "android.permission.READ_EXTERNAL_STORAGE" -> 32
    else -> null
}
