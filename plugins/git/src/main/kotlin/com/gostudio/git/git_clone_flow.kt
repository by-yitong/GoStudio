package com.gostudio.git

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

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
        val project_dir = File(projects_root, destination_name)
        try {
            on_log("仓库：$repository_url")
            on_log("目标：${project_dir.name}")
            on_progress(8)
            val branch_flag = if (branch.isBlank()) "" else "--branch ${shell_quote(branch.trim())} "
            val command = "git -c core.quotepath=false -c color.ui=never clone " +
                "--depth=1 --single-branch $branch_flag" +
                "${shell_quote(repository_url)} ${shell_quote(destination_name)}"
            val environment = auth.authentication_environment()
            val execution = runner.execute(
                command = command,
                working_dir = projects_root.absolutePath,
                env = environment,
                timeout_ms = 600_000L,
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
