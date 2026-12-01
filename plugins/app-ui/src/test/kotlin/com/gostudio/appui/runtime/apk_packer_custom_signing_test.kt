package com.gostudio.appui.runtime

import com.android.apksig.ApkVerifier
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class apk_packer_custom_signing_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val assets = File("plugin-assets")

    private fun signer(file: File, store: String, alias: String, key: String) =
        apk_packer.pack_signer(file, store, alias, key)

    private fun signer_subject(apk: File): String {
        val result = ApkVerifier.Builder(apk).build().verify()
        assertThat(result.isVerified).isTrue()
        return result.signerCertificates.single().subjectX500Principal.name
    }

    private fun pack(signer: apk_packer.pack_signer?, permissions: List<binary_manifest_editor.manifest_permission>? = null): File {
        val output = File(tmp.newFolder("out"), "demo.apk")
        return apk_packer.pack(
            work_dir = tmp.newFolder("work"),
            assets_dir = assets,
            layout_file = File(assets, "template/layout.xml"),
            binary_file = tmp.newFile("libgobin.so").apply { writeBytes(ByteArray(64) { 1 }) },
            output_apk = output,
            app_name = "我的应用",
            package_name = "com.gs.app12345",
            version_name = "1.0",
            version_code = 3,
            signer = signer,
            permissions = permissions
        ).getOrThrow()
    }

    private fun manifest_of(apk: File): ByteArray =
        ZipFile(apk).use { zip -> zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes() }

    @Test
    fun `PKCS12 with an alias and two passwords`() {
        val config = apk_packer.keystore_signer_config(
            signer(File("src/test/resources/signing/test-signing.p12"), "teststore", "app", "testkey")
        )
        assertThat(config.privateKey.algorithm).isEqualTo("RSA")
        assertThat(config.certificates.single().subjectX500Principal.name).contains("CN=GoStudio Unit Test")
    }

    @Test
    fun `blank alias takes the only key and blank key password reuses the store password`() {
        val config = apk_packer.keystore_signer_config(
            signer(File("src/test/resources/signing/test-signing-same-pass.p12"), "samepass", "", "")
        )
        assertThat(config.certificates.single().subjectX500Principal.name)
            .contains("CN=GoStudio Unit Test Same Password")
    }

    @Test
    fun `legacy JKS keystores load too`() {
        val config = apk_packer.keystore_signer_config(
            signer(File("src/test/resources/signing/test-signing-legacy.bin"), "jkspass", "legacy", "jkskey")
        )
        assertThat(config.certificates.single().subjectX500Principal.name).contains("CN=GoStudio Unit Test Legacy")
    }

    @Test
    fun `wrong passwords, unknown aliases and missing files are rejected with a reason`() {
        val fixture = File("src/test/resources/signing/test-signing.p12")
        val wrong_store = assertThrows(IllegalStateException::class.java) {
            apk_packer.keystore_signer_config(signer(fixture, "wrong", "app", "testkey"))
        }
        assertThat(wrong_store.message).contains("口令不对")

        val wrong_key = assertThrows(IllegalStateException::class.java) {
            apk_packer.keystore_signer_config(signer(fixture, "teststore", "app", "wrong"))
        }
        assertThat(wrong_key.message).contains("密钥口令")

        val wrong_alias = assertThrows(IllegalStateException::class.java) {
            apk_packer.keystore_signer_config(signer(fixture, "teststore", "nope", "testkey"))
        }
        assertThat(wrong_alias.message).contains("别名")

        val missing = assertThrows(IllegalStateException::class.java) {
            apk_packer.keystore_signer_config(signer(File(tmp.root, "nope.jks"), "x", "", ""))
        }
        assertThat(missing.message).contains("口令不对")
    }

    @Test
    fun `a packed apk is signed with the custom keystore and declares the configured permissions`() {
        val packed = pack(
            signer = signer(File("src/test/resources/signing/test-signing.p12"), "teststore", "app", "testkey"),
            permissions = listOf(
                binary_manifest_editor.manifest_permission("android.permission.CAMERA"),
                binary_manifest_editor.manifest_permission("android.permission.WRITE_EXTERNAL_STORAGE", max_sdk = 28)
            )
        )

        assertThat(signer_subject(packed)).contains("CN=GoStudio Unit Test")
        assertThat(managed_permissions(manifest_of(packed))).containsExactly(
            "android.permission.CAMERA" to null, "android.permission.WRITE_EXTERNAL_STORAGE" to 28
        ).inOrder()
    }

    @Test
    fun `without a custom signer the built-in key is used and the shell permissions stay`() {
        val packed = pack(signer = null)

        assertThat(signer_subject(packed)).doesNotContain("CN=GoStudio Unit Test")
        assertThat(managed_permissions(manifest_of(packed))).containsExactly(
            "android.permission.INTERNET" to null, "android.permission.ACCESS_NETWORK_STATE" to null,
            "android.permission.SYSTEM_ALERT_WINDOW" to null, "android.permission.VIBRATE" to null,
            "android.permission.WRITE_EXTERNAL_STORAGE" to 28
        ).inOrder()
    }
}
