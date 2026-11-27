package com.gostudio.appui.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

class apk_packer_signing_assets_test {

    @Test
    fun `pack crt is clean pem without pkcs12 bag attributes`() {
        val crt = cert_text()

        assertThat(crt.startsWith("-----BEGIN CERTIFICATE-----")).isTrue()
        assertThat(crt).doesNotContain("Bag Attributes")
        assertThat(crt).doesNotContain("friendlyName")

        val certificate = parse_certificate(crt)
        assertThat(certificate.notAfter.time).isGreaterThan(System.currentTimeMillis())
    }

    @Test
    fun `pack key is pkcs8 pem loadable by the production path`() {
        val key = load_key("plugin-assets/apkpack/pack.key")
        assertThat(key.algorithm).isEqualTo("RSA")
    }

    @Test
    fun `pack key and certificate are the same pair`() {
        val key = load_key("plugin-assets/apkpack/pack.key") as java.security.interfaces.RSAPrivateCrtKey
        val certificate = parse_certificate(cert_text())
        val public_key = certificate.publicKey as java.security.interfaces.RSAPublicKey
        assertThat(key.modulus).isEqualTo(public_key.modulus)
    }

    private fun cert_text() = File("plugin-assets/apkpack/pack.crt").readText()

    private fun parse_certificate(crt: String): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(crt.toByteArray())) as X509Certificate

    private fun load_key(path: String): PrivateKey {
        val pem = File(path).readText()
        assertThat(pem.startsWith("-----BEGIN PRIVATE KEY-----")).isTrue()
        val base64 = pem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .filterNot { it == '\n' || it == '\r' }
        val der = Base64.getDecoder().decode(base64)
        return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der))
    }
}
