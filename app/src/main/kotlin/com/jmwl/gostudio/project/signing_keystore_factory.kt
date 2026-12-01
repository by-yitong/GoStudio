package com.jmwl.gostudio.project

import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.SimpleTimeZone
import java.util.TimeZone

internal const val signing_certificate_years = 25
private const val sha256_with_rsa_oid = "1.2.840.113549.1.1.11"
private const val common_name_oid = "2.5.4.3"
private const val rsa_key_bits = 2048
private const val clock_skew_millis = 24L * 60 * 60 * 1000
private val utc: TimeZone = SimpleTimeZone(0, "UTC")

internal data class signing_keystore_request(
    val alias: String,
    val common_name: String,
    val password: String
)

internal fun create_signing_keystore(
    target: File,
    request: signing_keystore_request,
    years: Int = signing_certificate_years
): String? {
    val alias = request.alias.trim()
    if (alias.isEmpty()) return "请填写别名"
    if (request.password.isEmpty()) return "请填写口令"
    val created = runCatching {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(rsa_key_bits) }.generateKeyPair()
        val now = System.currentTimeMillis()
        val certificate = self_signed_certificate(
            subject = request.common_name.trim().ifBlank { alias },
            pair = pair,
            not_before = Date(now - clock_skew_millis),
            not_after = expiry_date(now, years)
        )
        val key_store = KeyStore.getInstance("PKCS12").apply { load(null, null) }
        key_store.setKeyEntry(alias, pair.private, request.password.toCharArray(), arrayOf(certificate))
        target.parentFile?.mkdirs()
        val staging = File(target.parentFile, "${target.name}.new")
        try {
            staging.outputStream().use { key_store.store(it, request.password.toCharArray()) }
            if (!staging.renameTo(target)) throw IllegalStateException("签名文件写入失败")
        } finally {
            staging.delete()
        }
    }
    return created.exceptionOrNull()?.let { "签名文件创建失败: ${it.message ?: it::class.java.simpleName}" }
}

internal fun default_keystore_name(project_name: String): String {
    val base = project_name.trim().replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-").trim('-', '.')
    return base.ifEmpty { "app" } + "-release.p12"
}

internal fun expiry_date(now: Long, years: Int): Date = GregorianCalendar(utc, Locale.US).apply {
    timeInMillis = now
    add(Calendar.YEAR, years)
}.time

internal fun self_signed_certificate(
    subject: String,
    pair: KeyPair,
    not_before: Date,
    not_after: Date,
    serial: BigInteger = random_serial()
): X509Certificate {
    val algorithm = der_encoder.sequence(der_encoder.oid(sha256_with_rsa_oid), der_encoder.null_value)
    val name = der_encoder.sequence(
        der_encoder.set(der_encoder.sequence(der_encoder.oid(common_name_oid), der_encoder.utf8(subject)))
    )
    val tbs_certificate = der_encoder.sequence(
        der_encoder.context(0xA0, der_encoder.integer(2)),
        der_encoder.integer(serial),
        algorithm,
        name,
        der_encoder.sequence(der_encoder.time(not_before), der_encoder.time(not_after)),
        name,
        pair.public.encoded
    )
    val signature = Signature.getInstance("SHA256withRSA").apply {
        initSign(pair.private)
        update(tbs_certificate)
    }.sign()
    val encoded = der_encoder.sequence(tbs_certificate, algorithm, der_encoder.bit_string(signature))
    return CertificateFactory.getInstance("X.509").generateCertificate(encoded.inputStream()) as X509Certificate
}

internal fun random_serial(): BigInteger {
    val bytes = ByteArray(8)
    SecureRandom().nextBytes(bytes)
    return BigInteger(1, bytes).or(BigInteger.ONE)
}

internal object der_encoder {

    val null_value: ByteArray get() = tlv(0x05, ByteArray(0))

    fun tlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val length = content.size
        when {
            length < 0x80 -> out.write(length)
            length < 0x100 -> {
                out.write(0x81)
                out.write(length)
            }
            length < 0x10000 -> {
                out.write(0x82)
                out.write(length shr 8)
                out.write(length)
            }
            else -> {
                out.write(0x83)
                out.write(length shr 16)
                out.write(length shr 8)
                out.write(length)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    fun sequence(vararg parts: ByteArray): ByteArray = tlv(0x30, concat(parts))
    fun set(vararg parts: ByteArray): ByteArray = tlv(0x31, concat(parts))
    fun context(tag: Int, content: ByteArray): ByteArray = tlv(tag, content)
    fun integer(value: Int): ByteArray = integer(BigInteger.valueOf(value.toLong()))
    fun integer(value: BigInteger): ByteArray = tlv(0x02, value.toByteArray())
    fun bit_string(value: ByteArray): ByteArray = tlv(0x03, byteArrayOf(0) + value)
    fun utf8(text: String): ByteArray = tlv(0x0C, text.toByteArray(Charsets.UTF_8))

    fun oid(dotted: String): ByteArray {
        val arcs = dotted.split('.').map { it.toInt() }
        val body = ByteArrayOutputStream()
        body.write(arcs[0] * 40 + arcs[1])
        for (index in 2 until arcs.size) {
            var value = arcs[index]
            val chunks = mutableListOf(value and 0x7F)
            value = value ushr 7
            while (value != 0) {
                chunks.add((value and 0x7F) or 0x80)
                value = value ushr 7
            }
            chunks.asReversed().forEach { body.write(it) }
        }
        return tlv(0x06, body.toByteArray())
    }

    fun time(date: Date): ByteArray {
        val year = GregorianCalendar(utc, Locale.US).apply { time = date }.get(Calendar.YEAR)
        val pattern = if (year < 2050) "yyMMddHHmmss'Z'" else "yyyyMMddHHmmss'Z'"
        val text = SimpleDateFormat(pattern, Locale.US).apply { timeZone = utc }.format(date)
        return tlv(if (year < 2050) 0x17 else 0x18, text.toByteArray(Charsets.US_ASCII))
    }

    private fun concat(parts: Array<out ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }
}
