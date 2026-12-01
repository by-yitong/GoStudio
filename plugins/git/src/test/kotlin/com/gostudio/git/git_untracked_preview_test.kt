package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class git_untracked_preview_test {

    @Test
    fun `a binary file bigger than the sniff window is reported as binary`() {
        val apk = ByteArray(20_000) { 0x50 }
        apk[4] = 0
        apk[9_000] = 0

        val text = git_untracked_preview(ByteArrayInputStream(apk), apk.size.toLong())

        assertThat(text).isEqualTo("这是二进制文件,没有可显示的文本内容")
    }

    @Test
    fun `a new text file is shown as added lines`() {
        val source = "package main\n\nfunc main() {}\n"

        val text = git_untracked_preview(ByteArrayInputStream(source.toByteArray()), source.length.toLong())

        assertThat(text).isEqualTo("+package main\n+\n+func main() {}\n+")
    }

    @Test
    fun `an empty file is a single empty added line`() {
        val text = git_untracked_preview(ByteArrayInputStream(byteArrayOf()), 0L)

        assertThat(text).isEqualTo("+")
    }

    @Test
    fun `a file bigger than the read limit is cut and says so`() {
        val source = "x".repeat(git_untracked_preview_read_limit)

        val text = git_untracked_preview(ByteArrayInputStream(source.toByteArray()), source.length + 1000L)

        assertThat(text).startsWith("+xxx")
        assertThat(text).endsWith("... (文件过大已截断)")
        assertThat(text).doesNotContain("y")
    }

    @Test
    fun `a stream that ends early does not fail`() {
        val short = object : InputStream() {
            var sent = false
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent) return -1
                sent = true
                b[off] = 'a'.code.toByte()
                return 1
            }
        }

        val text = git_untracked_preview(short, 5000L)

        assertThat(text).isEqualTo("+a\n... (文件过大已截断)")
    }
}
