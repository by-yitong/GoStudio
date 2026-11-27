package com.jmwl.gostudio.toolchain

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

object toolchain_archive_downloader {

    suspend fun download(
        url: String,
        target: File,
        on_progress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
        on_error: (message: String) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        download_blocking(url, target, on_progress, on_error) { !coroutineContext.isActive }
    }

    private fun download_blocking(
        url: String,
        target: File,
        on_progress: (Long, Long) -> Unit,
        on_error: (String) -> Unit,
        is_cancelled: () -> Boolean
    ): Boolean {
        var connection: HttpURLConnection? = null
        var input: InputStream? = null
        var output: FileOutputStream? = null
        val temp_file = File(target.parentFile, target.name + ".download")
        return try {
            target.parentFile?.mkdirs()
            if (temp_file.exists()) temp_file.delete()

            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = connect_timeout_millis
            connection.readTimeout = read_timeout_millis
            connection.instanceFollowRedirects = true
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "GoStudio/1.0")
            connection.connect()
            if (connection.responseCode !in 200..299) {
                on_error("HTTP ${connection.responseCode}")
                return false
            }

            val total_size = connection.contentLengthLong.coerceAtLeast(0)
            input = connection.inputStream
            output = FileOutputStream(temp_file)

            val buffer = ByteArray(buffer_size)
            var downloaded = 0L
            var last_report_time = System.currentTimeMillis()
            while (true) {
                if (is_cancelled()) throw CancellationException("下载已取消")
                val read = input.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                downloaded += read
                val now = System.currentTimeMillis()
                if (now - last_report_time >= report_interval_millis) {
                    on_progress(downloaded, total_size)
                    last_report_time = now
                }
            }

            output.flush()
            output.close()
            output = null
            on_progress(downloaded, total_size)
            if (target.exists()) target.delete()
            if (!temp_file.renameTo(target)) {
                temp_file.copyTo(target, overwrite = true)
                temp_file.delete()
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            on_error(e.message ?: e.javaClass.simpleName)
            false
        } finally {
            runCatching { connection?.disconnect() }
            runCatching { input?.close() }
            runCatching { output?.close() }
        }
    }

    fun sha256_of(file: File): String? {
        if (!file.exists()) return null
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(buffer_size)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    private const val connect_timeout_millis = 30_000
    private const val read_timeout_millis = 60_000
    private const val buffer_size = 64 * 1024
    private const val report_interval_millis = 200L
}
