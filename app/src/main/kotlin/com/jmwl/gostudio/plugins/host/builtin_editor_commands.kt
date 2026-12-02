package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginruntime.builtin_owner

object builtin_editor_commands {

    fun register() {
        plugin_host.runtime.registry.add_builtin(builtin_owner) {
            command("build", "构建 (go build)", "Build") { args ->
                editor_action_dispatcher.run("builtin/build", args)
            }
            command("test", "测试 (go test ./...)", "BugReport") { args ->
                editor_action_dispatcher.run("builtin/test", args)
            }
            command("tidy", "tidy", "Refresh") { args ->
                editor_action_dispatcher.run("builtin/tidy", args)
            }
            command("organize-imports", "整理导入", "Sort") { args ->
                editor_action_dispatcher.run("builtin/organize-imports", args)
            }
            command("open-project-config", "项目配置", "Settings") { args ->
                editor_action_dispatcher.run("builtin/open-project-config", args)
            }
            command("toggle-markdown-preview", "Markdown 预览", "Visibility") { args ->
                editor_action_dispatcher.run("builtin/toggle-markdown-preview", args)
            }
            menu("editor.more", "build", visible = { editor_menu_task_visible() && !editor_project_state.plugin_build.value })
            menu("editor.more", "test", visible = { editor_menu_task_visible() })
            menu("editor.more", "tidy", visible = { editor_menu_task_visible() })
            menu("editor.more", "organize-imports", visible = { editor_menu_task_visible() })
            menu("editor.more", "open-project-config")
            menu("editor.toolbar", "toggle-markdown-preview", file_extensions = listOf(".md", ".markdown"))
        }
    }

    internal fun editor_menu_task_visible(): Boolean =
        !editor_build_state.building.value && editor_project_state.go_project.value
}
