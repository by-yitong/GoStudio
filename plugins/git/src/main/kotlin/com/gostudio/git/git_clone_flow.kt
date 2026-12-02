package com.gostudio.git

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

private const val clone_timeout_millis = 600_000L
private const val remote_heads_timeout_millis = 20_000L

class git_clone_flow(
    private val runner: git_stream_executor,
    private val auth: git_auth_manager,
    private val is_git_available: suspend () -> Boolean
) {

    /** 流式克隆:边执行边回输出与进度,失败、缺 go.mod 或被取消时清掉半成品目录再返回。 */
    suspend fun clone_repository(
        projects_root: File,
        destination_name: String,
        repository_url: String,
        branch: String,
        on_log: (String) -> Unit,
        on_progress: (Int) -> Unit
    ): Boolean {
        if (!is_git_available()) {
            on_log("Git 未安装，请先到「工具」页安装 Git")
            return false
        }
        on_log("仓库：$repository_url")
        on_log("目标：$destination_name")
        return run_clone(
            projects_root = projects_root,
            destination_name = destination_name,
            command = clone_command_text(repository_url, branch, destination_name),
            on_log = on_log,
            on_progress = on_progress
        )
    }

    suspend fun clone_with_command(
        projects_root: File,
        command: String,
        on_log: (String) -> Unit,
        on_progress: (Int) -> Unit
    ): Boolean {
        val parts = parse_clone_command(command)
        if (parts == null) {
            on_log("命令无法识别：需要是一条 git clone 命令")
            return false
        }
        if (!is_git_available()) {
            on_log("Git 未安装，请先到「工具」页安装 Git")
            return false
        }
        val directory = parts.directory.ifBlank {
            sanitize_directory_name(clone_base_name(parts.repository) ?: "github-project", "github-project")
        }
        val project_dir = File(projects_root, directory)
        val occupied = withContext(Dispatchers.IO) { project_dir.isDirectory && !project_dir.list().isNullOrEmpty() }
        if (occupied) {
            on_log("目录 $directory 已经存在而且不是空的，换一个目录名")
            return false
        }
        val arguments = clone_command_words(command).joinToString(" ") { shell_quote(it) }
        val line = "git -c core.quotepath=false -c color.ui=never $arguments" +
            if (parts.directory.isBlank()) " ${shell_quote(directory)}" else ""
        return run_clone(projects_root, directory, line, on_log, on_progress)
    }

    internal suspend fun remote_heads(repository_url: String, working_dir: String?): git_remote_heads_result {
        val url = repository_url.trim()
        if (!is_valid_repository_url(url)) return git_remote_heads_result(null, null)
        if (!is_git_available()) return git_remote_heads_result(null, "Git 未安装")
        val execution = runner.execute(
            command = "git -c core.quotepath=false ls-remote --symref ${shell_quote(url)} HEAD 'refs/heads/*'",
            working_dir = working_dir,
            env = auth.authentication_environment(),
            timeout_ms = remote_heads_timeout_millis,
            on_log = {}
        )
        if (execution.ok) return git_remote_heads_result(parse_remote_heads(execution.output), null)
        val reason = execution.output.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }
        return git_remote_heads_result(
            null,
            when (reason) {
                null -> "连接失败"
                "克隆超时" -> "连接超时"
                else -> reason.take(80)
            }
        )
    }

    private suspend fun run_clone(
        projects_root: File,
        destination_name: String,
        command: String,
        on_log: (String) -> Unit,
        on_progress: (Int) -> Unit
    ): Boolean {
        val project_dir = File(projects_root, destination_name)
        try {
            on_progress(8)
            val execution = runner.execute(
                command = command,
                working_dir = projects_root.absolutePath,
                env = auth.authentication_environment(),
                timeout_ms = clone_timeout_millis,
                on_log = on_log
            )
            if (!execution.ok) {
                on_progress(100)
                on_log(execution.output.ifBlank { "克隆失败" })
                withContext(Dispatchers.IO) { project_dir.deleteRecursively() }
                return false
            }
            on_progress(70)
            if (!has_go_mod(project_dir)) {
                on_progress(100)
                on_log("仓库根目录缺少 go.mod，不是可打开的 Go 项目")
                withContext(Dispatchers.IO) { project_dir.deleteRecursively() }
                return false
            }
            on_progress(88)
            return true
        } catch (error: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { project_dir.deleteRecursively() }
            throw error
        }
    }
}
