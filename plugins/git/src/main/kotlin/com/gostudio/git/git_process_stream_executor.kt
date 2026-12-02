package com.gostudio.git

import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.Processes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val stream_breaks = Regex("[\\r\\n]+")

/** 走 Processes.start 的流式执行器:两路输出按行实时回调,超时或取消都保证停进程。 */
internal class git_process_stream_executor(private val processes: Processes) : git_stream_executor {

    /** 执行单条命令:stdout/stderr 并发收集并按行回调,返回退出码与合并输出;超时按失败返回。 */
    override suspend fun execute(
        command: String,
        working_dir: String?,
        env: Map<String, String>,
        timeout_ms: Long,
        on_log: (String) -> Unit
    ): git_execution = execute_with_progress(command, working_dir, env, timeout_ms, on_log) { }

    /** 同上,另外识别错误流里 git 的进度行(接收对象、解析增量等),同一阶段只回调增长的百分比,进度行不写进日志。 */
    override suspend fun execute_with_progress(
        command: String,
        working_dir: String?,
        env: Map<String, String>,
        timeout_ms: Long,
        on_log: (String) -> Unit,
        on_progress: (git_progress) -> Unit
    ): git_execution {
        val handle = processes.start(
            ProcessSpec(command = command, workingDir = working_dir, env = env)
        )
        try {
            suspend fun collect(): git_execution = coroutineScope {
                val output = StringBuilder()
                fun record(segment: String) {
                    output.appendLine(segment)
                    normalize_line(segment)?.let(on_log)
                }
                val out_job = launch {
                    for (line in handle.stdout) {
                        line.split(stream_breaks).filter { it.isNotBlank() }.forEach(::record)
                    }
                }
                val err_job = launch {
                    val reported = HashMap<String, Int>()
                    for (line in handle.stderr) {
                        for (segment in line.split(stream_breaks)) {
                            val progress = parse_git_progress(segment)
                            if (progress == null) {
                                if (segment.isNotBlank()) record(segment)
                            } else if (progress.percent > (reported[progress.stage] ?: -1)) {
                                reported[progress.stage] = progress.percent
                                on_progress(progress)
                            }
                        }
                    }
                }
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
