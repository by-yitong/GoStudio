package com.gostudio.demo.everything

import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.PluginEvent
import com.jmwl.gostudio.pluginapi.PluginEvents
import com.jmwl.gostudio.pluginapi.ProcessHandle
import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.TaskSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class DemoEverythingPlugin : GostudioPlugin {

    private var background_process: ProcessHandle? = null
    private var stop_streaming = false
    private var streaming = false

    override suspend fun onLoad(context: PluginContext) {
        if (context.settings.get("failNextLoad").toString() == "true") {
            context.settings.set("failNextLoad", false)
            throw IllegalStateException("演示:按「下次加载时故意失败」的要求,onLoad 里故意抛出异常")
        }
        register_commands(context)
        register_views(context)
        register_tools(context)
        subscribe_events(context)
        context.output.channel("demo").log("demo-everything 已加载(api ${context.host.apiLevel},宿主 ${context.host.appVersionName})")
    }

    override suspend fun onUnload() {
        background_process?.stop()
        background_process = null
    }

    private fun register_commands(context: PluginContext) {
        context.commands.register("hello") { args ->
            context.ui.toast("你好!当前项目:${args.project?.name ?: "(无)"}")
        }
        context.commands.register("open-fullscreen") { _ ->
            context.ui.openScreen("fullscreen-page", input = "来自命令的打开请求")
        }
        context.commands.register("open-main-page") { _ ->
            context.ui.openPage("main-page", input = "来自命令的打开请求")
        }
        context.commands.register("open-hello-sheet") { _ ->
            context.ui.openSheet("hello-sheet", title = "示例弹层")
        }
        context.commands.register("demo-kit-version") { _ ->
            val installed = context.toolchains.ensureInstalled("demo-kit")
            if (!installed) {
                context.ui.toast("demo-kit 未安装(引导安装被取消或安装失败),可在「工具」页重试")
                return@register
            }
            val result = context.processes.run(
                ProcessSpec(command = "demo-kit --version && echo DEMO_KIT_HOME=\$DEMO_KIT_HOME", timeoutMillis = 15000)
            )
            val out = context.output.channel("demo")
            result.stdout.split("\n").filter { it.isNotBlank() }.forEach { out.log(it) }
            context.ui.toast(
                if (result.exitCode == 0) "demo-kit 可用:版本与 DEMO_KIT_HOME 已写入输出通道 demo,证明工具链的 PATH 与环境变量对插件进程生效"
                else "执行 demo-kit --version 失败(退出码 ${result.exitCode})"
            )
        }
        context.commands.register("file-info") { args ->
            context.ui.toast("长按的文件:${args.file ?: "(未知)"}")
        }
        context.commands.register("run") { args ->
            val project = args.project
            if (project == null) {
                context.ui.toast("演示运行需要先打开项目")
            } else {
                val process = context.processes.start(
                    ProcessSpec(
                        command = "while true; do echo demo-server-heartbeat; sleep 5; done",
                        workingDir = project.root.absolutePath
                    )
                )
                var stopped = false
                val task = context.tasks.start(
                    TaskSpec(title = "演示:${project.name}", project = project, stop = { stopped = true; process.stop() })
                )
                context.scope.launch {
                    for (line in process.stdout) task.log(line)
                    task.finish(stopped || process.exitCode.value == 0)
                }
                context.scope.launch {
                    for (line in process.stderr) task.error(line)
                }
                context.ui.toast("演示任务已启动,运行按钮已变停止,可随时停止")
            }
        }
        context.commands.register("preview") { args ->
            val project = args.project
            if (project == null) {
                context.ui.toast("演示预览需要先打开项目")
            } else {
                val wrote = context.workspace.writeFile(
                    project,
                    "preview.html",
                    "<!DOCTYPE html><html><body><h1>${project.name}</h1><p>由 demo-everything 生成</p></body></html>"
                )
                context.ui.toast(if (wrote) "已在项目根生成 preview.html" else "写 preview.html 失败")
            }
        }
        context.commands.register("open-events") { _ ->
            context.ui.openPage("events")
        }
        context.commands.register("open-settings-page") { _ ->
            context.ui.openPage("settings-view")
        }
        context.commands.register("fail-next-load") { _ ->
            context.settings.set("failNextLoad", true)
            context.ui.toast("已打开「下次加载时故意失败」:停用本插件再启用,onLoad 会抛异常并被自动停用")
        }
        context.commands.register("throw-command") { _ ->
            throw IllegalStateException("演示:命令处理函数里故意抛出的异常(预期只提示、不停用插件)")
        }
        context.commands.register("long-output") { _ ->
            val result = context.processes.run(ProcessSpec(command = "seq 1 400", timeoutMillis = 60000))
            val lines = result.stdout.split("\n").filter { it.isNotBlank() }
            val out = context.output.channel("long-output")
            lines.forEach { out.log(it) }
            context.ui.toast(
                if (result.timedOut) "异常:被误判为超时(收到 ${lines.size} 行)"
                else "正常:收到 ${lines.size} 行,未误判超时;全部行已写入输出通道 long-output"
            )
        }
        context.commands.register("stream-output") { args ->
            if (streaming) {
                context.ui.toast("持续输出已在进行中")
                return@register
            }
            streaming = true
            stop_streaming = false
            val task = context.tasks.start(
                TaskSpec(title = "演示:持续输出", project = args.project, stop = { stop_streaming = true })
            )
            context.scope.launch {
                var i = 1
                while (i <= 60 && !stop_streaming) {
                    task.log("持续输出第 $i 行")
                    delay(500)
                    i += 1
                }
                stop_streaming = false
                streaming = false
                task.finish(true)
            }
            context.ui.toast(
                if (args.project == null) "持续输出开始,每 0.5 秒一行、约 30 秒;当前没有打开项目,这个任务没有停止按钮,等它自己结束"
                else "持续输出开始,每 0.5 秒一行、约 30 秒;点停止可提前结束"
            )
        }
        context.commands.register("bg-start") { _ ->
            val existing = background_process
            if (existing != null && existing.exitCode.value == null) {
                context.ui.toast("已有一个后台进程在跑,先执行「停止后台进程」")
                return@register
            }
            val handle = context.processes.start(ProcessSpec(command = "sleep 600"))
            background_process = handle
            context.scope.launch {
                for (line in handle.stdout) context.logger.i("bg-stdout: $line")
            }
            context.scope.launch {
                for (line in handle.stderr) context.logger.e("bg-stderr: $line")
            }
            context.ui.toast("后台进程已启动:sleep 600")
        }
        context.commands.register("bg-stop") { _ ->
            val handle = background_process
            if (handle == null) {
                context.ui.toast("还没有启动过后台进程")
                return@register
            }
            if (handle.exitCode.value != null) {
                context.ui.toast("后台进程已经退出了,先重新启动一个")
                return@register
            }
            handle.stop()
            val code = withTimeoutOrNull(5_000) { handle.awaitExit() }
            background_process = null
            context.ui.toast(
                if (code == null) "停止命令已发出;5 秒内没等到退出确认,可用「列出我的进程」核对无残留"
                else "后台进程已停止,退出码 $code"
            )
        }
        context.commands.register("bg-list") { _ ->
            val result = context.processes.run(
                ProcessSpec(
                    command = "for d in /proc/[0-9]*; do cat \"\$d/comm\" 2>/dev/null; done | sort | uniq -c | sort -rn",
                    timeoutMillis = 15000
                )
            )
            val out = context.output.channel("processes")
            result.stdout.split("\n").filter { it.isNotBlank() }.forEach { out.log(it) }
            val handle = background_process
            val state = when {
                handle == null -> "未启动"
                handle.exitCode.value != null -> "已退出"
                else -> "运行中"
            }
            context.ui.toast("本插件的后台 sleep:$state;容器内进程清单已写入输出通道 processes")
        }
    }

    private fun register_views(context: PluginContext) {
        context.views.register("hello-sheet") { scope -> HelloSheetView(context, scope) }
        context.views.register("main-page") { scope -> MainPageView(context, scope) }
        context.views.register("fullscreen-page") { scope -> FullscreenPageView(context, scope) }
        context.views.register("demo-panel") { scope -> DemoPanelView(context, scope) }
        context.views.register("demo-output") { scope -> DemoOutputView(context, scope) }
        context.views.register("events") { scope -> EventsView(context, scope) }
        context.views.register("settings-view") { scope -> SettingsPageView(context, scope) }
    }

    private fun register_tools(context: PluginContext) {
        context.tools.register("echo-options") { input, options ->
            val extra = options.filterKeys { it !in setOf("nickname", "framework", "verbose") }
            buildString {
                appendLine("输入内容:${if (input.isBlank()) "(空)" else input}")
                appendLine("昵称 nickname = ${options["nickname"]}")
                appendLine("框架 framework = ${options["framework"]}")
                appendLine("详细模式 verbose = ${options["verbose"]}")
                if (extra.isNotEmpty()) appendLine("额外选项:$extra")
                append("以上为工具收到的全部参数,原样回显。")
            }
        }
    }

    private fun subscribe_events(context: PluginContext) {
        val names = listOf(
            PluginEvents.APP_STARTED,
            PluginEvents.PROJECT_OPENED,
            PluginEvents.PROJECT_CLOSED,
            PluginEvents.FILE_SAVED,
            PluginEvents.FILES_CHANGED,
            PluginEvents.EDITOR_FILE_OPENED,
            PluginEvents.EDITOR_FILE_CLOSED
        )
        for (name in names) {
            context.events.subscribe(name) { event -> record_event(context, event) }
        }
    }

    private fun record_event(context: PluginContext, event: PluginEvent) {
        val count = (context.storage.get("event_count")?.toIntOrNull() ?: 0) + 1
        context.storage.set("event_count", count.toString())
        val detail = event.data["file"]?.let { " $it" } ?: ""
        val line = "#$count ${event.name}$detail"
        val history = (context.storage.get("event_log") ?: "")
            .split("\n")
            .filter { it.isNotBlank() } + line
        context.storage.set("event_log", history.takeLast(100).joinToString("\n"))
        context.output.channel("events").log(line)
    }
}
