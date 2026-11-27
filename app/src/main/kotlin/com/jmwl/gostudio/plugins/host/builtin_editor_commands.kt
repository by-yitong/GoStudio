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
            command("open-project-config", "项目配置", "Settings") { args ->
                editor_action_dispatcher.run("builtin/open-project-config", args)
            }
            command("toggle-markdown-preview", "Markdown 预览", "Visibility") { args ->
                editor_action_dispatcher.run("builtin/toggle-markdown-preview", args)
            }
            menu("editor.more", "build", project_kind = "go", visible = { !editor_build_state.building.value })
            menu("editor.more", "test", project_kind = "go", visible = { !editor_build_state.building.value })
            menu("editor.more", "tidy", project_kind = "go", visible = { !editor_build_state.building.value })
            menu("editor.more", "open-project-config")
            menu("editor.toolbar", "toggle-markdown-preview", file_extensions = listOf(".md", ".markdown"))
        }
    }
}
