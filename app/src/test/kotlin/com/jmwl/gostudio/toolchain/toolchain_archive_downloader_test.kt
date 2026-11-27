package com.jmwl.gostudio.toolchain

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test

class toolchain_archive_downloader_test {

    @Test
    fun `取消后下载尽快停止而不是跑完整个文件`() = runBlocking {
        val server = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val accept_job = launch(Dispatchers.IO) {
            val client = server.accept()
            val reader = client.getInputStream().bufferedReader()
            while (reader.readLine()?.isNotEmpty() == true) {
            }
            val output: OutputStream = client.getOutputStream()
            output.write("HTTP/1.1 200 OK\r\nContent-Length: 10000000\r\nConnection: close\r\n\r\n".toByteArray())
            output.flush()
            try {
                repeat(1000) {
                    output.write(ByteArray(10_000))
                    output.flush()
                    Thread.sleep(20)
                }
            } catch (_: Exception) {
            } finally {
                client.close()
            }
        }
        try {
            val target = File.createTempFile("download-cancel", ".bin")
            target.deleteOnExit()
            val job = launch(Dispatchers.IO) {
                toolchain_archive_downloader.download(url = "http://127.0.0.1:${server.localPort}/big", target = target)
            }
            delay(500)
            val cancelled_at = System.currentTimeMillis()
            job.cancelAndJoin()
            val elapsed = System.currentTimeMillis() - cancelled_at

            assertThat(elapsed).isAtMost(3_000)
            accept_job.cancel()
        } finally {
            server.close()
        }
    }
}
