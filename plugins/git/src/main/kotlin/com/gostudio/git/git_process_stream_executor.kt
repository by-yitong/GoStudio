package com.gostudio.git

import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.Processes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 走 Processes.start 的流式执行器:两路输出按行实时回调,超时或取消都保证停进程。 */
class git_process_stream_executor(private val processes: Processes) : git_stream_executor {

    /** 执行单条命令:stdout/stderr 并发收集并按行回调,返回退出码与合并输出;超时按失败返回。 */
    override suspend fun execute(
        command: String,
        working_dir: String?,
        env: Map<String, String>,
        timeout_ms: Long,
        on_log: (String) -> Unit
    ): git_execution {
        val handle = processes.start(
            ProcessSpec(command = command, workingDir = working_dir, env = env)
        )
        try {
            suspend fun collect(): git_execution = coroutineScope {
                val output = StringBuilder()
                fun sink(line: String) {
                    output.appendLine(line)
                    normalize_line(line)?.let(on_log)
                }
                val out_job = launch { for (line in handle.stdout) sink(line) }
                val err_job = launch { for (line in handle.stderr) sink(line) }
                val code = handle.awaitExit()
                out_job.join()
                err_job.join()
                git_execution(ok = code == 0, output = output.toString())
            }
            val result = if (timeout_ms > 0) withTimeoutOrNull(timeout_ms) { collect() } else collect()
            if (result == null) {
                return git_execution(false, "克隆超时")
            }
            return result
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                handle.stop()
            }
        }
    }
}
