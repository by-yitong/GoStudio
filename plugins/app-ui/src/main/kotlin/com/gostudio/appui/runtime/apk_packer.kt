package com.gostudio.appui.runtime

import com.android.apksig.ApkSigner
import java.io.File
import java.io.FileOutputStream
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object apk_packer {

    private const val SHELL_PACKAGE = "com.jmwl.gostudio.shell"

    data class pack_signer(
        val keystore: File,
        val store_password: String,
        val alias: String,
        val key_password: String
    )
    private val SHELL_CLASS_NAMES = setOf(
        "com.jmwl.gostudio.shell.shell_activity",
        "com.jmwl.gostudio.shell.floating_window_manager"
    )

    fun pack(
        work_dir: File,
        assets_dir: File,
        layout_file: File,
        binary_file: File,
        output_apk: File,
        app_name: String = "App",
        package_name: String = "",
        version_name: String = "",
        version_code: Int = 1,
        icon_file: File? = null,
        image_dir: File? = null,
        float_dir: File? = null,
        audio_dir: File? = null,
        signer: pack_signer? = null,
        permissions: List<binary_manifest_editor.manifest_permission>? = null
    ): Result<File> = runCatching {
        work_dir.mkdirs()

        val template = File(work_dir, "template.apk")
        File(assets_dir, "apkpack/shell-template.apk").copyTo(template, overwrite = true)

        val injected = File(work_dir, "injected.apk")
        inject(template, injected, layout_file, binary_file, image_dir, float_dir, audio_dir)

        val rewritten = File(work_dir, "rewritten.apk")
        rewrite_manifest(injected, rewritten, app_name, package_name, version_name, version_code, permissions)

        val with_icon = if (icon_file != null && icon_file.isFile) {
            val iconed = File(work_dir, "iconed.apk")
            replace_icons(rewritten, iconed, icon_file)
            iconed
        } else rewritten

        output_apk.parentFile?.mkdirs()
        sign(assets_dir, with_icon, output_apk, signer)
        output_apk
    }

    private fun inject(
        template: File,
        output: File,
        layout_file: File,
        binary_file: File,
        image_dir: File?,
        float_dir: File?,
        audio_dir: File?
    ) {
        ZipFile(template).use { zf ->
            ZipOutputStream(FileOutputStream(output)).use { zos ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.name.startsWith("META-INF/")) continue
                    val copy = ZipEntry(entry.name).apply {
                        time = entry.time
                        if (entry.method == ZipEntry.STORED) {
                            method = ZipEntry.STORED
                            size = entry.size
                            crc = entry.crc
                        }
                    }
                    zos.putNextEntry(copy)
                    zf.getInputStream(entry).copyTo(zos)
                    zos.closeEntry()
                }
                add_entry(zos, "assets/app/layout.xml", layout_file)
                layout_file.parentFile?.listFiles { file ->
                    file.isFile && file.name.endsWith(".xml")
                }?.forEach { page ->
                    if (page.absolutePath != layout_file.absolutePath) {
                        add_entry(zos, "assets/app/${page.name}", page)
                    }
                }
                add_entry(zos, "lib/arm64-v8a/${so_build_support.SO_OUTPUT_NAME}", binary_file)
                if (float_dir?.isDirectory == true) {
                    float_dir.walkTopDown().filter { it.isFile }.forEach { file ->
                        val relative = file.relativeTo(float_dir).path
                        add_entry(zos, "assets/app/floats/$relative", file)
                    }
                }
                if (image_dir?.isDirectory == true) {
                    image_dir.walkTopDown().filter { it.isFile }.forEach { file ->
                        val relative = file.relativeTo(image_dir).path
                        add_entry(zos, "assets/app/images/$relative", file)
                    }
                }
                if (audio_dir?.isDirectory == true) {
                    audio_dir.walkTopDown().filter { it.isFile }.forEach { file ->
                        val relative = file.relativeTo(audio_dir).path
                        add_entry(zos, "assets/app/audio/$relative", file)
                    }
                }
            }
        }
    }

    private fun add_entry(zos: ZipOutputStream, name: String, file: File) {
        zos.putNextEntry(ZipEntry(name).apply { time = FIXED_TIME })
        file.inputStream().use { it.copyTo(zos) }
        zos.closeEntry()
    }

    private fun rewrite_manifest(
        input: File,
        output: File,
        app_name: String,
        package_name: String,
        version_name: String,
        version_code: Int,
        permissions: List<binary_manifest_editor.manifest_permission>?
    ) {
        val rewritten_apk = File(output.parentFile, "manifest-only.apk")
        ZipFile(input).use { zf ->
            val manifest_entry = zf.getEntry("AndroidManifest.xml")
            val manifest_bytes = zf.getInputStream(manifest_entry).readBytes()
            val replacements = buildMap {
                put("App", app_name)
                if (package_name.isNotBlank()) put(SHELL_PACKAGE, package_name)
                if (version_name.isNotBlank()) put("1.0", version_name)
            }
            val prefix_replacements = if (package_name.isNotBlank()) {
                mapOf(SHELL_PACKAGE to package_name)
            } else emptyMap()
            var new_manifest = binary_manifest_editor.replace_strings(
                manifest_bytes, replacements, prefix_replacements, SHELL_CLASS_NAMES
            )
            if (version_code in 1..2_000_000_000) {
                new_manifest = binary_manifest_editor.set_version_code(new_manifest, version_code)
            }
            permissions?.let {
                new_manifest = binary_manifest_editor.set_permissions(new_manifest, it)
            }

            ZipOutputStream(FileOutputStream(rewritten_apk)).use { zos ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val copy = ZipEntry(entry.name).apply {
                        time = entry.time
                        if (entry.method == ZipEntry.STORED) {
                            method = ZipEntry.STORED
                            size = if (entry.name == "AndroidManifest.xml") new_manifest.size.toLong() else entry.size
                            crc = if (entry.name == "AndroidManifest.xml") java.util.zip.CRC32().apply { update(new_manifest) }.value else entry.crc
                        }
                    }
                    zos.putNextEntry(copy)
                    if (entry.name == "AndroidManifest.xml") zos.write(new_manifest)
                    else zf.getInputStream(entry).copyTo(zos)
                    zos.closeEntry()
                }
            }
        }
        rewritten_apk.copyTo(output, overwrite = true)
    }

    private fun replace_icons(input: File, output: File, icon: File) {
        val icon_bytes = icon.readBytes()
        val icon_crc = java.util.zip.CRC32().apply { update(icon_bytes) }
        val icon_entries = resource_table.launcher_icon_entries(input)
        ZipFile(input).use { zf ->
            ZipOutputStream(FileOutputStream(output)).use { zos ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val is_launcher_icon = entry.name in icon_entries
                    val copy = ZipEntry(entry.name).apply {
                        time = FIXED_TIME
                        if (entry.method == ZipEntry.STORED) {
                            method = ZipEntry.STORED
                            size = if (is_launcher_icon) icon_bytes.size.toLong() else entry.size
                            crc = if (is_launcher_icon) icon_crc.value else entry.crc
                        }
                    }
                    zos.putNextEntry(copy)
                    if (is_launcher_icon) zos.write(icon_bytes)
                    else zf.getInputStream(entry).copyTo(zos)
                    zos.closeEntry()
                }
            }
        }
    }

    private fun sign(assets_dir: File, input: File, output: File, signer: pack_signer?) {
        val signer_config = if (signer != null) {
            keystore_signer_config(signer)
        } else {
            default_signer_config(assets_dir)
        }
        ApkSigner.Builder(listOf(signer_config))
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(false)
            .setInputApk(input)
            .setOutputApk(output)
            .build()
            .sign()
    }

    private fun default_signer_config(assets_dir: File): ApkSigner.SignerConfig {
        val private_key = load_private_key(assets_dir)
        val certificate = File(assets_dir, "apkpack/pack.crt").inputStream().use { stream ->
            CertificateFactory.getInstance("X.509").generateCertificate(stream) as X509Certificate
        }
        return ApkSigner.SignerConfig.Builder(
            "CERT", private_key as PrivateKey, listOf<X509Certificate>(certificate)
        ).build()
    }

    internal fun keystore_signer_config(signer: pack_signer): ApkSigner.SignerConfig {
        val key_store = load_key_store(signer.keystore, signer.store_password.toCharArray())
            ?: error("签名文件打不开: 不是签名文件或口令不对")
        val alias = signer.alias.trim().ifBlank { key_store.aliases().asSequence().firstOrNull() }
            ?: error("签名文件里没有密钥")
        val key_password = signer.key_password.ifBlank { signer.store_password }.toCharArray()
        val private_key = runCatching { key_store.getKey(alias, key_password) }.getOrNull() as? PrivateKey
            ?: error("签名文件里的别名「$alias」取不出私钥: 别名不对或密钥口令不对")
        val certificates = key_store.getCertificateChain(alias)?.map { certificate ->
            certificate as? X509Certificate ?: CertificateFactory.getInstance("X.509")
                .generateCertificate(certificate.encoded.inputStream()) as X509Certificate
        }?.takeIf { it.isNotEmpty() }
            ?: error("签名文件里的别名「$alias」没有证书")
        return ApkSigner.SignerConfig.Builder("CERT", private_key, certificates).build()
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

    private fun load_private_key(assets_dir: File): PrivateKey {
        val pem = File(assets_dir, "apkpack/pack.key").readBytes().toString(Charsets.US_ASCII)
        val base64 = pem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .filterNot { it == '\n' || it == '\r' }
        val der = Base64.getDecoder().decode(base64)
        return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der))
    }

    private const val FIXED_TIME = 315532800000L
}
