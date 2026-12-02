package com.gostudio.git

/** 一条命令的执行结果:ok = 正常退出且未超时;output 为两路输出合并的原文。 */
data class git_execution(val ok: Boolean, val output: String)

/** 执行容器内命令的抽象:真实实现走 Processes.run,测试注入假执行器。 */
fun interface git_executor {
    suspend fun execute(
        command: String,
        working_dir: String?,
        env: Map<String, String>,
        timeout_ms: Long
    ): git_execution
}

/** 边执行边输出日志的执行抽象:真实实现走 Processes.start,克隆用它拿实时日志;能识别 git 进度的实现再覆盖 [execute_with_progress]。 */
internal fun interface git_stream_executor {
    suspend fun execute(
        command: String,
        working_dir: String?,
        env: Map<String, String>,
        timeout_ms: Long,
        on_log: (String) -> Unit
    ): git_execution

    suspend fun execute_with_progress(
        command: String,
        working_dir: String?,
        env: Map<String, String>,
        timeout_ms: Long,
        on_log: (String) -> Unit,
        on_progress: (git_progress) -> Unit
    ): git_execution = execute(command, working_dir, env, timeout_ms, on_log)
}

/** git 变更条目:path 相对项目根。 */
data class git_change_entry(
    val path: String,
    val staged_status: Char,
    val worktree_status: Char
) {
    val is_untracked: Boolean get() = worktree_status == '?'
    val is_staged: Boolean get() = staged_status != ' ' && staged_status != '?'
    val is_modified: Boolean get() = worktree_status != ' ' && worktree_status != '?'
    val is_conflicted: Boolean get() = git_unmerged_codes.contains("$staged_status$worktree_status")
}

internal val git_unmerged_codes = setOf("DD", "AU", "UD", "UA", "DU", "AA", "UU")
internal const val git_output_channel = "git"

data class git_status_result(
    val branch: String,
    val entries: List<git_change_entry>,
    val ahead_count: Int = 0,
    val behind_count: Int = 0,
    val upstream: String = "",
    val merging: Boolean = false
)

internal fun git_failure_summary(output: String): String {
    val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("hint:") }
    val reason = lines.firstOrNull {
        it.startsWith("error:") || it.startsWith("fatal:") ||
            it.startsWith("! [") || it.startsWith("remote: error")
    } ?: lines.lastOrNull()
    return reason.orEmpty()
        .removePrefix("remote:")
        .trim()
        .removePrefix("error:")
        .removePrefix("fatal:")
        .trim()
        .take(160)
}

internal fun git_failure_message(prefix: String, detail: String): String =
    if (detail.isBlank()) "$prefix，请查看日志" else "$prefix：$detail" + (git_failure_hint(detail)?.let { "（$it）" } ?: "")

internal fun git_failure_hint(detail: String): String? {
    val lowered = detail.lowercase()
    return when {
        "fetch first" in lowered || "non-fast-forward" in lowered -> "远程有你本地没有的提交，先拉取再推送"
        "authentication failed" in lowered || "could not read username" in lowered ||
            "invalid username or password" in lowered || "permission denied" in lowered ||
            "403" in lowered -> "到「设置 → Git」里检查登录方式"
        "could not resolve host" in lowered || "failed to connect" in lowered ||
            "connection timed out" in lowered || "network is unreachable" in lowered ||
            "connection refused" in lowered -> "检查网络；连不上 GitHub 时在「设置 → Git」里填代理"
        "local changes" in lowered && "overwritten" in lowered -> "先提交或贮藏这些改动"
        "ssl" in lowered || "certificate" in lowered -> "在「设置 → Git」里检查代理地址"
        else -> null
    }
}

internal fun git_fetch_notice(output: String): String =
    if (output.isBlank()) "远程没有新提交" else "已获取远程的更新"

internal fun git_pull_notice(output: String): String =
    if (output.contains("already up to date", ignoreCase = true)) "已是最新" else "已拉取并合并"

internal fun git_local_path_remote(url: String): Boolean {
    val value = url.trim()
    return value.startsWith("/") || value.startsWith("file://") ||
        value.startsWith("./") || value.startsWith("../") ||
        (!value.contains("://") && !value.contains(':'))
}

internal fun git_push_unavailable_message(url: String): String? {
    val address = url.trim()
    if (!git_local_path_remote(address)) return null
    return "当前运行环境不能推送到手机本地的仓库路径（$address），拉取不受影响。" +
        "要推送，请把远程仓库换成 GitHub、Gitee 这样的网络地址"
}

/** 规整单行输出：去掉行首回车，空行返回 null。 */
internal fun normalize_line(raw: String): String? =
    raw.trimStart('\r').takeUnless { it.isBlank() }

/** 输出规整：逐行去回车、丢空行后重新合并，并去掉首尾空白。 */
internal fun normalize_output(output: String): String = output
    .lines()
    .mapNotNull { raw -> normalize_line(raw) }
    .joinToString("\n")
    .trim()

class git_manager(
    private val executor: git_executor,
    private val auth: git_auth_manager,
    private val log: (ok: Boolean, message: String) -> Unit = { _, _ -> }
) {

    private var last_failure = ""
    private var last_output = ""

    fun take_output(): String {
        val output = last_output
        last_output = ""
        return output
    }

    fun failure_detail(): String {
        val detail = git_failure_summary(last_failure)
        last_failure = ""
        return detail
    }

    /** git 是否可用（容器内已安装）。 */
    suspend fun is_git_available(): Boolean =
        executor.execute("git --version", null, emptyMap(), 10_000L).ok

    suspend fun run_git(
        project_root: String,
        args: String,
        timeout_ms: Long = COMMAND_TIMEOUT_MS,
        on_command_log: ((String) -> Unit)? = null,
        may_fail: Boolean = false
    ): Pair<Boolean, String> {
        val environment = auth.authentication_environment()
        val command = "git -c core.quotepath=false -c color.ui=never $args"
        val execution = executor.execute(command, project_root, environment, timeout_ms)
        val clean_output = normalize_output(execution.output)
        if (on_command_log != null) {
            clean_output.lineSequence().forEach { line -> on_command_log(line) }
        }
        log_command(args, execution.ok, clean_output, may_fail)
        return execution.ok to clean_output
    }

    /** 测试当前登录配置；SSH 使用 ssh -T，HTTPS Token 走 GitHub API，其他方式可传入测试仓库。 */
    suspend fun test_authentication(
        config: git_auth_config,
        test_repository_url: String = ""
    ): Pair<Boolean, String> {
        if (config.method == git_auth_method.NONE ||
            config.method == git_auth_method.SYSTEM ||
            config.method == git_auth_method.HTTPS_PASSWORD
        ) {
            if (test_repository_url.isBlank()) return false to "请先填写测试仓库地址"
            val execution = executor.execute(
                "git ls-remote --heads -- ${shell_quote(test_repository_url.trim())}",
                "/home",
                auth.authentication_environment(config),
                COMMAND_TIMEOUT_MS
            )
            val clean_output = normalize_output(execution.output)
            return execution.ok to clean_output.ifBlank { if (execution.ok) "认证成功" else "认证失败" }
        }

        if (config.method == git_auth_method.HTTPS_TOKEN || config.method == git_auth_method.GITHUB_OAUTH) {
            val user = auth.github_username(config.token)
            return if (user.isSuccess) true to "GitHub 登录成功：${user.getOrDefault("")}"
            else false to user.exceptionOrNull()?.message.orEmpty()
        }

        val execution = executor.execute(
            "${auth.ssh_command(config)} -T " +
                "-o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new " +
                "git@${shell_quote(config.host.trim().ifBlank { "github.com" })}",
            "/home",
            auth.authentication_environment(config),
            COMMAND_TIMEOUT_MS
        )
        val clean_output = normalize_output(execution.output)
        return (execution.ok || clean_output.contains("successfully authenticated", ignoreCase = true)) to
            clean_output.ifBlank { if (execution.ok) "认证成功" else "认证失败" }
    }

    /** 项目根是否已是 git 仓库。 */
    suspend fun is_repository(project_root: String): Boolean {
        val (ok, out) = run_git(project_root, "rev-parse --is-inside-work-tree", timeout_ms = 8_000L, may_fail = true)
        return ok && out.lineSequence().any { it.trim().equals("true", ignoreCase = true) }
    }

    suspend fun init_repository(project_root: String): Boolean {
        val (init_ok, init_out) = run_git(project_root, "init")
        if (!init_ok) return false
        return ensure_local_identity(project_root, init_out)
    }

    /** 本地仓库没有身份配置时提交会失败；默认补一个仅作用于当前仓库的身份。 */
    internal suspend fun ensure_local_identity(
        project_root: String,
        previous_output: String = ""
    ): Boolean {
        val (name_ok, name) = run_git(project_root, "config --default ${shell_quote("")} --get user.name", timeout_ms = 8_000L)
        val (email_ok, email) = run_git(project_root, "config --default ${shell_quote("")} --get user.email", timeout_ms = 8_000L)
        if (name_ok && name.isNotBlank() && email_ok && email.isNotBlank()) return true

        if (!name_ok || name.isBlank()) {
            val ok = run_git(project_root, "config user.name GoStudio", timeout_ms = 8_000L).first
            if (!ok) return false
        }
        if (!email_ok || email.isBlank()) {
            val ok = run_git(project_root, "config user.email gostudio@local", timeout_ms = 8_000L).first
            if (!ok) return false
        }
        return true
    }

    /** 本地分支名列表。 */
    suspend fun branches(project_root: String): List<String> {
        val (ok, out) = run_git(project_root, "for-each-ref --format=${shell_quote("%(refname:short)")} refs/heads")
        return if (!ok) {
            emptyList()
        } else {
            out.lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    suspend fun checkout(project_root: String, branch: String): Boolean =
        branch.isNotBlank() && !branch.trim().startsWith("-") &&
            run_git(project_root, "checkout ${shell_quote(branch.trim())}").first

    suspend fun create_branch(project_root: String, branch: String): Boolean =
        branch.isNotBlank() && !branch.trim().startsWith("-") &&
            run_git(project_root, "checkout -b ${shell_quote(branch.trim())}").first

    suspend fun push(project_root: String): Boolean =
        run_git(project_root, "push", timeout_ms = 60_000L).first

    suspend fun push_to(project_root: String, remote: String, branch: String, set_upstream: Boolean): Boolean {
        val remote_name = remote.trim()
        val branch_name = branch.trim()
        if (remote_name.isEmpty() || branch_name.isEmpty() || remote_name.startsWith("-") || branch_name.startsWith("-")) {
            return false
        }
        val upstream_flag = if (set_upstream) " -u" else ""
        return run_git(
            project_root,
            "push$upstream_flag ${shell_quote(remote_name)} ${shell_quote(branch_name)}",
            timeout_ms = 120_000L
        ).first
    }

    suspend fun remotes(project_root: String): List<git_remote> {
        val (ok, out) = run_git(project_root, "remote -v", timeout_ms = 8_000L)
        return if (!ok) emptyList() else parse_remotes(out)
    }

    suspend fun add_remote(project_root: String, name: String, url: String): Boolean {
        val remote_name = name.trim()
        val remote_url = url.trim()
        if (remote_name.isEmpty() || remote_url.isEmpty() || remote_name.startsWith("-")) return false
        return run_git(
            project_root,
            "remote add ${shell_quote(remote_name)} ${shell_quote(remote_url)}",
            timeout_ms = 15_000L
        ).first
    }

    suspend fun set_remote_url(project_root: String, name: String, url: String): Boolean {
        val remote_name = name.trim()
        val remote_url = url.trim()
        if (remote_name.isEmpty() || remote_url.isEmpty() || remote_name.startsWith("-")) return false
        return run_git(
            project_root,
            "remote set-url ${shell_quote(remote_name)} ${shell_quote(remote_url)}",
            timeout_ms = 15_000L
        ).first
    }

    suspend fun remove_remote(project_root: String, name: String): Boolean {
        val remote_name = name.trim()
        if (remote_name.isEmpty() || remote_name.startsWith("-")) return false
        return run_git(project_root, "remote remove ${shell_quote(remote_name)}", timeout_ms = 15_000L).first
    }

    suspend fun stop_tracking(project_root: String, path: String): Boolean {
        val target = path.trim()
        if (target.isEmpty() || target.startsWith("-")) return false
        return run_git(project_root, "rm -r --cached -- ${shell_quote(target)}", timeout_ms = 15_000L).first
    }

    suspend fun diff_against_head(project_root: String, path: String): String {
        val (ok, out) = run_git(project_root, "diff --unified=3 HEAD -- ${shell_quote(path)}", timeout_ms = 20_000L)
        if (!ok) return out.ifBlank { "获取 diff 失败" }
        return if (out.length > 200_000) out.take(200_000) + "\n... (diff 过长已截断)" else out.trimEnd()
    }

    /** 返回当前分支、ahead/behind 与变更列表；命令失败时返回空结果。 */
    suspend fun status(project_root: String): git_status_result {
        val (ok, out) = run_git(project_root, "status --porcelain=v1 -b")
        if (!ok) return git_status_result("", emptyList())
        return parse_status_output(out).copy(merging = merge_in_progress(project_root))
    }

    suspend fun merge_in_progress(project_root: String): Boolean =
        run_git(project_root, "rev-parse -q --verify MERGE_HEAD", timeout_ms = 8_000L, may_fail = true).first

    suspend fun resolve_conflict(project_root: String, take_remote: Boolean, paths: List<String>): Boolean {
        if (paths.isEmpty()) return false
        val side = if (take_remote) "--theirs" else "--ours"
        return run_git(project_root, "checkout $side -- ${quote_paths(paths)}", timeout_ms = 15_000L).first
    }

    suspend fun abort_merge(project_root: String): Boolean =
        run_git(project_root, "merge --abort", timeout_ms = 30_000L).first

    suspend fun complete_merge(project_root: String, message: String): Boolean {
        val text = message.trim()
        val args = if (text.isEmpty()) "commit --no-edit" else "commit -m ${shell_quote(text)} --no-status"
        return run_git(project_root, args, timeout_ms = 30_000L).first
    }

    /**
     * 查看文件改动：[cached]=true 看已暂存的 diff。
     * 输出限制在 ~200KB，避免巨型 diff 撑爆 UI。
     */
    suspend fun diff(project_root: String, path: String, cached: Boolean = false): String {
        val cached_flag = if (cached) " --cached" else ""
        val (ok, out) = run_git(project_root, "diff --unified=3$cached_flag -- ${shell_quote(path)}", timeout_ms = 20_000L)
        if (!ok) return out.ifBlank { "获取 diff 失败" }
        return if (out.length > 200_000) out.take(200_000) + "\n... (diff 过长已截断)" else out.trimEnd()
    }

    /** 全部暂存并提交。 */
    suspend fun commit_all(project_root: String, message: String): Boolean {
        if (message.isBlank()) return false
        if (!ensure_local_identity(project_root)) return false
        val (add_ok, add_out) = run_git(project_root, "add -A")
        if (!add_ok) {
            log(false, "git add failed: $add_out")
            return false
        }
        val (commit_ok, commit_out) = run_git(
            project_root,
            "commit -m ${shell_quote(message.trim())}",
            timeout_ms = 20_000L
        )
        if (!commit_ok) {
            log(false, "git commit failed: $commit_out")
            return false
        }
        return true
    }

    /** 只提交已暂存内容（不做任何 add）；message 空或当前无暂存变更时返回 false。 */
    suspend fun commit_staged(project_root: String, message: String): Boolean {
        if (message.isBlank()) return false
        val (cached_ok, cached_out) = run_git(
            project_root,
            "diff --cached --name-only",
            timeout_ms = 8_000L
        )
        if (!cached_ok || cached_out.isBlank()) return false
        if (!ensure_local_identity(project_root)) return false
        val (commit_ok, commit_out) = run_git(
            project_root,
            "commit -m ${shell_quote(message.trim())}",
            timeout_ms = 20_000L
        )
        if (!commit_ok) {
            log(false, "git commit failed: $commit_out")
            return false
        }
        return true
    }

    suspend fun stage(project_root: String, paths: List<String>): Boolean =
        run_git(project_root, "add -- ${quote_paths(paths)}").first

    suspend fun unstage(project_root: String, paths: List<String>): Boolean {
        val quoted = quote_paths(paths)
        val has_head = run_git(
            project_root,
            "rev-parse --verify --quiet HEAD",
            timeout_ms = 8_000L,
            may_fail = true
        ).first
        val args = if (has_head) "reset HEAD -- $quoted" else "rm --cached -- $quoted"
        return run_git(project_root, args).first
    }

    suspend fun discard(project_root: String, paths: List<String>): Boolean =
        run_git(project_root, "checkout -- ${quote_paths(paths)}").first

    suspend fun stage_all(project_root: String): Boolean =
        run_git(project_root, "add -A").first

    /** 相对项目根的展示路径。 */
    fun relative_display_path(project_root: String, path: String): String =
        path.removePrefix(project_root).trimStart('/')

    private fun log_command(args: String, ok: Boolean, output: String, may_fail: Boolean) {
        if (!ok && may_fail) {
            log(true, "git $args => no")
            return
        }
        last_output = output
        if (!ok) last_failure = output
        val summary = output.lineSequence().take(20).joinToString("\n")
        if (ok) {
            log(true, "git $args => exit 0\n$summary")
        } else {
            log(false, "git $args => failed\n$summary")
        }
    }

    companion object {
        const val COMMAND_TIMEOUT_MS = 15_000L
    }
}

/** 解析 `git status --porcelain=v1 -b`。 */
internal fun parse_status_output(out: String): git_status_result {
    var branch = ""
    var upstream = ""
    var ahead_count = 0
    var behind_count = 0
    val entries = mutableListOf<git_change_entry>()
    out.lines().forEach { raw ->
        val line = raw.trimEnd('\r')
        if (line.isBlank()) return@forEach
        if (line.startsWith("##")) {
            val header = line.removePrefix("##").trim()
            ahead_count = Regex("""\[.*?\bahead (\d+)""").find(header)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
                ?: 0
            behind_count = Regex("""\[.*?\bbehind (\d+)""").find(header)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
                ?: 0
            branch = header
                .substringBefore("...")
                .substringBefore('[')
                .trim()
                .removePrefix("No commits yet on")
                .removePrefix("No commits yet -")
                .trim()
            if (header.contains("...")) {
                upstream = header.substringAfter("...").substringBefore('[').trim()
            }
            return@forEach
        }
        if (line.length < 4) return@forEach
        entries += git_change_entry(
            staged_status = line[0],
            worktree_status = line[1],
            path = line.substring(3).trim().removeSurrounding("\"")
        )
    }
    return git_status_result(branch, entries, ahead_count, behind_count, upstream)
}

/** 单词级 shell 引号包裹，值含空格或特殊字符时用单引号包住并转义。 */
internal fun shell_quote(value: String): String =
    if (value.isNotEmpty() && value.none { it in " \t\"'\\$`<>&|;(){}*?[]!~#\n" }) value
    else "'" + value.replace("'", "'\\''") + "'"

internal fun quote_paths(paths: List<String>): String =
    paths.filter { it.isNotBlank() }
        .joinToString(" ") { shell_quote(it) }
