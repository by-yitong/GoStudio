package com.gostudio.ai.tools

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import org.junit.Test

class file_tools_test {

    @Test
    fun `同前缀的兄弟目录不允许访问`() {
        val root = Files.createTempDirectory("proj").toFile()
        val evil = Files.createTempDirectory("proj-evil").toFile()
        val secret = java.io.File(evil, "secret.txt").apply { writeText("x") }

        assertThat(resolve_in_project(root, secret.absolutePath)).isNull()
        assertThat(resolve_in_project(root, "../${evil.name}/secret.txt")).isNull()
    }

    @Test
    fun `项目根内的相对与绝对路径允许访问`() {
        val root = Files.createTempDirectory("proj").toFile()
        val file = java.io.File(root, "a.txt").apply { writeText("x") }

        assertThat(resolve_in_project(root, "a.txt")).isEqualTo(file.canonicalFile)
        assertThat(resolve_in_project(root, file.absolutePath)).isEqualTo(file.canonicalFile)
        assertThat(resolve_in_project(root, "./a.txt")).isEqualTo(file.canonicalFile)
    }

    @Test
    fun `根路径本身允许_越级拒绝`() {
        val root = Files.createTempDirectory("proj").toFile()
        val outside = Files.createTempDirectory("outside").toFile()

        assertThat(resolve_in_project(root, ".")).isEqualTo(root.canonicalFile)
        assertThat(resolve_in_project(root, "../${outside.name}")).isNull()
        assertThat(resolve_in_project(root, "..")).isNull()
    }
}
