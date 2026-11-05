package com.jmwl.gostudio.runtime

import android.content.Context
import com.android.apksig.ApkSigner
import java.io.File
import java.io.FileOutputStream
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * 把「layout.xml + Go 动态库」打进壳模板并签名，产出可安装的独立 APK。
 *
 * 流程：
 * 1. 从 assets 复制壳模板（未签名）到临时目录
 * 2. 重写 ZIP：保留原条目（跳过 META-INF 旧签名），追加 assets/app 资源与
 *    lib/arm64-v8a/libgobin.so（cgo c-shared 产物，壳 App 通过 System.loadLibrary 加载）
 * 3. apksig v1+v2 签名（内置 pack.key / pack.crt）
 */
object apk_packer {

    private const val SHELL_PACKAGE = "com.jmwl.gostudio.shell"
    // 壳 Activity 在 DEX 里的真实类名，包名替换时必须保留，否则打出来的 APK 点不开
    private val SHELL_CLASS_NAMES = setOf(
        "com.jmwl.gostudio.shell.shell_activity",
        "com.jmwl.gostudio.shell.floating_window_manager"
    )

    fun pack(
        context: Context,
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
        audio_dir: File? = null
    ): Result<File> = runCatching {
        val work_dir = File(context.cacheDir, "apkpack").apply { mkdirs() }

        // 1. 复制模板
        val template = File(work_dir, "template.apk")
        context.assets.open("apkpack/shell-template.apk").use { input ->
            FileOutputStream(template).use { input.copyTo(it) }
        }

        // 2. 注入
        val injected = File(work_dir, "injected.apk")
        inject(template, injected, layout_file, binary_file, image_dir, float_dir, audio_dir)

        // 3. 改写 Manifest（名称/包名/版本）
        val rewritten = File(work_dir, "rewritten.apk")
        rewrite_manifest(injected, rewritten, app_name, package_name, version_name, version_code)

        // 4. 替换图标
        val with_icon = if (icon_file != null && icon_file.isFile) {
            val iconed = File(work_dir, "iconed.apk")
            replace_icons(rewritten, iconed, icon_file)
            iconed
        } else rewritten

        // 5. 签名（直接写 output_apk）
        output_apk.parentFile?.mkdirs()
        sign(context, with_icon, output_apk)
        output_apk
    }

    /** 重写 ZIP：复制原条目（跳过旧签名），再追加 assets 资源与 lib/arm64-v8a 动态库条目。 */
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
                    // 保留原压缩方式与时间戳
                    val copy = ZipEntry(entry.name).apply {
                        time = entry.time
                        if (entry.method == ZipEntry.STORED) {
                            // STORED 条目必须提供 size/crc；DEFLATED 条目交给 ZipOutputStream
                            // 重新压缩计算，预设 compressedSize 会因字节数不一致而报错。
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
                // 项目根目录的其他 xml 是 ShowPage 页面布局，一并打进包
                layout_file.parentFile?.listFiles { file ->
                    file.isFile && file.name.endsWith(".xml")
                }?.forEach { page ->
                    if (page.absolutePath != layout_file.absolutePath) {
                        add_entry(zos, "assets/app/${page.name}", page)
                    }
                }
                // Go 侧 cgo c-shared 产物注入 native 库目录；文件名与壳的加载约定、
                // so_build_support.SO_OUTPUT_NAME（构建输出名）保持一致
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
                // 项目 audio/ 目录（PlayAudio 本地音频），与 images/ 同一套打包约定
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

    /**
     * 重写 AndroidManifest.xml 中的 label/package/versionName 字符串与 versionCode。
     *
     * 包名除等值替换外还做前缀替换：provider 授权（如
     * com.jmwl.gostudio.shell.androidx-startup）和动态注册权限声明同样带壳包名，
     * 不换的话两个项目打出的 APK 会因 authorities 冲突装不到同一台设备上。
     */
    private fun rewrite_manifest(
        input: File,
        output: File,
        app_name: String,
        package_name: String,
        version_name: String,
        version_code: Int
    ) {
        // 先解出 manifest，改字符串池，再整包重写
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

    /** 用同一张 PNG 替换壳内全部启动图标（ic_launcher / ic_launcher_round）。 */
    private fun replace_icons(input: File, output: File, icon: File) {
        val icon_bytes = icon.readBytes()
        val icon_crc = java.util.zip.CRC32().apply { update(icon_bytes) }
        ZipFile(input).use { zf ->
            ZipOutputStream(FileOutputStream(output)).use { zos ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val is_launcher_icon = entry.name.startsWith("res/mipmap-") &&
                        (entry.name.endsWith("ic_launcher.png") || entry.name.endsWith("ic_launcher_round.png"))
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

    /**
     * v1+v2 签名，输出到目标文件。
     *
     * 密钥不走平台 PKCS12 KeyStore：Android 内置的裁剪版 BouncyCastle 不支持新版
     * keytool 生成的 PBES2/HmacSHA256 格式，load() 时 MAC 构造直接抛
     * InvalidKeyException。PEM（PKCS#8 私钥 + X.509 证书）由 Conscrypt 解析，
     * 与系统版本无关。密钥材料与原 pack.keystore 完全相同。
     */
    private fun sign(context: Context, input: File, output: File) {
        val private_key = load_private_key(context)
        val certificate = context.assets.open("apkpack/pack.crt").use { stream ->
            CertificateFactory.getInstance("X.509").generateCertificate(stream) as X509Certificate
        }

        val signer_config = ApkSigner.SignerConfig.Builder(
            "CERT", private_key as PrivateKey, listOf<X509Certificate>(certificate)
        ).build()
        ApkSigner.Builder(listOf(signer_config))
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(false)
            .setInputApk(input)
            .setOutputApk(output)
            .build()
            .sign()
    }

    private fun load_private_key(context: Context): PrivateKey {
        val pem = context.assets.open("apkpack/pack.key").use { stream ->
            stream.readBytes().toString(Charsets.US_ASCII)
        }
        val base64 = pem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .filterNot { it == '\n' || it == '\r' }
        val der = Base64.getDecoder().decode(base64)
        return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der))
    }

    private const val FIXED_TIME = 315532800000L // 2000-01-01，保证构建可重复
}
