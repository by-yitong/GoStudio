package com.gostudio.appui.runtime

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.jmwl.gostudio.pluginapi.ProcessHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class runtime_bridge(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val on_ui_log: (String) -> Unit,
    private val on_exit: (Int) -> Unit
) {
    interface protocol_handler {
        fun on_set_text(vid: String, text: String)
        fun on_set_image(vid: String, url: String)
        fun on_get_text(vid: String): String
        fun on_set_property(vid: String, name: String, value: org.json.JSONObject): String
        fun on_get_property(vid: String, name: String): String
        fun on_invoke(vid: String, action: String, value: org.json.JSONObject): String
        fun on_system_call(action: String, msg: JSONObject): String
        fun on_quit()
    }

    private val main_handler = Handler(Looper.getMainLooper())
    @Volatile private var closed = false
    private var handle: ProcessHandle? = null
    private var writer: BufferedWriter? = null
    private val write_lock = Any()
    private val reader_jobs = mutableListOf<Job>()

    fun start(process: ProcessHandle, handler: protocol_handler) {
        check(writer == null) { "bridge already started" }
        val proc = process
        handle = process
        writer = process.stdin?.let { BufferedWriter(OutputStreamWriter(it, Charsets.UTF_8)) }

        val stdout_job = scope.launch(Dispatchers.IO) {
            try {
                for (line in proc.stdout) {
                    if (closed) break
                    if (line.isBlank()) continue
                    handle_line(line, handler)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!closed) log_ui("桥接读取错误: ${e.message}")
            }
        }
        val stderr_job = scope.launch(Dispatchers.IO) {
            try {
                for (line in proc.stderr) {
                    if (closed) break
                    log_ui(line)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        reader_jobs += stdout_job
        reader_jobs += stderr_job
        reader_jobs += scope.launch {
            val code = try {
                proc.awaitExit()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                -1
            }
            if (!closed) {
                await_reader_jobs(stdout_job, stderr_job)
                log_ui("程序已退出 (code $code)")
                main_handler.post { on_exit(code) }
            }
        }
    }

    fun send_event(id: String, event: String, text: String = "", number: Double = 0.0, checked: Boolean = false) {
        send(
            JSONObject()
                .put("op", "event")
                .put("vid", id)
                .put("event", event)
                .put("text", text)
                .put("number", number)
                .put("boolean", checked)
        )
    }

    fun send_lifecycle(event: String) {
        send_event("", event)
    }

    fun stop() {
        if (closed) return
        closed = true
        runCatching { handle?.stop() }
        reader_jobs.forEach { runCatching { it.cancel() } }
        reader_jobs.clear()
    }

    private fun handle_line(line: String, handler: protocol_handler) {
        val msg = runCatching { JSONObject(line) }.getOrNull() ?: run {
            log_ui(line)
            return
        }
        when (msg.optString("op")) {
            "set_text" -> {
                val vid = msg.optString("vid")
                val text = msg.optString("text")
                post_to_main { handler.on_set_text(vid, text) }
                send_ack(msg.optLong("seq"))
            }
            "set_image" -> {
                val vid = msg.optString("vid")
                val url = msg.optString("text")
                post_to_main { handler.on_set_image(vid, url) }
                send_ack(msg.optLong("seq"))
            }
            "set_property" -> {
                val vid = msg.optString("vid")
                val name = msg.optString("action")
                val result = fetch_on_main { handler.on_set_property(vid, name, msg) }
                send_ack(msg.optLong("seq"), ok = result != null, text = result ?: "error")
            }
            "get_property" -> {
                val vid = msg.optString("vid")
                val name = msg.optString("action")
                val result = fetch_on_main { handler.on_get_property(vid, name) }
                send_ack(msg.optLong("seq"), ok = result != null, text = result ?: "error")
            }
            "invoke" -> {
                val vid = msg.optString("vid")
                val action = msg.optString("action")
                val result = fetch_on_main { handler.on_invoke(vid, action, msg) }
                send_ack(msg.optLong("seq"), ok = result != null, text = result ?: "error")
            }
            "get_text" -> {
                val vid = msg.optString("vid")
                val text = fetch_on_main { handler.on_get_text(vid) } ?: ""
                send_ack(msg.optLong("seq"), text = text)
            }
            "log" -> {
                log_ui(msg.optString("text"))
                send_ack(msg.optLong("seq"))
            }
            "system" -> {
                val action = msg.optString("action")
                val result = fetch_on_main { handler.on_system_call(action, msg) }
                send_ack(msg.optLong("seq"), ok = result != null, text = result)
            }
            "quit" -> {
                send_ack(msg.optLong("seq"))
                post_to_main { handler.on_quit() }
            }
        }
    }

    private fun post_to_main(block: () -> Unit) {
        main_handler.post(block)
    }

    private fun fetch_on_main(block: () -> String): String? {
        val task = FutureTask(block)
        main_handler.post(task)
        return try {
            task.get(5, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.w("runtime_bridge", "main thread fetch timeout", e)
            null
        }
    }

    private fun send_ack(seq: Long, ok: Boolean = true, text: String? = null) {
        val ack = JSONObject().put("op", "ack").put("seq", seq).put("ok", ok)
        if (text != null) ack.put("text", text)
        send(ack)
    }

    private fun send(json: JSONObject) {
        val w = writer ?: return
        try {
            synchronized(write_lock) {
                w.write(json.toString())
                w.write("\n")
                w.flush()
            }
        } catch (e: Exception) {
            if (!closed) Log.w("runtime_bridge", "send failed", e)
        }
    }

    private fun log_ui(message: String) {
        main_handler.post { on_ui_log(message) }
    }
}

suspend fun await_reader_jobs(stdout_job: Job, stderr_job: Job, timeout_millis: Long = 2_000) {
    withTimeoutOrNull(timeout_millis) {
        stdout_job.join()
        stderr_job.join()
    }
}
