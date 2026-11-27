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
            command("pack", "打包 APK", "Upload") { args ->
                editor_action_dispatcher.run("builtin/pack", args)
            }
            command("generate-widget-bindings", "生成控件声明", "Code") { args ->
                editor_action_dispatcher.run("builtin/generate-widget-bindings", args)
            }
            command("open-project-config", "项目配置", "Settings") { args ->
                editor_action_dispatcher.run("builtin/open-project-config", args)
            }
            command("toggle-markdown-preview", "Markdown 预览", "Visibility") { args ->
                editor_action_dispatcher.run("builtin/toggle-markdown-preview", args)
            }
            command("open-designer", "可视化编辑", "Widgets") { args ->
                editor_action_dispatcher.run("builtin/open-designer", args)
            }
            menu("editor.more", "build")
            menu("editor.more", "test")
            menu("editor.more", "tidy")
            menu("editor.more", "pack", project_kind = "app-ui")
            menu("editor.more", "generate-widget-bindings", project_kind = "app-ui", file_extensions = listOf(".xml"))
            menu("editor.more", "open-project-config")
            menu("editor.toolbar", "toggle-markdown-preview", file_extensions = listOf(".md", ".markdown"))
            menu("editor.toolbar", "open-designer", file_extensions = listOf(".xml"))
        }
    }
}
