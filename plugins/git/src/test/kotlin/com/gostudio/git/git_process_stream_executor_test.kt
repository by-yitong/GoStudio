package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ProcessHandle
import com.jmwl.gostudio.pluginapi.ProcessResult
import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.Processes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

private class fake_process_handle : ProcessHandle {
    private val exit = CompletableDeferred<Int>()
    override val stdin: OutputStream? = null
    override val stdout = Channel<String>(Channel.UNLIMITED)
    override val stderr = Channel<String>(Channel.UNLIMITED)
    override val exitCode = MutableStateFlow<Int?>(null)
    val stopped = AtomicBoolean(false)

    override suspend fun awaitExit(): Int = exit.await()

    override fun stop() {
        if (stopped.compareAndSet(false, true)) {
            exit.complete(137)
            stdout.close()
            stderr.close()
        }
    }

    fun finish(code: Int, out: List<String> = emptyList(), err: List<String> = emptyList()) {
        out.forEach { stdout.trySend(it) }
        err.forEach { stderr.trySend(it) }
        stdout.close()
        stderr.close()
        exit.complete(code)
        exitCode.value = code
    }
}

private class fake_processes(private val handle: fake_process_handle) : Processes {
    var last_spec: ProcessSpec? = null

    override fun guestPath(hostPath: String): String? = null

    override suspend fun run(spec: ProcessSpec): ProcessResult = ProcessResult(0, "", "", false)

    override suspend fun start(spec: ProcessSpec): ProcessHandle {
        last_spec = spec
        return handle
    }
}

class git_process_stream_executor_test {

    @Test
    fun `collects both streams and reports exit`() = runBlocking {
        val handle = fake_process_handle()
        val logs = mutableListOf<String>()
        val executor = git_process_stream_executor(fake_processes(handle))
        handle.finish(0, out = listOf("Cloning into 'repo'..."), err = listOf("remote: Enumerating objects"))
        val execution = executor.execute("git clone x", "/home", emptyMap(), 5_000L) { logs.add(it) }
        assertThat(execution.ok).isTrue()
        assertThat(execution.output).contains("Cloning into 'repo'...")
        assertThat(execution.output).contains("remote: Enumerating objects")
        assertThat(logs).containsExactly("Cloning into 'repo'...", "remote: Enumerating objects")
        assertThat(handle.stopped.get()).isTrue()
    }

    @Test
    fun `progress lines are reported once per step and kept out of the log`() = runBlocking<Unit> {
        val handle = fake_process_handle()
        val logs = mutableListOf<String>()
        val reported = mutableListOf<git_progress>()
        val executor = git_process_stream_executor(fake_processes(handle))
        handle.finish(
            0,
            err = listOf(
                "Cloning into 'repo'...\r",
                "remote: Enumerating objects: 5, done.\nReceiving objects:  20% (1/5)\rReceiving objects:  20% (1/5)\rReceiving objects:  40% (2/5), 1 KiB | 0 bytes/s\r",
                "Resolving deltas:  50% (1/2)\rResolving deltas: 100% (2/2), done.",
                "fatal-looking text: Receiving objects: not a number"
            )
        )
        val execution = executor.execute_with_progress("git clone x", null, emptyMap(), 5_000L, { logs.add(it) }) { reported.add(it) }

        assertThat(execution.ok).isTrue()
        assertThat(reported).containsExactly(
            git_progress("receiving", 20),
            git_progress("receiving", 40),
            git_progress("resolving", 50),
            git_progress("resolving", 100)
        ).inOrder()
        assertThat(logs).containsExactly("Cloning into 'repo'...", "remote: Enumerating objects: 5, done.", "fatal-looking text: Receiving objects: not a number")
    }

    @Test
    fun `failure exit code is not ok`() = runBlocking {
        val handle = fake_process_handle()
        val executor = git_process_stream_executor(fake_processes(handle))
        handle.finish(128, err = listOf("fatal: repository not found"))
        val execution = executor.execute("git clone x", null, emptyMap(), 5_000L) {}
        assertThat(execution.ok).isFalse()
        assertThat(execution.output).contains("fatal: repository not found")
    }

    @Test
    fun `timeout stops process and reports timeout`() = runBlocking {
        val handle = fake_process_handle()
        val executor = git_process_stream_executor(fake_processes(handle))
        val execution = executor.execute("git clone x", null, emptyMap(), 150L) {}
        assertThat(execution.ok).isFalse()
        assertThat(execution.output).isEqualTo("克隆超时")
        assertThat(handle.stopped.get()).isTrue()
    }

    @Test
    fun `cancellation stops process`() = runBlocking {
        val handle = fake_process_handle()
        val executor = git_process_stream_executor(fake_processes(handle))
        val job = launch { executor.execute("git clone x", null, emptyMap(), 0L) {} }
        delay(150)
        job.cancel()
        job.join()
        assertThat(handle.stopped.get()).isTrue()
    }

    @Test
    fun `spec carries command working dir and env`() = runBlocking {
        val handle = fake_process_handle()
        val processes = fake_processes(handle)
        val executor = git_process_stream_executor(processes)
        handle.finish(0)
        executor.execute("git clone x", "/projects", mapOf("GIT_ASKPASS" to "/askpass"), 5_000L) {}
        assertThat(processes.last_spec?.command).isEqualTo("git clone x")
        assertThat(processes.last_spec?.workingDir).isEqualTo("/projects")
        assertThat(processes.last_spec?.env).isEqualTo(mapOf("GIT_ASKPASS" to "/askpass"))
    }
}
