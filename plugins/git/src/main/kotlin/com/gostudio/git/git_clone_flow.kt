package com.gostudio.git

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

private const val clone_timeout_millis = 600_000L
private const val remote_heads_timeout_millis = 20_000L

internal class git_clone_flow(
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
        on_progress: (Int) -> Unit,
        on_stage: (String) -> Unit = {}
    ): Boolean {
        if (!is_git_available()) {
            on_log("Git 未安装，请先到「工具」页安装 Git")
            return false
        }
        on_log("仓库：$repository_url")
        on_log("目标：$destination_name")
        val project_dir = File(projects_root, destination_name)
        return try {
            finish_clone(
                project_dir,
                run_command(projects_root, clone_command_text(repository_url, branch, destination_name), on_log, on_progress, on_stage),
                on_log,
                on_progress
            )
        } catch (error: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { project_dir.deleteRecursively() }
            throw error
        }
    }

    suspend fun clone_with_command(
        projects_root: File,
        command: String,
        on_log: (String) -> Unit,
        on_progress: (Int) -> Unit,
        on_stage: (String) -> Unit = {}
    ): File? {
        val typed = command.trim()
        val parts = parse_clone_command(typed)
        if (parts == null) {
            on_log("指令无法识别：需要是一条 git clone 命令")
            return null
        }
        if (!is_git_available()) {
            on_log("Git 未安装，请先到「工具」页安装 Git")
            return null
        }
        val directory = parts.directory.ifBlank {
            sanitize_directory_name(clone_base_name(parts.repository) ?: "github-project", "github-project")
        }
        val expected = File(projects_root, directory)
        val before = withContext(Dispatchers.IO) { directory_names(projects_root) }
        val occupied = withContext(Dispatchers.IO) { expected.isDirectory && !expected.list().isNullOrEmpty() }
        if (occupied) {
            on_log("目录 $directory 已经存在而且不是空的，换一个目录名")
            return null
        }
        val arguments = clone_command_words(typed).joinToString(" ") { shell_quote(it) }
        val line = "git -c core.quotepath=false -c color.ui=never $arguments" +
            if (parts.directory.isBlank()) " ${shell_quote(directory)}" else ""
        return try {
            val cloned = run_command(projects_root, line, on_log, on_progress, on_stage)
            val created = withContext(Dispatchers.IO) { directories_created_since(projects_root, before) }
            if (!cloned) {
                on_progress(100)
                withContext(Dispatchers.IO) { created.forEach { it.deleteRecursively() } }
                return null
            }
            val project_dir = withContext(Dispatchers.IO) {
                (listOf(expected) + created.filter { it != expected }).firstOrNull { has_go_mod(it) }
            }
            if (project_dir == null) {
                on_progress(100)
                on_log("指令执行完了，但没找到带 go.mod 的项目目录")
                withContext(Dispatchers.IO) { created.forEach { it.deleteRecursively() } }
                return null
            }
            on_progress(92)
            project_dir
        } catch (error: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) {
                directories_created_since(projects_root, before).forEach { it.deleteRecursively() }
            }
            throw error
        }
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

    private suspend fun run_command(
        projects_root: File,
        command: String,
        on_log: (String) -> Unit,
        on_progress: (Int) -> Unit,
        on_stage: (String) -> Unit
    ): Boolean {
        on_progress(8)
        var shown = 8
        val execution = runner.execute_with_progress(
            command = command,
            working_dir = projects_root.absolutePath,
            env = auth.authentication_environment(),
            timeout_ms = clone_timeout_millis,
            on_log = on_log
        ) { progress ->
            on_stage(git_progress_label(progress))
            val value = clone_progress_percent(progress).coerceIn(10, 88)
            if (value > shown) {
                shown = value
                on_progress(value)
            }
        }
        if (!execution.ok) {
            on_log(execution.output.ifBlank { "克隆失败" })
            return false
        }
        on_progress(90)
        return true
    }

    private suspend fun finish_clone(
        project_dir: File,
        cloned: Boolean,
        on_log: (String) -> Unit,
        on_progress: (Int) -> Unit
    ): Boolean {
        if (!cloned) {
            on_progress(100)
            withContext(Dispatchers.IO) { project_dir.deleteRecursively() }
            return false
        }
        val is_project = withContext(Dispatchers.IO) { has_go_mod(project_dir) }
        if (!is_project) {
            on_progress(100)
            on_log("仓库根目录缺少 go.mod，不是可打开的 Go 项目")
            withContext(Dispatchers.IO) { project_dir.deleteRecursively() }
            return false
        }
        on_progress(92)
        return true
    }

    private fun directory_names(projects_root: File): Set<String> =
        projects_root.list()?.toSet().orEmpty()

    private fun directories_created_since(projects_root: File, before: Set<String>): List<File> =
        projects_root.listFiles()
            ?.filter { it.isDirectory && it.name !in before }
            .orEmpty()
}
