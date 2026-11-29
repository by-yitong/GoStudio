package com.gostudio.learn

import com.jmwl.gostudio.pluginapi.Processes
import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginapi.Toolchains
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** 判题结果。 */
data class exercise_result(
    val passed: Boolean,
    /** 是否编译通过（false = 编译错误）。 */
    val compiled: Boolean,
    val output: String,
    val message: String
)

/**
 * 交互练习执行器（移植自 CodeAssist LearnBackend 的 check 流程，Go 版）：
 * 把学习者代码写入常驻 scratch 目录（GOCACHE 复用，二次运行 ~1s），
 * `go run main.go` 捕获输出，再按 [exercise_check] 判题：
 * 输出比对 + 反硬编码（require_source 必须真的出现在源码里）。
 */
class learn_runner(
    private val plugin_data_dir: File,
    private val processes: Processes,
    private val toolchains: Toolchains
) {

    /** go run 首次冷编译可能较慢，上限给足。 */
    private val RUN_TIMEOUT_MS = 60_000L
    private val PREPARE_TIMEOUT_MS = 120_000L

    /** scratch 目录（宿主侧路径，进程服务直接接受宿主绝对路径）。 */
    val scratch_dir: File
        get() = File(plugin_data_dir, "learn-scratch")

    /** 预热标记（插件生命周期内只预热一次）。 */
    private var warmed_up = false

    private val run_mutex = Mutex()

    /** 查询宿主工具链状态,判断 Go 是否已安装;未安装时判题直接返回引导安装的提示。 */
    fun is_go_available(): Boolean =
        toolchains.states.value.firstOrNull { it.id == "go" }?.status == ToolchainStatus.INSTALLED

    /**
     * 预热：跑一次空程序，把 go build cache 建起来，
     * 让第一次真正的练习判题只需要增量编译。
     */
    suspend fun warm_up(): Boolean = run_in_scratch(
        """
        package main

        func main() {}
        """.trimIndent(),
        dir = File(scratch_dir, "warmup")
    ).exit_ok

    /** 幂等版预热:本实例生命周期内只真正跑一次预热,重复调用直接返回 true。 */
    suspend fun warm_up_once(): Boolean {
        if (warmed_up) return true
        warmed_up = true
        return warm_up()
    }

    /**
     * 运行学习者代码并判题。
     */
    suspend fun check(code: String, check: exercise_check): exercise_result {
        if (!is_go_available()) {
            return exercise_result(false, false, "", "Go 工具链未安装，请先到「开发工具」页安装")
        }
        val run = run_in_scratch(code)
        if (!run.exit_ok) {
            val first_error = run.raw_output.lineSequence().firstOrNull { it.contains("error", ignoreCase = true) }
            return exercise_result(
                passed = false,
                compiled = false,
                output = run.raw_output.trimEnd(),
                message = "代码没有通过编译，看看下面的错误再试一次。" + (first_error?.let { "\n$it" } ?: "")
            )
        }

        val actual = normalize(run.program_output.joinToString("\n"), check.case_sensitive)
        val output_ok = when {
            check.expected_output != null -> actual == normalize(check.expected_output, check.case_sensitive)
            check.must_contain.isNotEmpty() -> check.must_contain.all { actual.contains(normalize(it, check.case_sensitive)) }
            else -> true
        }
        val missing = missing_constructs(code, check.require_source)
        val passed = output_ok && missing.isEmpty()
        val message = when {
            passed -> "回答正确，漂亮！"
            !output_ok && check.expected_output != null ->
                "还差一点。期望输出：\n${check.expected_output}"
            !output_ok ->
                "还差一点。输出里应该包含：${check.must_contain.joinToString("、")}"
            else ->
                "输出对了，但练习要求你真的用上 ${missing.joinToString("、") { "`$it`" }} —— 不能只把答案打印出来哦。"
        }
        return exercise_result(passed, true, run.program_output.joinToString("\n").trimEnd(), message)
    }

    /**
     * 写入 scratch 的 main.go 并 `go run`，进程超时按未通过处理。
     */
    private suspend fun run_in_scratch(code: String, dir: File = scratch_dir): scratch_run = run_mutex.withLock {
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            File(dir, "main.go").writeText(code)
        val result = processes.run(
            ProcessSpec(
                command = "go run main.go",
                workingDir = dir.absolutePath,
                timeoutMillis = RUN_TIMEOUT_MS
            )
        )
        val raw_output = result.stdout + "\n" + result.stderr
        if (result.timedOut) {
            return@withContext scratch_run(
                exit_ok = false,
                raw_output = raw_output + "\n运行超时（${RUN_TIMEOUT_MS / 1000}s），检查是否有死循环或阻塞",
                program_output = emptyList()
            )
        }
        scratch_run(
            exit_ok = result.exitCode == 0,
            raw_output = raw_output,
            program_output = result.stdout.lineSequence().mapNotNull { extract_program_output(it) }.toList()
        )
        }
    }

    private data class scratch_run(
        val exit_ok: Boolean,
        val raw_output: String,
        val program_output: List<String>
    )

    private fun normalize(s: String, case_sensitive: Boolean): String {
        val t = s.replace("\r\n", "\n").lines().joinToString("\n") { it.trimEnd() }.trim()
        return if (case_sensitive) t else t.lowercase()
    }

    /**
     * 进程服务返回的 stdout 已是程序自身输出（无外壳前缀、无欢迎语），
     * 这里只兜底过滤容器环境可能混入的外壳欢迎语。
     */
    internal fun extract_program_output(line: String): String? {
        val trimmed = line.trimStart()
        if (trimmed.equals("Welcome To GoStudio Terminal", ignoreCase = true)) return null
        return line
    }
}

/**
 * 反硬编码检查（移植自 CodeAssist missingConstructs）：
 * 源码剥掉注释与字符串内容、去空白后，required 里的每个构造都必须出现，
 * 否则学习者可以用 `fmt.Println("5")` 骗过输出比对。
 */
internal fun missing_constructs(code: String, required: List<String>): List<String> {
    if (required.isEmpty()) return emptyList()
    val stripped = strip_comments_and_strings(code).filterNot { it.isWhitespace() }
    return required.filter { pat -> !stripped.contains(pat.filterNot { it.isWhitespace() }) }
}

/** 去掉行注释、块注释以及字符串字面量的内容（保留引号本身）。 */
internal fun strip_comments_and_strings(code: String): String {
    val sb = StringBuilder(code.length)
    var i = 0
    val n = code.length
    while (i < n) {
        val c = code[i]
        when {
            c == '/' && i + 1 < n && code[i + 1] == '/' -> {
                i += 2
                while (i < n && code[i] != '\n') i++
            }
            c == '/' && i + 1 < n && code[i + 1] == '*' -> {
                i += 2
                while (i < n && !(code[i] == '*' && i + 1 < n && code[i + 1] == '/')) i++
                i = (i + 2).coerceAtMost(n)
            }
            c == '"' || c == '`' || c == '\'' -> {
                sb.append(c)
                i++
                while (i < n && code[i] != c && code[i] != '\n') {
                    if (code[i] == '\\') i++
                    i++
                }
                if (i < n && code[i] == c) {
                    sb.append(c)
                    i++
                }
            }
            else -> {
                sb.append(c)
                i++
            }
        }
    }
    return sb.toString()
}

/**
 * 与 [strip_comments_and_strings] 同一套状态机，但返回「代码区间」：
 * 不属于注释、也不属于字符串字面量（含引号本身）的字符范围。
 * 归一化等源码改写只在代码区间内生效，避免动到字符串 / 注释里的内容。
 */
internal fun code_regions(code: String): List<IntRange> {
    val regions = mutableListOf<IntRange>()
    var start = -1
    var i = 0
    val n = code.length
    fun close(end_exclusive: Int) {
        if (start >= 0 && end_exclusive > start) regions.add(start until end_exclusive)
        start = -1
    }
    while (i < n) {
        val c = code[i]
        when {
            c == '/' && i + 1 < n && code[i + 1] == '/' -> {
                close(i)
                i += 2
                while (i < n && code[i] != '\n') i++
            }
            c == '/' && i + 1 < n && code[i + 1] == '*' -> {
                close(i)
                i += 2
                while (i < n && !(code[i] == '*' && i + 1 < n && code[i + 1] == '/')) i++
                i = (i + 2).coerceAtMost(n)
            }
            c == '"' || c == '`' || c == '\'' -> {
                close(i)
                i++
                while (i < n && code[i] != c && code[i] != '\n') {
                    if (code[i] == '\\') i++
                    i++
                }
                if (i < n && code[i] == c) i++
            }
            else -> {
                if (start < 0) start = i
                i++
            }
        }
    }
    close(n)
    return regions
}
