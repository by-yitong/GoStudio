package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.form_field_def
import com.jmwl.gostudio.project.project_manager
import com.jmwl.gostudio.project.project_template_engine

object builtin_project_contributions {

    fun register() {
        plugin_host.runtime.registry.add_builtin(builtin_owner) {
            project_template("hello", "Hello World", "PlayArrow", "最简 main.go，打印 Hello") { dir, values ->
                project_manager.write_go_template_files(dir, values.getValue(project_template_engine.project_name_field), "hello")
            }
            project_template("cli", "CLI 工具", "Terminal", "os.Args 命令行工具") { dir, values ->
                project_manager.write_go_template_files(dir, values.getValue(project_template_engine.project_name_field), "cli")
            }
            project_template("database", "数据库", "Storage", "database/sql 与 SQLite 示例") { dir, values ->
                project_manager.write_go_template_files(dir, values.getValue(project_template_engine.project_name_field), "database")
            }
            project_template("gin", "Gin", "Rocket", "Gin 路由与 JSON API") { dir, values ->
                project_manager.write_go_template_files(dir, values.getValue(project_template_engine.project_name_field), "gin")
            }
            project_template("gorm", "GORM", "TableChart", "GORM 模型与 CRUD") { dir, values ->
                project_manager.write_go_template_files(dir, values.getValue(project_template_engine.project_name_field), "gorm")
            }
            project_template(
                id = "app-ui",
                title = "App 界面",
                icon = "Smartphone",
                description = "AndLua 式布局 + Go 逻辑，直接在宿主内运行",
                fields = listOf(
                    form_field_def("appName", "App 名称", "text", null, "MyApp", false, null, emptyList()),
                    form_field_def("packageName", "包名", "text", null, "com.gs.my_project", false, null, emptyList())
                ),
                config = mapOf(
                    "app.app_name" to "{{appName}}",
                    "app.package_name" to "{{packageName}}"
                )
            ) { dir, values ->
                project_manager.write_app_ui_layout_files(dir, values.getValue(project_template_engine.project_name_field))
            }
            project_template("http", "HTTP 服务器", "PlayArrow", "net/http 服务器示例", hidden = true) { dir, values ->
                project_manager.write_go_template_files(dir, values.getValue(project_template_engine.project_name_field), "http")
            }
            project_template("http-request", "HTTP 请求", "PlayArrow", "请求网络 API 并解析 JSON", hidden = true) { dir, values ->
                project_manager.write_go_template_files(dir, values.getValue(project_template_engine.project_name_field), "http-request")
            }
            project_template("webapi", "Web API", "PlayArrow", "标准库 JSON API", hidden = true) { dir, values ->
                project_manager.write_go_template_files(dir, values.getValue(project_template_engine.project_name_field), "webapi")
            }

            project_kind("go", "Go", template = null, icon = null)
            project_kind(
                id = "app-ui",
                title = "App 界面",
                template = "app-ui",
                icon = "Smartphone",
                actions = mapOf(
                    "run" to "run",
                    "build" to "build",
                    "pack" to "pack",
                    "design" to "open-designer"
                )
            )

            command("run", "运行 App 界面", "PlayArrow") { args ->
                editor_action_dispatcher.run("builtin/run", args)
            }
        }
    }
}
