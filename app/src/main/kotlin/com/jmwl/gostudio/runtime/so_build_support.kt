package com.jmwl.gostudio.runtime

import android.content.Context
import com.jmwl.gostudio.toolchain.proot_manager
import com.jmwl.gostudio.toolchain.toolchain_runtime_provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.GZIPInputStream

/**
 * 「App 换 .so 运行」打包支撑：把 IDE 的 App 打包链从 GOOS=android 纯 Go 静态 ELF
 * 切到 cgo c-shared 动态库（注入壳 APK 的 lib/arm64-v8a/）。
 *
 * 三件事：
 * 1. 首次 so 打包时把内置 NDK sysroot（assets/apkpack/ndk-sysroot.tar.gz，约 3MB：
 *    usr/include 头文件 + aarch64-linux-android 的 4 个 stub .so）解压到 proot 内
 *    可见的稳定目录，供 zig cc 的 -isystem/-L 与 cgo 链接使用；
 * 2. 打包前确保 proot（Alpine）内 zig 可用：探测 `zig version`，缺失则 apk add zig；
 * 3. 组装 cgo 交叉编译环境变量（配方见 [cgo_build_environment]，宿主机已验证，勿改）。
 */
object so_build_support {

    private const val SYSROOT_ASSET = "apkpack/ndk-sysroot.tar.gz"

    // AAPT2 打包时会把 .gz 结尾的 assets 自动解压（tar.gz → tar，历史行为），
    // 因此 APK 内可能是任一名字；按序探测，再用 gzip 魔数嗅探决定是否再包一层解压。
    private val SYSROOT_ASSET_CANDIDATES = listOf(SYSROOT_ASSET, "apkpack/ndk-sysroot.tar")

    /** sysroot 落地目录名（gostudio 数据目录下，bind 进 guest /home/gostudio） */
    private const val SYSROOT_DIR_NAME = ".ndk-sysroot"

    /** 解压完成标记：写成功后视为就绪，跳过重复解压（幂等） */
    private const val SYSROOT_MARKER_NAME = ".extracted-ok"

    private const val ZIG_CACHE_DIR_NAME = ".cache/zig"

    /** c-shared 构建产物固定名：壳 App 按此名从 lib/arm64-v8a/ 加载 */
    const val SO_OUTPUT_NAME = "libgobin.so"

    /** sysroot 在宿主机的目录（gostudio 数据目录下，proot 里对应 /home/gostudio/.ndk-sysroot）。 */
    fun host_sysroot_dir(): File =
        File(toolchain_runtime_provider.paths().gostudio_dir, SYSROOT_DIR_NAME)

    /** sysroot 在 guest 内的路径（传给 zig/go 的 -isystem、-L 等参数必须用 guest 路径）。 */
    fun guest_sysroot_dir(): String =
        toolchain_runtime_provider.paths().host_to_guest_path(host_sysroot_dir().absolutePath)

    /** zig 全局缓存目录在宿主机的位置（guest 内 /home/gostudio/.cache/zig）。 */
    private fun host_zig_cache_dir(): File =
        File(toolchain_runtime_provider.paths().gostudio_dir, ZIG_CACHE_DIR_NAME)

    /** zig 全局缓存的 guest 内路径（作 ZIG_GLOBAL_CACHE_DIR 环境变量）。 */
    fun guest_zig_cache_dir(): String =
        toolchain_runtime_provider.paths().host_to_guest_path(host_zig_cache_dir().absolutePath)

    /**
     * sysroot 是否已就绪：完成标记存在且目录结构完整。
     * 中途被杀的解压不会有标记，下次打包会清掉半成品重来。
     */
    fun sysroot_is_ready(dir: File): Boolean =
        File(dir, SYSROOT_MARKER_NAME).isFile && File(dir, "usr/include").isDirectory

    /**
     * 确保 sysroot 可用：已就绪直接返回，否则清掉半成品重新解压。
     * @return sysroot 宿主机目录
     */
    suspend fun ensure_sysroot(context: Context, on_log: (String) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            val dir = host_sysroot_dir()
            if (sysroot_is_ready(dir)) return@withContext dir
            on_log("首次 so 打包，解压内置 NDK sysroot（约 3MB，只此一次）...")
            dir.deleteRecursively()
            if (!dir.mkdirs()) error("无法创建 sysroot 目录: ${dir.absolutePath}")
            val asset = SYSROOT_ASSET_CANDIDATES.firstNotNullOfOrNull { name ->
                runCatching { context.assets.open(name) }.getOrNull()
            } ?: error("内置 NDK sysroot 资产缺失（找过 ${SYSROOT_ASSET_CANDIDATES}）")
            asset.use { stream ->
                extract_sysroot_tarball(decompress_if_gzip(stream.buffered()), dir)
            }
            File(dir, SYSROOT_MARKER_NAME).writeText("ok\n")
            on_log("NDK sysroot 就绪: ${guest_sysroot_dir()}")
            dir
        }

    /**
     * gzip 魔数嗅探（0x1f 0x8b）：是 gzip 再包一层解压，否则原样返回。
     * 兼容 AAPT2 把 assets 里 .gz 自动解压成裸 tar 后流里没有 gzip 头的情况。
     */
    fun decompress_if_gzip(input: InputStream): InputStream {
        val pushback = PushbackInputStream(input, 2)
        val head = ByteArray(2)
        var n = 0
        while (n < 2) {
            val read = pushback.read(head, n, 2 - n)
            if (read < 0) break
            n += read
        }
        pushback.unread(head, 0, n)
        return if (n == 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()) {
            GZIPInputStream(pushback)
        } else {
            pushback
        }
    }

    /**
     * 把 sysroot tar 流（gzip 或裸 tar，经 [decompress_if_gzip] 嗅探后）
     * 解压到目标目录（tar 内路径前缀 usr/）。
     * 纯 JVM 逻辑，单测直接喂内存/文件流。
     */
    fun extract_sysroot_tarball(tar_input: InputStream, target_dir: File) {
        val canonical_root = target_dir.canonicalFile
        TarArchiveInputStream(tar_input).use { tar ->
            while (true) {
                val entry: TarArchiveEntry = tar.nextEntry ?: break
                if (!is_safe_tar_entry(entry.name)) {
                    error("sysroot 包内路径不安全，拒绝解压: ${entry.name}")
                }
                val out = File(canonical_root, entry.name.replace('\\', '/'))
                // 双保险：规范化后再确认没逃出目标目录
                if (!out.canonicalFile.path.startsWith(canonical_root.path + File.separator)) {
                    error("sysroot 包内路径越界，拒绝解压: ${entry.name}")
                }
                when {
                    entry.isDirectory -> out.mkdirs()
                    entry.isSymbolicLink || entry.isLink ->
                        error("sysroot 包内含链接条目，拒绝解压: ${entry.name}")
                    else -> {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { file -> tar.copyTo(file) }
                    }
                }
            }
        }
    }

    /**
     * tar 条目路径安全校验（zip-slip 防护）：拒绝空名、绝对路径、反斜杠开头、
     * 含 Windows 盘符（C:）以及任意 ".." 段的路径。
     */
    fun is_safe_tar_entry(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.startsWith("/") || name.startsWith("\\")) return false
        if (Regex("^[A-Za-z]:").containsMatchIn(name)) return false
        return name.replace('\\', '/').split('/').none { it == ".." }
    }

    /**
     * 确保 proot 内 zig 可用：探测 `zig version`，缺失则 `apk update && apk add zig`
     * （Alpine community 源，arm64 原生运行），装完再探测一次确认能跑。
     * 安装/探测输出全部走 [on_log]，让用户在输出面板看到进度。
     *
     * @return true = zig 可用；false 时已通过 [on_log] 给出中文原因
     */
    suspend fun ensure_zig_installed(on_log: (String) -> Unit): Boolean {
        // zig 全局缓存目录先在宿主机建好（guest 内 /home/gostudio/.cache/zig）：
        // 不建的话 zig 在 proot bind 目录下创建缓存可能失败
        runCatching { host_zig_cache_dir().mkdirs() }
        if (probe_zig(on_log)) return true

        on_log("zig 未安装，正在从 Alpine 源安装（需网络，约几十 MB）...")
        val installed = proot_manager.execute_command_with_environment(
            command = "apk update && apk add zig",
            working_dir = "/root",
            on_log = on_log
        )
        if (!installed) {
            on_log("zig 安装失败：请检查网络是否可用、Alpine 环境是否初始化（可在开发工具页先装一次 Go）")
            return false
        }
        // apk 数据库正常但二进制缺失（安装中途被杀）的情况也会在这里暴露
        if (!probe_zig(on_log)) {
            on_log("zig 已安装但无法运行，请重启打包重试；仍失败请到开发工具页重装环境")
            return false
        }
        return true
    }

    private suspend fun probe_zig(on_log: (String) -> Unit): Boolean =
        proot_manager.execute_command_with_environment(
            command = "zig version",
            working_dir = "/home",
            on_log = on_log
        )

    /**
     * cgo 交叉编译环境变量（配合 GOOS=android GOARCH=arm64，宿主机已验证的配方）：
     * - CC 用 zig cc 交叉到 aarch64-linux-android，无需 NDK 工具链；
     *   -fno-sanitize=undefined 必须保留：zig 默认给 C 代码开 UBSan，会在 Go
     *   runtime 的 C 文件里生成 __ubsan_handle_* 引用，Android bionic 不提供
     *   这些符号，壳 dlopen 直接 UnsatisfiedLinkError；
     * - CGO_LDFLAGS 直接引用 4 个 stub .so 文件路径：不能用 -lc/-llog（zig 会试图
     *   自己供 libc 而报错），也不能把 crtbegin_so.o/crtend_so.o 当输入文件
     *   （go 会重复传 CGO_LDFLAGS 导致 duplicate symbol）。
     *
     * @param sysroot_guest_dir sysroot 的 guest 内路径（[guest_sysroot_dir]）
     * @param zig_cache_guest_dir zig 全局缓存的 guest 内路径
     */
    fun cgo_build_environment(
        sysroot_guest_dir: String,
        zig_cache_guest_dir: String
    ): Map<String, String> {
        val lib_dir = "$sysroot_guest_dir/usr/lib/aarch64-linux-android"
        return linkedMapOf(
            "CGO_ENABLED" to "1",
            "CC" to "zig cc -target aarch64-linux-android -fno-sanitize=undefined",
            "CGO_CFLAGS" to (
                "-isystem $sysroot_guest_dir/usr/include" +
                    " -isystem $sysroot_guest_dir/usr/include/aarch64-linux-android"
                ),
            "CGO_LDFLAGS" to (
                "-nostdlib -L$lib_dir" +
                    " $lib_dir/libc.so $lib_dir/libdl.so $lib_dir/libm.so $lib_dir/liblog.so"
                ),
            "ZIG_GLOBAL_CACHE_DIR" to zig_cache_guest_dir
        )
    }

    /**
     * 合并构建标签：把 [tag] 追加到用户已配置的 tags（逗号分隔，已含则不重复）。
     * so 模式必须带 so 标签，与用户自定义标签合成单个 -tags 参数避免冲突。
     */
    fun append_build_tag(existing: String, tag: String): String {
        val tags = existing.split(',', ' ', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (tag !in tags) tags.add(tag)
        return tags.joinToString(",")
    }
}
