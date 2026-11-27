package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class extension_registry_test {

    @Test
    fun `内置贡献排最前其后按插件名排序`() {
        val registry = extension_registry()
        registry.publish(publication("com.zeta", "zeta 插件", commands = listOf(command("com.zeta", "z1"))))
        registry.publish(publication("com.alpha", "alpha 插件", commands = listOf(command("com.alpha", "a1"))))
        registry.add_builtin("builtin") {
            command("go.fmt", "格式化", "Build") { }
        }
        assertThat(registry.commands.value.map { it.owner })
            .containsExactly("builtin", "com.alpha", "com.zeta")
            .inOrder()
    }

    @Test
    fun `同一插件内保持登记顺序`() {
        val registry = extension_registry()
        registry.publish(
            publication(
                "com.example.demo",
                "示例插件",
                commands = listOf(command("com.example.demo", "b"), command("com.example.demo", "a"), command("com.example.demo", "c"))
            )
        )
        assertThat(registry.commands.value.map { it.id }).containsExactly("b", "a", "c").inOrder()
    }

    @Test
    fun `无条件菜单在任何上下文都返回`() {
        val registry = registry_with_menus()
        assertThat(menu_command_ids(registry, "editor.more", menu_context())).contains("always")
        assertThat(menu_command_ids(registry, "editor.more", menu_context(project_kind = "demo", file = "main.demo")))
            .contains("always")
    }

    @Test
    fun `projectKind 条件生效`() {
        val registry = registry_with_menus()
        assertThat(menu_command_ids(registry, "editor.more", menu_context(project_kind = "demo"))).contains("kind")
        assertThat(menu_command_ids(registry, "editor.more", menu_context(project_kind = "other"))).doesNotContain("kind")
        assertThat(menu_command_ids(registry, "editor.more", menu_context())).doesNotContain("kind")
    }

    @Test
    fun `fileExtensions 条件生效`() {
        val registry = registry_with_menus()
        assertThat(menu_command_ids(registry, "editor.more", menu_context(file = "main.demo"))).contains("ext")
        assertThat(menu_command_ids(registry, "editor.more", menu_context(file = "a/b/main.demo"))).contains("ext")
        assertThat(menu_command_ids(registry, "editor.more", menu_context(file = "MAIN.DEMO"))).contains("ext")
        assertThat(menu_command_ids(registry, "editor.more", menu_context(file = "main.go"))).doesNotContain("ext")
        assertThat(menu_command_ids(registry, "editor.more", menu_context())).doesNotContain("ext")
        assertThat(menu_command_ids(registry, "editor.more", menu_context(file = "no-extension"))).doesNotContain("ext")
    }

    @Test
    fun `fileNames 条件生效`() {
        val registry = registry_with_menus()
        assertThat(menu_command_ids(registry, "editor.more", menu_context(file = "Demofile"))).contains("name")
        assertThat(menu_command_ids(registry, "editor.more", menu_context(file = "a/b/Demofile"))).contains("name")
        assertThat(menu_command_ids(registry, "editor.more", menu_context(file = "Otherfile"))).doesNotContain("name")
        assertThat(menu_command_ids(registry, "editor.more", menu_context())).doesNotContain("name")
    }

    @Test
    fun `location 之间互不串扰`() {
        val registry = registry_with_menus()
        assertThat(menu_command_ids(registry, "project.actions", menu_context(project_kind = "demo"))).containsExactly("kind")
        assertThat(menu_command_ids(registry, "project.actions", menu_context())).isEmpty()
        assertThat(menu_command_ids(registry, "settings.main", menu_context())).isEmpty()
    }

    @Test
    fun `重复 publish 覆盖同一插件旧贡献`() {
        val registry = extension_registry()
        registry.publish(publication("com.example.demo", "示例插件", commands = listOf(command("com.example.demo", "old"))))
        registry.publish(publication("com.example.demo", "示例插件", commands = listOf(command("com.example.demo", "new"))))
        assertThat(registry.commands.value.map { it.id }).containsExactly("new")
    }

    @Test
    fun `remove 撤下插件全部贡献`() {
        val registry = extension_registry()
        registry.publish(publication("com.example.demo", "示例插件", commands = listOf(command("com.example.demo", "a"))))
        registry.remove("com.example.demo")
        assertThat(registry.commands.value).isEmpty()
        assertThat(registry.views.value).isEmpty()
        assertThat(registry.tools.value).isEmpty()
        assertThat(registry.project_templates.value).isEmpty()
        assertThat(registry.project_kinds.value).isEmpty()
        assertThat(registry.languages.value).isEmpty()
        assertThat(registry.toolchains.value).isEmpty()
        assertThat(registry.configurations.value).isEmpty()
        assertThat(registry.settings_pages.value).isEmpty()
    }

    @Test
    fun `内置贡献可以带处理函数并按全局键查询`() {
        val registry = extension_registry()
        registry.add_builtin("builtin") {
            command("go.fmt", "格式化", "Build") { }
            view("go.output", "Go 输出", "Terminal", "editor.output") { }
            tool("go.clean", "清理", "Delete", "清理缓存") { _, _ -> "done" }
            project_template("go-basic", "Go 项目", "Go", "基本模板") { _, _ -> }
        }
        assertThat(registry.builtin_command_handler("builtin/go.fmt")).isNotNull()
        assertThat(registry.builtin_view_content("builtin/go.output")).isNotNull()
        assertThat(registry.builtin_tool_handler("builtin/go.clean")).isNotNull()
        assertThat(registry.builtin_template_factory("builtin/go-basic")).isNotNull()
        assertThat(registry.builtin_command_handler("builtin/nope")).isNull()
        assertThat(registry.builtin_command_handler("com.example.demo/build")).isNull()
    }

    @Test
    fun `插件贡献不带处理函数`() {
        val registry = extension_registry()
        registry.publish(publication("com.example.demo", "示例插件", commands = listOf(command("com.example.demo", "build"))))
        assertThat(registry.builtin_command_handler("com.example.demo/build")).isNull()
    }

    @Test
    fun `remove_builtin 撤下内置贡献`() {
        val registry = extension_registry()
        registry.add_builtin("builtin") {
            command("go.fmt", "格式化", "Build") { }
        }
        registry.remove_builtin("builtin")
        assertThat(registry.commands.value).isEmpty()
        assertThat(registry.builtin_command_handler("builtin/go.fmt")).isNull()
    }

    @Test
    fun `再次登记合并不同种类的贡献`() {
        val registry = extension_registry()
        registry.add_builtin("builtin") {
            view("web", "网页预览", "Public", "screen") { }
        }
        registry.add_builtin("builtin") {
            command("go.build", "构建", "Build") { }
        }
        assertThat(registry.views.value.map { it.id }).containsExactly("web")
        assertThat(registry.commands.value.map { it.id }).containsExactly("go.build")
        assertThat(registry.builtin_view_content("builtin/web")).isNotNull()
        assertThat(registry.builtin_command_handler("builtin/go.build")).isNotNull()
    }

    @Test
    fun `同种类同 id 再次登记以后者为准`() {
        val registry = extension_registry()
        registry.add_builtin("builtin") {
            command("go.build", "旧标题", "Build") { }
            tool("go.fmt", "格式化", "Build", "旧描述") { _, _ -> "old" }
        }
        registry.add_builtin("builtin") {
            command("go.build", "新标题", "Build") { }
            tool("go.fmt", "格式化", "Build", "新描述") { _, _ -> "new" }
        }
        assertThat(registry.commands.value.single { it.id == "go.build" }.title).isEqualTo("新标题")
        assertThat(registry.tools.value.single { it.id == "go.fmt" }.description).isEqualTo("新描述")
        assertThat(registry.commands.value.map { it.id }).containsExactly("go.build")
    }

    @Test
    fun `remove_builtin 后再登记是干净的`() {
        val registry = extension_registry()
        registry.add_builtin("builtin") {
            command("go.build", "构建", "Build") { }
            view("web", "网页预览", "Public", "screen") { }
        }
        registry.remove_builtin("builtin")
        registry.add_builtin("builtin") {
            command("go.test", "测试", "BugReport") { }
        }
        assertThat(registry.commands.value.map { it.id }).containsExactly("go.test")
        assertThat(registry.views.value).isEmpty()
        assertThat(registry.builtin_command_handler("builtin/go.build")).isNull()
        assertThat(registry.builtin_view_content("builtin/web")).isNull()
    }

    @Test
    fun `合并后新 id 追加在原有贡献之后`() {
        val registry = extension_registry()
        registry.add_builtin("builtin") {
            command("go.build", "构建", "Build") { }
        }
        registry.add_builtin("builtin") {
            command("go.test", "测试", "BugReport") { }
        }
        assertThat(registry.commands.value.map { it.id }).containsExactly("go.build", "go.test").inOrder()
    }

    private fun registry_with_menus(): extension_registry {
        val registry = extension_registry()
        registry.add_builtin("builtin") {
            command("always", "总是", "Icon") { }
            command("kind", "类型", "Icon") { }
            command("ext", "扩展名", "Icon") { }
            command("name", "文件名", "Icon") { }
            menu("editor.more", "always")
            menu("editor.more", "kind", project_kind = "demo")
            menu("editor.more", "ext", file_extensions = listOf(".demo"))
            menu("editor.more", "name", file_names = listOf("Demofile"))
            menu("project.actions", "kind", project_kind = "demo")
        }
        return registry
    }

    private fun menu_command_ids(registry: extension_registry, location: String, context: menu_context): List<String> =
        registry.menu(location, context).map { it.id }

    private fun command(owner: String, id: String): command_def = command_def(owner, id, "标题", "Icon")

    private fun publication(owner: String, name: String, commands: List<command_def> = emptyList()): registry_publication {
        val publication = registry_publication(owner, name)
        publication.commands += commands
        return publication
    }
}
