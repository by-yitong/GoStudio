package com.jmwl.gostudio.runtime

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

/**
 * 签名密钥资产回归：apk_packer.sign() 在 Android 上由 Conscrypt 解析 pack.crt。
 *
 * Conscrypt 只在流以 -----BEGIN 开头时才走 PEM 路径，否则按 DER 二进制解析——
 * PKCS#12 导出残留的 Bag Attributes 前导文本会直接抛
 * OpenSSLX509CertificateFactory ParsingException: WRONG_TAG（打包失败）。
 * 桌面 JVM 会跳过前导垃圾照常解析，所以必须在测试里显式校验资产形态。
 */
class apk_packer_signing_assets_test {

    @Test
    fun `pack crt is clean pem without pkcs12 bag attributes`() {
        val crt = cert_text()

        // Conscrypt 的 PEM 检测要求第 0 字节就是 -----BEGIN，前导文本会按 DER 解析炸 WRONG_TAG
        assertThat(crt.startsWith("-----BEGIN CERTIFICATE-----")).isTrue()
        assertThat(crt).doesNotContain("Bag Attributes")
        assertThat(crt).doesNotContain("friendlyName")

        // 证书本体必须可解析且在有效期内（过期后 apksig 照样打不出包）
        val certificate = parse_certificate(crt)
        assertThat(certificate.notAfter.time).isGreaterThan(System.currentTimeMillis())
    }

    @Test
    fun `pack key is pkcs8 pem loadable by the production path`() {
        val key = load_key("src/main/assets/apkpack/pack.key")
        assertThat(key.algorithm).isEqualTo("RSA")
    }

    @Test
    fun `pack key and certificate are the same pair`() {
        // 私钥与证书不同配对时，签名能打出来但安装校验必挂，必须当场拦下
        val key = load_key("src/main/assets/apkpack/pack.key") as java.security.interfaces.RSAPrivateCrtKey
        val certificate = parse_certificate(cert_text())
        val public_key = certificate.publicKey as java.security.interfaces.RSAPublicKey
        assertThat(key.modulus).isEqualTo(public_key.modulus)
    }

    private fun cert_text() = File("src/main/assets/apkpack/pack.crt").readText()

    private fun parse_certificate(crt: String): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(crt.toByteArray())) as X509Certificate

    /** 与 apk_packer.load_private_key() 相同的解析路径：PKCS#8 PEM → RSA 私钥。 */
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
