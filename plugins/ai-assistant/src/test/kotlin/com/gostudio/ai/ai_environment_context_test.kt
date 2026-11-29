package com.gostudio.ai

import com.google.common.truth.Truth.assertThat
import com.gostudio.ai.skills.load_builtin_skill_body
import com.gostudio.ai.skills.release_builtin_skills
import com.jmwl.gostudio.pluginapi.EditorSnapshot
import com.jmwl.gostudio.pluginapi.ProjectHandle
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test
import java.io.File

class ai_environment_context_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun snapshot(file: String = "/data/projects/demo/main.go") = EditorSnapshot(
        project = ProjectHandle(root = File("/data/projects/demo"), name = "demo", kind = "go"),
        file = file,
        line = 12,
        column = 8,
        selection = "func main() {\n\tprintln(\"hi\")\n}"
    )

    private fun write_skill(builtin: File, name: String, body: String) {
        val dir = File(builtin, name)
        dir.mkdirs()
        File(dir, "SKILL.md").writeText("---\nname: $name\ndescription: 测试技能\n---\n\n$body\n")
    }

    @Test
    fun `有编辑器快照时带上文件_行列_选区`() {
        val project = tmp.newFolder("demo")

        val env = build_ai_environment_context(project, snapshot(), builtin_skills_dir = null)

        assertThat(env.project_dir).isEqualTo(project)
        assertThat(env.project_name).isEqualTo(project.name)
        assertThat(env.current_file_path).isEqualTo("/data/projects/demo/main.go")
        assertThat(env.current_file_name).isEqualTo("main.go")
        assertThat(env.cursor_line).isEqualTo(12)
        assertThat(env.cursor_column).isEqualTo(8)
        assertThat(env.selection).contains("func main()")
    }

    @Test
    fun `无快照时不显示文件与光标项`() {
        val project = tmp.newFolder("demo2")

        val env = build_ai_environment_context(project, snapshot = null, builtin_skills_dir = null)

        assertThat(env.current_file_path).isNull()
        assertThat(env.current_file_name).isNull()
        assertThat(env.cursor_line).isEqualTo(0)
        assertThat(env.cursor_column).isEqualTo(0)
        assertThat(env.selection).isEmpty()

        val prompt = build_system_prompt(env, emptyList())
        assertThat(prompt).doesNotContain("当前文件:")
        assertThat(prompt).doesNotContain("光标位置:")
        assertThat(prompt).doesNotContain("选中的代码:")
        assertThat(prompt).contains("项目: ${project.name}")
    }

    @Test
    fun `提示词包含行列与选区代码块`() {
        val project = tmp.newFolder("demo3")

        val env = build_ai_environment_context(project, snapshot(), builtin_skills_dir = null)
        val prompt = build_system_prompt(env, emptyList())

        assertThat(prompt).contains("- 当前文件: main.go")
        assertThat(prompt).contains("- 光标位置: 第 12 行 第 8 列")
        assertThat(prompt).contains("- 选中的代码:")
        assertThat(prompt).contains("\tprintln(\"hi\")")
    }

    @Test
    fun `无选区时不出现选区段`() {
        val project = tmp.newFolder("demo4")
        val snap = EditorSnapshot(
            project = ProjectHandle(root = project, name = "demo4", kind = null),
            file = File(project, "a.go").absolutePath,
            line = 1,
            column = 1,
            selection = ""
        )

        val env = build_ai_environment_context(project, snap, builtin_skills_dir = null)

        assertThat(env.selection).isEmpty()
        assertThat(build_system_prompt(env, emptyList())).doesNotContain("选中的代码:")
    }

    @Test
    fun `go_mod 与项目树注入提示词`() {
        val project = tmp.newFolder("demogo")
        File(project, "go.mod").writeText("module demo\n\ngo 1.22\n")
        File(project, "main.go").writeText("package main\n")

        val env = build_ai_environment_context(project, snapshot = null, builtin_skills_dir = null)
        val prompt = build_system_prompt(env, emptyList())

        assertThat(env.go_mod_content).contains("module demo")
        assertThat(prompt).contains("module demo")
        assertThat(env.project_tree_overview).contains("main.go")
        assertThat(prompt).contains("项目结构概览:")
    }

    @Test
    fun `项目根有 layout_xml 时注入布局方言教程`() {
        val project = tmp.newFolder("demoui")
        File(project, "layout.xml").writeText("<page/>")
        val builtin = tmp.newFolder("builtin-skills")
        write_skill(builtin, "layout-xml", "# 方言正文\n禁止 android: 前缀\n")

        val env = build_ai_environment_context(project, snapshot = null, builtin_skills_dir = builtin)

        assertThat(env.layout_guide).contains("方言正文")
        assertThat(env.layout_guide).doesNotContain("name: layout-xml")
        assertThat(build_system_prompt(env, emptyList())).contains("布局 XML 方言")
    }

    @Test
    fun `无 layout_xml 时不注入教程`() {
        val project = tmp.newFolder("demogo2")
        val builtin = tmp.newFolder("builtin-skills2")

        val env = build_ai_environment_context(project, snapshot = null, builtin_skills_dir = builtin)

        assertThat(env.layout_guide).isNull()
    }

    @Test
    fun `内置技能释放已存在的跳过_读正文剥离 frontmatter`() {
        val builtin = tmp.newFolder("builtin")
        write_skill(builtin, "go-debug", "正文内容")
        val global = tmp.newFolder("global")

        release_builtin_skills(builtin, global)
        assertThat(File(global, "go-debug/SKILL.md").isFile).isTrue()

        // 已释放过：改掉源文件再释放，目标不被覆盖
        write_skill(builtin, "go-debug", "改动版")
        release_builtin_skills(builtin, global)
        assertThat(File(global, "go-debug/SKILL.md").readText()).contains("正文内容")

        assertThat(load_builtin_skill_body(builtin, "go-debug")).contains("改动版")
        assertThat(load_builtin_skill_body(builtin, "不存在")).isNull()
    }

    @Test
    fun `诊断字段保持默认_与旧实现一致`() {
        // 旧实现也未把诊断写进环境上下文（current_diagnostics 始终 null）；
        // 插件接口的 editor.diagnostics(project) 留给后续界面卡按需接线
        val project = tmp.newFolder("demo5")

        val env = build_ai_environment_context(project, snapshot(), builtin_skills_dir = null)

        assertThat(env.current_diagnostics).isNull()
        assertThat(build_system_prompt(env, emptyList())).doesNotContain("当前文件诊断")
    }
}
