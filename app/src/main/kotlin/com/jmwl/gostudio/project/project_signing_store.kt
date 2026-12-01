package com.jmwl.gostudio.project

import android.content.Context
import android.content.SharedPreferences
import com.jmwl.gostudio.plugins.host.plugin_secrets_store
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate

data class project_signing(
    val file_name: String,
    val alias: String,
    val store_password: String,
    val key_password: String
)

private const val signing_prefs_name = "project_signing"
private const val signing_dir_path = "home/gostudio/signing"
private const val keystore_file_name = "keystore"
private const val staging_suffix = ".new"

fun project_signing_store(context: Context): project_signing_store = project_signing_store(
    prefs = plugin_secrets_store.encrypted_prefs(context, signing_prefs_name),
    directory = File(context.filesDir, signing_dir_path)
)

class project_signing_store(
    private val prefs: SharedPreferences,
    private val directory: File
) {

    companion object {
        const val PARAM_KEYSTORE = "signing.keystore"
        const val PARAM_STORE_PASSWORD = "signing.store_password"
        const val PARAM_ALIAS = "signing.alias"
        const val PARAM_KEY_PASSWORD = "signing.key_password"

        internal fun key_of(project_root: String): String {
            val segments = mutableListOf<String>()
            for (segment in project_root.split('/')) {
                when (segment) {
                    "", "." -> {}
                    ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                    else -> segments.add(segment)
                }
            }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(segments.joinToString("/").toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }.take(16)
        }
    }

    fun read(project_root: String): project_signing? {
        val key = key_of(project_root)
        val file_name = prefs.getString("$key.file_name", null)?.takeIf { it.isNotBlank() } ?: return null
        return project_signing(
            file_name = file_name,
            alias = prefs.getString("$key.alias", "").orEmpty(),
            store_password = prefs.getString("$key.store_password", "").orEmpty(),
            key_password = prefs.getString("$key.key_password", "").orEmpty()
        )
    }

    fun keystore_file(project_root: String): File =
        File(File(directory, key_of(project_root)), keystore_file_name)

    fun save(
        project_root: String,
        signing: project_signing,
        picked: File?
    ): String? {
        if (signing.store_password.isEmpty()) return "请填写密钥库口令"
        val target = keystore_file(project_root)
        if (picked != null) {
            val staging = File(target.parentFile, keystore_file_name + staging_suffix)
            try {
                target.parentFile?.mkdirs()
                picked.copyTo(staging, overwrite = true)
                keystore_problem(staging, signing)?.let { return it }
                staging.copyTo(target, overwrite = true)
            } finally {
                staging.delete()
            }
        } else {
            if (!target.isFile) return "请先选择签名文件"
            keystore_problem(target, signing)?.let { return it }
        }
        val key = key_of(project_root)
        val committed = prefs.edit()
            .putString("$key.file_name", signing.file_name)
            .putString("$key.alias", signing.alias)
            .putString("$key.store_password", signing.store_password)
            .putString("$key.key_password", signing.key_password)
            .commit()
        return if (committed) null else "签名设置写入失败"
    }

    fun clear(project_root: String) {
        val key = key_of(project_root)
        prefs.edit()
            .remove("$key.file_name")
            .remove("$key.alias")
            .remove("$key.store_password")
            .remove("$key.key_password")
            .commit()
        keystore_file(project_root).parentFile?.deleteRecursively()
    }

    fun pack_params(project_root: String): Map<String, String> {
        val signing = read(project_root) ?: return emptyMap()
        val keystore = keystore_file(project_root)
        if (!keystore.isFile) return emptyMap()
        return mapOf(
            PARAM_KEYSTORE to keystore.absolutePath,
            PARAM_STORE_PASSWORD to signing.store_password,
            PARAM_ALIAS to signing.alias,
            PARAM_KEY_PASSWORD to signing.key_password
        )
    }
}

internal fun keystore_problem(
    keystore: File,
    store_password: String,
    alias: String,
    key_password: String
): String? = keystore_problem(keystore, project_signing("", alias, store_password, key_password))

internal fun keystore_problem(keystore: File, signing: project_signing): String? {
    if (!keystore.isFile) return "签名文件不存在,请重新选择"
    val key_store = load_key_store(keystore, signing.store_password.toCharArray())
        ?: return "签名文件打不开: 不是签名文件或密钥库口令不对"
    val entry = signing.alias.trim().ifBlank { key_store.aliases().asSequence().firstOrNull() }
        ?: return "签名文件里没有密钥"
    val private_key = runCatching {
        key_store.getKey(entry, signing.key_password.ifBlank { signing.store_password }.toCharArray())
    }.getOrNull() as? PrivateKey
        ?: return "别名「$entry」取不出私钥: 别名不对或密钥口令不对"
    val certificates = key_store.getCertificateChain(entry)
    if (certificates == null || certificates.isEmpty() || certificates.any { it !is X509Certificate }) {
        return "别名「$entry」没有可用的证书"
    }
    return null
}

internal fun load_key_store(file: File, password: CharArray): KeyStore? {
    if (!file.isFile) return null
    for (type in listOf("PKCS12", "JKS", "BKS")) {
        val store = runCatching {
            KeyStore.getInstance(type).apply { file.inputStream().use { load(it, password) } }
        }.getOrNull() ?: continue
        return store
    }
    return null
}
