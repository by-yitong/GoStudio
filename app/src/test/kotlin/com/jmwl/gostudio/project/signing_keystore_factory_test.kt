package com.jmwl.gostudio.project

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.math.BigInteger
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Date
import java.util.GregorianCalendar
import java.util.SimpleTimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class signing_keystore_factory_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val request = signing_keystore_request(alias = "release", common_name = "记账本", password = "secret")

    private var created = 0

    private fun create(name: String = "app-release.p12"): File {
        created++
        val target = File(tmp.newFolder("out-$created"), name)
        assertThat(create_signing_keystore(target, request)).isNull()
        return target
    }

    private fun entries(target: File, password: String = "secret"): KeyStore =
        load_key_store(target, password.toCharArray())!!

    @Test
    fun `新建的签名文件里是一张能验签的自签名证书 有效期 25 年`() {
        val target = create()

        assertThat(target.parentFile!!.list()!!.toList()).containsExactly("app-release.p12")
        assertThat(keystore_problem(target, project_signing("", "release", "secret", ""))).isNull()
        val certificate = entries(target).getCertificateChain("release").single() as X509Certificate
        certificate.verify(certificate.publicKey)
        assertThat(certificate.version).isEqualTo(3)
        assertThat(certificate.sigAlgName).isEqualTo("SHA256withRSA")
        assertThat(certificate.subjectX500Principal.name).contains("CN=记账本")
        assertThat(certificate.issuerX500Principal).isEqualTo(certificate.subjectX500Principal)
        assertThat(certificate.publicKey).isInstanceOf(RSAPublicKey::class.java)
        assertThat((certificate.publicKey as RSAPublicKey).modulus.bitLength()).isEqualTo(2048)
        assertThat(certificate.serialNumber).isGreaterThan(BigInteger.ZERO)
        assertThat(certificate.notBefore.time).isLessThan(System.currentTimeMillis())
        val days = (certificate.notAfter.time - certificate.notBefore.time) / 86_400_000L
        assertThat(days).isAtLeast(25L * 365)
        assertThat(days).isAtMost(25L * 366 + 1)
    }

    @Test
    fun `用这把私钥签出来的包能过安卓的签名校验`() {
        val store = entries(create())
        val chain = store.getCertificateChain("release").map { it as X509Certificate }
        val signer = ApkSigner.SignerConfig.Builder(
            "CERT", store.getKey("release", "secret".toCharArray()) as PrivateKey, chain
        ).build()
        val unsigned = tmp.newFile("unsigned.apk")
        ZipOutputStream(unsigned.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.write(byteArrayOf(3, 0, 8, 0))
            zip.closeEntry()
        }
        val signed = File(tmp.newFolder("signed"), "signed.apk")

        ApkSigner.Builder(listOf(signer))
            .setMinSdkVersion(21)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(false)
            .setInputApk(unsigned)
            .setOutputApk(signed)
            .build()
            .sign()

        val result = ApkVerifier.Builder(signed).setMinCheckedPlatformVersion(21).build().verify()

        assertThat(result.isVerified).isTrue()
        assertThat(result.isVerifiedUsingV1Scheme).isTrue()
        assertThat(result.isVerifiedUsingV2Scheme).isTrue()
        assertThat(result.signerCertificates.single().subjectX500Principal.name).contains("CN=记账本")
    }

    @Test
    fun `每次新建的密钥都不一样 口令不对时打不开`() {
        val first_file = create("a.p12")
        val second_file = create("b.p12")
        val first = entries(first_file).getCertificate("release") as X509Certificate
        val second = entries(second_file).getCertificate("release") as X509Certificate

        assertThat(first.publicKey.encoded).isNotEqualTo(second.publicKey.encoded)
        assertThat(first.serialNumber).isNotEqualTo(second.serialNumber)
        assertThat(keystore_problem(first_file, "wrong", "release", "")).contains("口令不对")
        assertThat(entries(second_file).aliases().toList()).containsExactly("release")
    }

    @Test
    fun `缺别名或缺口令时说明原因 什么都不写`() {
        val dir = tmp.newFolder("nothing")

        assertThat(create_signing_keystore(File(dir, "a.p12"), request.copy(alias = "  "))).isEqualTo("请填写别名")
        assertThat(create_signing_keystore(File(dir, "b.p12"), request.copy(password = ""))).isEqualTo("请填写口令")
        assertThat(dir.listFiles()).isEmpty()
    }

    @Test
    fun `证书里的对象标识符 长度 和时间按标准编码`() {
        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
        fun text(value: String) = hex(value.toByteArray(Charsets.US_ASCII))
        val utc = SimpleTimeZone(0, "UTC")

        assertThat(hex(der_encoder.oid("1.2.840.113549.1.1.11"))).isEqualTo("06092a864886f70d01010b")
        assertThat(hex(der_encoder.oid("2.5.4.3"))).isEqualTo("0603550403")
        assertThat(hex(der_encoder.integer(2))).isEqualTo("020102")
        assertThat(hex(der_encoder.integer(0x0180))).isEqualTo("02020180")
        assertThat(hex(der_encoder.bit_string(byteArrayOf(1)))).isEqualTo("03020001")
        assertThat(hex(der_encoder.sequence(der_encoder.integer(1), der_encoder.integer(2)))).isEqualTo("3006020101020102")
        assertThat(hex(der_encoder.time(Date(0L)))).isEqualTo("170d" + text("700101000000Z"))
        val far_future = GregorianCalendar(utc).apply { set(2051, 0, 2, 3, 4, 5) }.time
        assertThat(hex(der_encoder.time(far_future))).isEqualTo("180f" + text("20510102030405Z"))
        assertThat(der_encoder.tlv(0x04, ByteArray(200)).size).isEqualTo(203)
        assertThat(der_encoder.tlv(0x04, ByteArray(70_000)).size).isEqualTo(70_005)
        assertThat(hex(der_encoder.utf8("中"))).isEqualTo("0c03e4b8ad")
    }

    @Test
    fun `新建签名文件的默认文件名跟着项目名走`() {
        assertThat(default_keystore_name("记账本")).isEqualTo("记账本-release.p12")
        assertThat(default_keystore_name("  My App ")).isEqualTo("My-App-release.p12")
        assertThat(default_keystore_name("a/b:c*d")).isEqualTo("a-b-c-d-release.p12")
        assertThat(default_keystore_name("")).isEqualTo("app-release.p12")
        assertThat(default_keystore_name("///")).isEqualTo("app-release.p12")
    }

    @Test
    fun `证书名留空时用别名 有效期可以指定`() {
        val now = System.currentTimeMillis()

        val certificate = self_signed_certificate(
            subject = "alias-only",
            pair = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair(),
            not_before = Date(now),
            not_after = expiry_date(now, 1)
        )

        assertThat(certificate.subjectX500Principal.name).contains("CN=alias-only")
        val days = (certificate.notAfter.time - certificate.notBefore.time) / 86_400_000L
        assertThat(days).isAtLeast(365L)
        assertThat(days).isAtMost(366L)
    }
}
