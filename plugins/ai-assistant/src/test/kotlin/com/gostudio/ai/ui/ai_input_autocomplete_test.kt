package com.gostudio.ai.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

/** 输入补全解析（@ 文件 / / 命令模板 / skill） */
class ai_input_autocomplete_test {

    private fun new_dir(): Path = Files.createTempDirectory("ai-ac-test")

    @Test
    fun `no trigger returns null`() {
        val result = compute_completions("hello world", 11, null, null, null)
        assertThat(result).isNull()
    }

    @Test
    fun `cursor at zero returns null`() {
        assertThat(compute_completions("@main", 0, null, null, null)).isNull()
    }

    @Test
    fun `cursor beyond text returns null`() {
        assertThat(compute_completions("@main", 6, null, null, null)).isNull()
    }

    @Test
    fun `space between trigger and cursor cancels completion`() {
        val result = compute_completions("@main go", 8, null, null, null)
        assertThat(result).isNull()
    }

    @Test
    fun `newline between trigger and cursor cancels completion`() {
        val result = compute_completions("@main\ngo", 8, null, null, null)
        assertThat(result).isNull()
    }

    @Test
    fun `file completion matches by name and returns insert with path`() {
        val project = new_dir().toFile()
        Files.write(project.resolve("main.go").toPath(), "package main".toByteArray())
        Files.createDirectories(project.resolve("internal").toPath())
        Files.write(project.resolve("internal/handler.go").toPath(), "package internal".toByteArray())

        val (items, trigger_pos) = compute_completions("@hand", 5, project, null, null)!!
        assertThat(trigger_pos).isEqualTo(0)
        assertThat(items.map { it.label }).contains("handler.go")
        val hit = items.first { it.label == "handler.go" }
        assertThat(hit.insert).isEqualTo("@internal/handler.go ")
        assertThat(hit.icon_type).isEqualTo("file")
    }

    @Test
    fun `file completion skips hidden and vendored paths`() {
        val project = new_dir().toFile()
        Files.write(project.resolve(".hidden.go").toPath(), "x".toByteArray())
        Files.createDirectories(project.resolve("lib/node_modules/pkg").toPath())
        Files.write(project.resolve("lib/node_modules/pkg/dep.go").toPath(), "x".toByteArray())

        assertThat(compute_completions("@", 1, project, null, null)).isNull()
    }

    @Test
    fun `command completion lists prompt templates with project priority`() {
        val global = new_dir().toFile()
        Files.write(global.resolve("gtemp.md").toPath(), "global".toByteArray())
        val project = new_dir().toFile()
        Files.write(project.resolve("ptest.md").toPath(), "project".toByteArray())

        val (items, trigger_pos) = compute_completions("/", 1, null, global, project)!!
        assertThat(trigger_pos).isEqualTo(0)
        // 项目 prompts 在全局 prompts 之前，skill 提示在最后
        assertThat(items.map { it.label }).containsExactly("/ptest", "/gtemp", "/skill:<名称>").inOrder()
        assertThat(items.first().insert).isEqualTo("/ptest ")
    }

    @Test
    fun `command completion filters by prefix`() {
        val global = new_dir().toFile()
        Files.write(global.resolve("review.md").toPath(), "r".toByteArray())
        Files.write(global.resolve("other.md").toPath(), "o".toByteArray())

        val (items, _) = compute_completions("/rev", 4, null, global, null)!!
        assertThat(items.map { it.label }).containsExactly("/review")
    }

    @Test
    fun `skill hint only when prefix matches`() {
        val matched = compute_completions("/skill", 6, null, null, null)
        assertThat(matched).isNotNull()
        assertThat(matched!!.first.map { it.label }).contains("/skill:<名称>")

        assertThat(compute_completions("/zzz", 4, null, null, null)).isNull()
    }

    @Test
    fun `trigger position points at the trigger char`() {
        val global = new_dir().toFile()
        Files.write(global.resolve("review.md").toPath(), "r".toByteArray())
        val (_, trigger_pos) = compute_completions("请执行 /rev", 8, null, global, null)!!
        assertThat(trigger_pos).isEqualTo(4)
    }
}
