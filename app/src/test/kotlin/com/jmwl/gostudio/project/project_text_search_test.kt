package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class project_text_search_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file(relative: String, text: String): File =
        File(tmp.root, relative).apply {
            parentFile?.mkdirs()
            writeText(text)
        }

    @Test
    fun `finds text in every kind of text file with line number and highlighted range`() {
        file("main.go", "package main\n\nfunc main() {\n\tapp.Button(\"btn_login\").OnClick(nil)\n}\n")
        file("layout.xml", "<LinearLayout>\n    <Button id=\"btn_login\" text=\"登录\" />\n</LinearLayout>\n")
        file("README.md", "# demo\n\n按钮 btn_login\n")

        val hits = project_text_search.search(tmp.root, "btn_login")

        assertThat(hits.map { it.relative_path to it.line }).containsExactly(
            "README.md" to 3,
            "layout.xml" to 2,
            "main.go" to 4
        )
        val go_hit = hits.last()
        assertThat(go_hit.preview).isEqualTo("app.Button(\"btn_login\").OnClick(nil)")
        assertThat(go_hit.preview.substring(go_hit.match_start, go_hit.match_end)).isEqualTo("btn_login")
        assertThat(go_hit.file_name).isEqualTo("main.go")
        assertThat(go_hit.path).isEqualTo(File(tmp.root, "main.go").absolutePath)
    }

    @Test
    fun `file name search lists the files whose path matches without reading them`() {
        file("main.go", "nothing to see")
        file("layouts/login_layout.xml", "<LinearLayout/>")
        file("ui/LoginButton.kt", "class LoginButton")
        File(tmp.root, "images/login.png").apply { parentFile.mkdirs(); writeBytes(byteArrayOf(0, 1, 0, 1)) }
        file("sdk/button_login.go", "package sdk")
        assertThat(
            project_text_search.search(tmp.root, "sdk/login", project_search_options(file_names = true))
        ).isEmpty()
        assertThat(
            project_text_search.search(tmp.root, "sdk", project_search_options(file_names = true)).map { it.file_name }
        ).containsExactly("button_login.go")

        file("bin/login.go", "login")

        val hits = project_text_search.search(
            tmp.root, "login", project_search_options(file_names = true), limit = 2
        )

        assertThat(hits.map { it.relative_path }).containsExactly("images/login.png", "layouts/login_layout.xml").inOrder()
        val first = hits.first()
        assertThat(first.preview.substring(first.match_start, first.match_end)).isEqualTo("login")
        assertThat(first.file_name).isEqualTo("login.png")
        assertThat(first.line).isEqualTo(1)

        val everything = project_text_search.search(tmp.root, "login", project_search_options(file_names = true))
        assertThat(everything.map { it.relative_path })
            .containsExactly("images/login.png", "layouts/login_layout.xml", "sdk/button_login.go", "ui/LoginButton.kt")
            .inOrder()
        val sdk_hit = project_text_search.search(tmp.root, "sdk", project_search_options(file_names = true)).single()
        assertThat(sdk_hit.relative_path).isEqualTo("sdk/button_login.go")
        assertThat(sdk_hit.preview.substring(sdk_hit.match_start, sdk_hit.match_end)).isEqualTo("sdk")

        assertThat(
            project_text_search.search(tmp.root, "LOGIN", project_search_options(file_names = true, match_case = true))
        ).isEmpty()
        assertThat(
            project_text_search.search(tmp.root, "^sdk/.*login\\.go$", project_search_options(file_names = true, regex = true))
                .map { it.relative_path }
        ).containsExactly("sdk/button_login.go")
    }

    @Test
    fun `case, whole word and regex options change what matches`() {
        file("a.txt", "Log\nlogin\nLogin\n catalogue\n")

        assertThat(project_text_search.search(tmp.root, "login").map { it.line }).containsExactly(2, 3)
        assertThat(
            project_text_search.search(tmp.root, "login", project_search_options(match_case = true)).map { it.line }
        ).containsExactly(2)
        assertThat(project_text_search.search(tmp.root, "log").map { it.line }).containsExactly(1, 2, 3, 4)
        assertThat(
            project_text_search.search(tmp.root, "log", project_search_options(whole_word = true)).map { it.line }
        ).containsExactly(1)
        assertThat(
            project_text_search.search(
                tmp.root, "Log|catalogue", project_search_options(regex = true, match_case = true)
            ).map { it.line }
        ).containsExactly(1, 3, 4)
        assertThat(
            project_text_search.search(
                tmp.root, "^login$", project_search_options(regex = true)
            ).map { it.line }
        ).containsExactly(2, 3)
        assertThat(
            project_text_search.search(
                tmp.root, "^login$", project_search_options(regex = true, match_case = true)
            ).map { it.line }
        ).containsExactly(2)
        assertThat(
            project_text_search.search(tmp.root, "l.g.n", project_search_options(regex = true, whole_word = true))
                .map { it.line }
        ).containsExactly(2, 3)
        assertThat(project_text_search.search(tmp.root, "登录", project_search_options(whole_word = true))).isEmpty()
        file("b.txt", "func搜索(x int) {}\n搜索()\n")
        assertThat(
            project_text_search.search(tmp.root, "搜索", project_search_options(whole_word = true)).map { it.line }
        ).containsExactly(2)
    }

    @Test
    fun `literal text with regex characters is searched as written and a broken regex explains itself`() {
        file("a.txt", "a.c\nabc\n")

        assertThat(project_text_search.search(tmp.root, "a.c").map { it.line }).containsExactly(1)
        val broken = assertThrows(project_search_error::class.java) {
            project_text_search.search(tmp.root, "(unclosed", project_search_options(regex = true))
        }
        assertThat(broken.message).contains("正则表达式不合法")
        assertThat(project_text_search.search(tmp.root, "   ")).isEmpty()
        assertThat(project_text_search.search(File(tmp.root, "missing"), "x")).isEmpty()
    }

    @Test
    fun `build output, dependencies, hidden folders and binary files are skipped`() {
        file("keep.txt", "needle\n")
        file(".git/config", "needle\n")
        file(".gostudio/state.json", "needle\n")
        file("bin/app", "needle\n")
        file("vendor/x.go", "needle\n")
        file("node_modules/x.js", "needle\n")
        file("images/logo.png", "needle\n")
        file("data/blob.bin", "needle\u0000more\n")
        file("logs/out.log", "needle\n")

        val hits = project_text_search.search(tmp.root, "needle")

        assertThat(hits.map { it.relative_path }).containsExactly("keep.txt", "logs/out.log")
    }

    @Test
    fun `long lines are cut to a preview that keeps the match`() {
        val line = "x".repeat(300) + "needle" + "y".repeat(300)
        file("long.txt", "$line\n")

        val hit = project_text_search.search(tmp.root, "needle").single()

        assertThat(hit.preview.length).isAtMost(200)
        assertThat(hit.preview.substring(hit.match_start, hit.match_end)).isEqualTo("needle")
        assertThat(hit.preview.startsWith("x")).isTrue()
        assertThat(hit.preview.endsWith("y")).isTrue()
    }

    @Test
    fun `the number of hits is capped`() {
        file("many.txt", (1..50).joinToString("\n") { "hit" })
        file("more.txt", "hit\n")

        val hits = project_text_search.search(tmp.root, "hit", limit = 30)

        assertThat(hits).hasSize(30)
        assertThat(hits.map { it.line }).containsExactlyElementsIn(1..30)
    }
}
