package com.gostudio.learn

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.Tutorial
import com.jmwl.gostudio.pluginapi.TutorialLesson
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class learn_tutorials_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val lesson = TutorialLesson("first-layout", "搭出第一个界面", "tutorials/basics/01.md")

    private val sample = """
        # 开头
        带领读者热身的一段话，带 **粗体** 和 `行内代码`。

        ## 第一步
        先拖一个线性布局。
        - 第一项
        - 第二项

        ## 第二步
        > 提示：点一下组件就能选中

        ```xml
        <Button id="btn" text="点我"/>
        ```
        ### 收尾
        结束。
    """.trimIndent()

    @Test
    fun `headings split a lesson into steps and the usual markdown becomes blocks`() {
        val sections = markdown_sections(sample)

        assertThat(sections.map { it.title }).containsExactly("开头", "第一步", "第二步", "收尾").inOrder()
        assertThat(sections[0].blocks).containsExactly(learn_block.text("带领读者热身的一段话，带 **粗体** 和 `行内代码`。"))
        assertThat(sections[1].blocks).containsExactly(
            learn_block.text("先拖一个线性布局。"),
            learn_block.text("• 第一项"),
            learn_block.text("• 第二项")
        ).inOrder()
        assertThat(sections[2].blocks).containsExactly(
            learn_block.callout("tip", "提示：点一下组件就能选中"),
            learn_block.code("""<Button id="btn" text="点我"/>""")
        ).inOrder()
        assertThat(sections[3].blocks).containsExactly(learn_block.text("结束。"))
    }

    @Test
    fun `a title with nothing under it is dropped and an unclosed code block is kept`() {
        val sections = markdown_sections("# 只有标题\n\n## 真正的第一节\n内容\n```go\nfmt.Println(1)")

        assertThat(sections.map { it.title }).containsExactly("真正的第一节").inOrder()
        assertThat(sections.single().blocks).containsExactly(
            learn_block.text("内容"),
            learn_block.code("fmt.Println(1)")
        ).inOrder()
    }

    @Test
    fun `the callout look follows the first words and blank input gives no sections`() {
        assertThat(callout_of("注意：会覆盖原文件")).isEqualTo(learn_block.callout("warn", "注意：会覆盖原文件"))
        assertThat(callout_of("普通的补充说明")).isEqualTo(learn_block.callout("note", "普通的补充说明"))
        assertThat(markdown_sections("   \n\n")).isEmpty()
        assertThat(markdown_sections("只有一段").single().blocks).containsExactly(learn_block.text("只有一段"))
    }

    @Test
    fun `a lesson becomes readable steps with stable ids and a short summary`() {
        val long_title = "这是一篇很长的开头，" + "字".repeat(60)
        val markdown = "# $long_title\n开头的内容\n## 一\n内容一\n## 二\n内容二"

        val built = lesson_from_markdown("com.example.appui/basics", lesson, markdown)!!

        assertThat(built.id).isEqualTo("com.example.appui/basics/first-layout")
        assertThat(built.steps.map { it.id }).containsExactly(
            "com.example.appui/basics/first-layout/1",
            "com.example.appui/basics/first-layout/2",
            "com.example.appui/basics/first-layout/3"
        ).inOrder()
        assertThat(built.steps.map { it.title }).containsExactly(long_title, "一", "二").inOrder()
        assertThat(built.summary).isEqualTo("开头的内容")
        assertThat(built.est_minutes).isEqualTo(1)
        assertThat(plain_summary(long_title)).hasLength(40)
        assertThat(plain_summary(long_title)).endsWith("…")
        assertThat(plain_summary("**粗体** 和 `代码`")).isEqualTo("粗体 和 代码")
        assertThat(lesson_from_markdown("com.example.appui/basics", lesson, "")).isNull()
        assertThat(lesson_from_markdown("com.example.appui/basics", lesson, "# 只有标题")).isNull()
    }

    @Test
    fun `plugin tutorials are read from the plugin assets and empty or missing ones are left out`() {
        val assets = tmp.newFolder("assets")
        File(assets, "tutorials/basics").mkdirs()
        File(assets, "tutorials/basics/01.md").writeText("## 开始\n先新建一个项目。")
        File(assets, "tutorials/basics/02.md").writeText("   ")
        File(assets, "tutorials/second").mkdirs()
        File(assets, "tutorials/second/01.md").writeText("# 全是空格\n\n")
        tmp.newFolder("outside", "tutorials").resolve("secret.md").writeText("## 偷来的\n不该出现")
        val tutorials = listOf(
            Tutorial(
                owner_id = "com.example.appui", owner_name = "App 界面", id = "basics", title = "可视化设计器入门",
                summary = "", category = "", assets_dir = assets,
                lessons = listOf(lesson, TutorialLesson("blank", "空的一课", "tutorials/basics/02.md"))
            ),
            Tutorial(
                owner_id = "com.example.appui", owner_name = "App 界面", id = "escape", title = "越界的教程", summary = "", category = "",
                assets_dir = assets, lessons = listOf(TutorialLesson("secret", "越界", "../outside/tutorials/secret.md"))
            ),
            Tutorial(
                owner_id = "com.gostudio.git", owner_name = "Git", id = "git-basics", title = "Git 入门", summary = "提交第一个版本", category = "Git",
                assets_dir = null, lessons = listOf(TutorialLesson("clone", "克隆项目", "tutorials/git/01.md"))
            )
        )

        val tracks = runBlocking { plugin_tutorial_tracks(tutorials) }

        assertThat(tracks.map { it.id }).containsExactly("com.example.appui/basics")
        val track = tracks.single()
        assertThat(track.title).isEqualTo("可视化设计器入门")
        assertThat(track.subtitle).isEqualTo("App 界面 · 1 课")
        assertThat(track.category).isEqualTo("App 界面")
        assertThat(track.lessons.map { it.id }).containsExactly("com.example.appui/basics/first-layout")
        assertThat(track.lessons.single().steps.map { it.title }).containsExactly("开始")
        assertThat(track.lessons.single().summary).isEqualTo("先新建一个项目。")
        assertThat(track.accent_color).isEqualTo(tutorial_accent("com.example.appui"))
        assertThat(tutorial_accent("com.gostudio.git")).isNotEqualTo(0L)
    }

    @Test
    fun `the catalog covers the builtin courses and plugin tutorials and the resume point uses it`() {
        val plugin_track = learn_track(
            id = "com.gostudio.git/git-basics", title = "Git 入门", subtitle = "", accent_color = 0xFF000000, category = "Git",
            lessons = listOf(
                learn_lesson("com.gostudio.git/git-basics/clone", "克隆项目", "摘要", steps = listOf(learn_step.concept("s1", "一", emptyList())))
            )
        )
        val catalog = learn_catalog(learn_content.tracks, listOf(plugin_track))

        assertThat(catalog.tracks.first()).isSameInstanceAs(learn_content.tracks.first())
        assertThat(catalog.tracks.last()).isSameInstanceAs(plugin_track)
        assertThat(catalog.find_track("com.gostudio.git/git-basics")).isSameInstanceAs(plugin_track)
        assertThat(catalog.find_track("nope")).isNull()
        assertThat(catalog.find_lesson("com.gostudio.git/git-basics/clone")?.first).isSameInstanceAs(plugin_track)
        assertThat(catalog.find_lesson("com.gostudio.git/git-basics/nope")).isNull()

        val progress = learn_progress(fake_storage(), catalog)
        progress.record_resume("com.gostudio.git/git-basics/clone", 0)

        val resume = progress.resume()!!
        assertThat(resume.lesson_id).isEqualTo("com.gostudio.git/git-basics/clone")
        assertThat(resume.track_title).isEqualTo("Git 入门")
        assertThat(learn_progress(fake_storage()).resume()).isNull()
        assertThat(learn_catalog.builtin_only.find_lesson("com.gostudio.git/git-basics/clone")).isNull()
    }

    @Test
    fun `builtin lesson titles in the plugin tutorials do not clash with course ids`() {
        val builtin_ids = learn_content.tracks.flatMap { it.lessons }.map { it.id }
        val tutorial_ids = listOf("com.gostudio.appui/designer-basics/open-designer", "com.gostudio.git/git-basics/clone")

        assertThat(builtin_ids.none { it in tutorial_ids }).isTrue()
        assertThat(builtin_ids).isNotEmpty()
    }
}
