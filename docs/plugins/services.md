# 服务参考

这篇是插件能调用的全部能力(服务)的参考。你的入口类 `onLoad` 收到一个 `PluginContext`,它身上的每个属性就是一项服务。清单字段见 [manifest.md](manifest.md),各位置怎么写见 [extension-points.md](extension-points.md),线程与超时规则见 [threading-and-errors.md](threading-and-errors.md)。

```kotlin
interface GostudioPlugin {
    suspend fun onLoad(context: PluginContext)
    suspend fun onUnload() {}
}
```

`PluginContext` 的全部成员:

| 成员 | 干什么 |
|---|---|
| `plugin` | 你这个插件自己的信息(id、版本、目录) |
| `host` | 宿主 App 的信息(版本号、接口等级) |
| `scope` | 插件专属的协程作用域(你的回调都在这里跑) |
| `commands` | 登记命令实现 |
| `views` | 登记视图实现 |
| `tools` | 登记工具实现 |
| `events` | 订阅事件 |
| `processes` | 执行容器内命令 |
| `tasks` | 在编辑器里登记长驻任务(输出进输出面板) |
| `terminals` | 打开终端界面 |
| `workspace` | 读写当前项目的文件与配置 |
| `toolchains` | 查询 / 安装工具链 |
| `ui` | 界面服务(弹窗、打开界面、悬浮窗、图标……) |
| `storage` | 插件私有键值存储 |
| `settings` | 读写声明式设置 |
| `output` | 输出通道 |
| `logger` | 写日志 |
| `clipboard` | 剪贴板 |
| `editor` | 编辑器现场与诊断(光标、选区快照,错误列表) |
| `secrets` | 加密键值存储(适合存 API Key、访问令牌) |
| `peers` | 查看其他已启用的插件 |
| `tutorials` | 本插件和其他已启用插件声明的教程 |

## plugin 与 host:我是谁、宿主是谁

```kotlin
data class PluginSelf(val id: String, val version: String, val dir: File, val assetsDir: File, val dataDir: File)
data class HostInfo(val appVersionName: String, val appVersionCode: Int, val apiLevel: Int)
```

- `context.plugin.dir` — 插件安装目录(升级会被覆盖,别在这存持久数据)。
- `context.plugin.assetsDir` — 插件包里的 `assets/`,只读。
- `context.plugin.dataDir` — 插件数据目录,升级不丢、卸载才删。自由使用,但键值存储和设置已有专门服务(见下),一般不用自己写文件。
- `context.host.apiLevel` — 宿主当前提供的插件接口等级,可用于按等级走不同逻辑。

## scope:插件专属协程作用域

`context.scope` 是单线程串行的协程作用域:同一插件的回调(命令、工具、事件、`onLoad`)不会并发,一个跑完才跑下一个;插件停用时被取消。**在你的回调里可以直接挂起**,耗时活用 `context.scope.launch { … }` 排到同一个单线程作用域稍后执行(不阻塞当前处理函数,也不会另开线程)。不要自建线程、不要用全局静态变量存状态(见 [threading-and-errors.md](threading-and-errors.md))。

## commands:登记命令实现

```kotlin
context.commands.register(id: String, handler: suspend (CommandArgs) -> Unit)
```

```kotlin
context.commands.register("hello") { args ->
    // args.project: ProjectHandle? — 当前项目(可能没有)
    // args.file: String?        — 触发时的文件(文件树长按 = 被长按的文件)
    // args.params: Map<String, String>
    context.ui.toast("Hello ${args.file ?: "world"}")
}
```

清单 `commands` 里声明的每个 `id` 都要在这里登记实现;登记清单里没有的 id 会导致 `onLoad` 失败。同一个 `id` 后登记的覆盖先登记的。

## views:登记视图实现

```kotlin
context.views.register(id: String, content: @Composable (UiScope) -> Unit)
```

`UiScope` 提供:

| 成员 | 说明 |
|---|---|
| `plugin` | 插件信息(PluginSelf) |
| `project` | 当前项目(可能为 null) |
| `input` | 打开视图时传入的参数(`ui.openPage(viewId, input)` 的 `input`) |
| `activity` | 当前 Activity;全屏容器(`screen`)里非空,其他容器可能是 null |
| `container` | 这个视图当前显示在哪种容器里:`sheet` / `page` / `screen` / `editor.panel` / `editor.output` / `editor.side` / `home.tab` / `floating`(常量在 `UiContainers`)。同一个视图可能出现在不同容器(例如声明为 `editor.side` 的视图,不在编辑器里打开时会回落成 `page`),按它决定要不要自己画顶栏:`page` / `screen`(清单标题非空时)/ `home.tab` 这些容器宿主已经画了顶栏与返回 |
| `setTitle(title)` | 改顶栏标题(任意线程可调)。只改文字:打开全屏时清单 `title` 为空字符串的视图本来就没有顶栏,调它也不会让顶栏出现 |
| `close(result)` | 关闭并把 `result` 作为 `openSheet` / `openPage` / `openScreen` 的返回值(任意线程可调) |

## tools:登记工具实现

```kotlin
context.tools.register(id: String, handler: suspend (input: String, options: Map<String, String>) -> String)
```

处理函数的返回值显示在工具结果区。超时(`timeoutMs`,默认 60 秒)按失败显示。参数 `options` 的键是表单字段 `id`,值都是字符串(开关是 `"true"` / `"false"`)。

## events:订阅事件

```kotlin
context.events.subscribe(name: String, handler: suspend (PluginEvent) -> Unit)
```

```kotlin
context.events.subscribe(PluginEvents.FILE_SAVED) { event ->
    // event.name: 事件名
    // event.project: ProjectHandle?
    // event.data: Map<String, Any?> — 涉及文件的事件带 data["file"](绝对路径)
}
```

事件名常量在 `PluginEvents`:`APP_STARTED`、`PROJECT_OPENED`、`PROJECT_CLOSED`、`FILE_SAVED`、`FILES_CHANGED`、`EDITOR_FILE_OPENED`、`EDITOR_FILE_CLOSED`。事件总表见 [extension-points.md](extension-points.md)。懒加载的插件要想收到某事件,记得把它写进清单的 `activationEvents`。

## processes:执行命令

命令在 App 内置的 Linux 容器(proot 环境)里执行,环境自动带上全部已安装工具链的 PATH 与环境变量;启动前宿主会刷新容器内 DNS。

```kotlin
data class ProcessSpec(
    val command: String,                 // 要执行的命令
    val workingDir: String? = null,      // 工作目录:宿主绝对路径(如 project.root.absolutePath)或 /home/ 开头的容器内路径
    val env: Map<String, String> = emptyMap(),  // 额外环境变量,覆盖同名默认值
    val stdin: Boolean = false,          // 是否需要写标准输入
    val timeoutMillis: Long = 0L         // >0 时超时终止;0 表示不限时
)
```

### 一次性命令:run

```kotlin
val result: ProcessResult = context.processes.run(
    ProcessSpec(command = "go version", timeoutMillis = 30_000)
)
// ProcessResult(exitCode, stdout, stderr, timedOut)
if (result.exitCode == 0) context.ui.toast(result.stdout.trim())
```

`run` 等命令结束,返回完整输出。执行期间两路输出持续收集,输出很多也不会卡住。超时的含义:**进程一直不退出**才算超时——到时终止进程,`timedOut = true`,输出是到时前已收到的部分。命令本身很快结束、只是输出很多(超过内部 256 行缓冲)的情况**不会**被误判超时,你会拿到完整输出。

### 长驻命令:start

```kotlin
val handle: ProcessHandle = context.processes.start(
    ProcessSpec(command = "demo-server", workingDir = project.root.absolutePath, stdin = true)
)
context.scope.launch {
    for (line in handle.stdout) context.logger.i(line)   // 按行收标准输出
}
context.scope.launch {
    for (line in handle.stderr) context.logger.e(line)   // 标准错误是独立通道
}
handle.stdin?.write("quit\n")      // 先发退出指令
handle.stop()                      // 再停止(只终止这一个进程及其子进程,不影响别的进程)
val code = handle.awaitExit()      // 最后等退出;进程都退出了就别再写 stdin / stop
```

要点:

- `stdout` / `stderr` 是每行一个元素的通道(`ReceiveChannel<String>`),要**持续读取**;每路缓冲 256 行,不读时进程输出会因管道写满而暂停(有意的背压,防止内存无限增长)。只关心退出结果就用 `run`,长驻进程要么持续读两路,要么改用 `tasks.start`(输出自动进输出面板)。
- `stop()` 只停这个进程的会话,不会误伤 gopls 或别的进程。注意:`stop()` 是同步的,**会阻塞调用线程一小段时间**(先发停止信号、等一小段、必要时强制结束,通常 1 秒以内)。不要在主线程(比如视图的按钮回调)里直接调——放到 `context.scope.launch { handle.stop() }` 里;在插件回调里直接调没问题(那本来就是后台线程)。
- 进程意外退出不抛异常:通道关闭、`exitCode` 更新,由你自行处理。

### guestPath:路径换算

```kotlin
val guest: String? = context.processes.guestPath(project.root.absolutePath)
// 返回容器内路径,可拼进命令文本;路径不在容器可见范围时返回 null
```

## tasks:登记长驻任务

**做什么**:让一个长驻工作(开发服务器、构建、监控)出现在编辑器里——运行按钮变「停止」,输出自动进输出面板。

```kotlin
data class TaskSpec(val title: String, val project: ProjectHandle?, val stop: suspend () -> Unit)
interface TaskHandle : OutputSink {   // OutputSink = log(line) + error(line)
    fun finish(success: Boolean)
}
```

```kotlin
val task = context.tasks.start(
    TaskSpec(title = "demo-server", project = project, stop = { server.stop() })
)
task.log("listening on :8080")
task.error("port busy")
task.finish(true)      // 干完了主动收尾
```

要点:

- `finish(success)` 的 `success` 表示「任务按预期收尾」:正常跑完算 `true`,用户主动停止也算 `true`;只有异常退出(进程崩溃、出错)才传 `false`。
- `stop` 是用户点停止时宿主先调的回调;宿主调它之后 10 秒你还没 `finish`,宿主强制结束。插件停用时,它登记的全部任务走同样的流程。
- `stop` 回调跑在插件自己的串行作用域里,可以安全挂起。
- 带了 `project` 的任务会「占用」对应项目的运行按钮(用户在那里点停止);**不带 `project` 的任务没有停止入口**,只能等它自己结束或停用插件——所以持续型任务尽量带上 `project`。
- 任务**开始**的那一刻,如果带的是当前打开的项目,编辑器底部的日志弹窗会自动弹到半屏、切到「输出」页签(这一页上一次的输出会先清掉,「日志」页签不动;用户点完构建、运行不用自己去找输出;软键盘弹着的时候弹窗先不显示,等键盘收起来再出现)。`task.log` / `task.error` 写的每一行都进这个「输出」页签,按写的顺序原样显示(不再加插件名)。所以构建、运行这类任务要把步骤写出来——执行的命令、目标平台、结果和用时——否则编译器没输出时面板会是空的。后台性质、会在用户没操作时自己启动的任务(心跳、自动同步)别带当前项目,否则弹窗会被反复弹开。

## terminals:打开终端

```kotlin
context.terminals.open(
    title = "Demo",
    sessions = listOf(
        TerminalSpec(command = "top", title = "进程"),
        TerminalSpec(command = "sh", workingDir = project.root.absolutePath)
    )
)
```

打开终端界面,每个 `TerminalSpec` 一个页签并立即执行命令。环境同样带全部已安装工具链。

## workspace:读写当前项目

```kotlin
interface Workspace {
    val currentProject: ProjectHandle?          // 当前打开的项目(可能为 null)
    val projectsRoot: File?                     // 宿主的项目根目录(拿不到时为 null)
    fun readFile(project: ProjectHandle, relativePath: String): String?
    fun writeFile(project: ProjectHandle, relativePath: String, content: String): Boolean
    fun list(project: ProjectHandle, relativeDir: String = ""): List<ProjectEntry>
    fun projectFile(project: ProjectHandle, name: String): File
    fun config(project: ProjectHandle): ProjectConfig
}
data class ProjectHandle(val root: File, val name: String, val kind: String?)
data class ProjectEntry(val name: String, val relativePath: String, val isDirectory: Boolean)
```

- 文件读写**限制在项目根目录内**:传项目内的相对路径,`..` 逃逸会被拒绝。
- `workspace.projectsRoot` 是宿主的项目根目录(「新建项目」「导入项目」的项目都放在它下面),克隆仓库时把目标目录放在这里;拿不到时为 null。
- `workspace.projectFile(project, "cache.json")` 返回 `<项目>/.gostudio/plugins/<你的插件id>/cache.json`——插件专属、可读写,适合放跟项目相关的临时数据。
- `workspace.config(project)` 读写项目配置树(点路径,如 `get("app.app_name")`),`set` 之后调 `save()` 落盘;用户在 IDE 里保存项目配置不会丢掉你写进去的键。读到的值是普通类型:布尔、数字(整数是 `Long`,小数是 `Double`)、字符串,数组和对象读成 `List` / `Map`(如 `get("app.permissions") as? List<*>`);`set` 也接受 `List` / `Map`。

## toolchains:查询与安装工具链

```kotlin
val states: StateFlow<List<ToolchainState>>      // 全部已登记工具链的状态
suspend fun ensureInstalled(id: String): Boolean
data class ToolchainState(val id: String, val name: String, val installedVersion: String?, val status: ToolchainStatus)
enum class ToolchainStatus { NOT_INSTALLED, INSTALLED, INSTALLING, FAILED }
```

```kotlin
if (context.toolchains.ensureInstalled("node")) {
    // 已安装(没装会先弹宿主的安装进度界面并等装完;用户可收起弹窗,安装继续)
}
```

`ensureInstalled` 返回「是否已安装」;安装失败返回 false。工具链怎么声明见 [extension-points.md](extension-points.md)。

## ui:界面服务

| 函数 | 干什么 |
|---|---|
| `toast(message)` | 轻提示(任意线程可调) |
| `confirm(title, message, confirmText = "确定", cancelText = "取消"): Boolean` | 确认框;界面被销毁时返回 false |
| `prompt(title, message = "", initial = ""): String?` | 单行输入框;取消返回 null |
| `choose(title, options: List<Choice>): Choice?` | 底部弹出的选择列表;`Choice(id, label)`,取消返回 null |
| `withProgress(title) { progress -> … }: T` | 带进度等待:代码块在后台跑,弹窗只显示进度;`progress.update(message, percent)`(percent 可 null 表示不确定) |
| `openSheet(viewId, title = null, input = null): Any?` | 底部弹层打开本插件登记的视图 |
| `openPage(viewId, input = null): Any?` | 整页打开 |
| `openScreen(viewId, input = null): Any?` | 全屏打开(`UiScope.activity` 非空) |
| `openSide(viewId, input = null): Any?` | 在编辑器里从右侧滑入面板,打开本插件 `container = "editor.side"` 的视图;当前不在编辑器里时自动按 `openPage` 打开 |
| `openWeb(url, title = null)` | 用宿主内置网页预览打开网址(适合本地开发服务器) |
| `openFile(file, symbol = null)` | 在编辑器打开文件;`symbol` 非空时跳到该名字的函数/声明处。`file` 一般用项目内相对路径,绝对路径也可以 |
| `importProject(dir): Boolean` | 把一个目录登记为项目并打开编辑器(补项目配置、加入「最近项目」、打开后自动 `go mod tidy`)。目录不是 GoStudio 项目(没有 `go.mod` 或 `.gostudio` 项目配置)时提示原因并返回 `false`。克隆完仓库用它把结果交给宿主 |
| `showFloating(viewId, input = null): FloatingHandle` | 把视图显示成系统悬浮窗;`handle.close()` 关闭。**悬浮窗不获取键盘焦点** |
| `saveToDownloads(file): Boolean` | 把文件导出到系统「下载」目录 |
| `installApk(file): Boolean` | 请求安装一个 APK(会先把文件复制到宿主可对外共享的目录再交给系统,原文件不动)。没有「允许安装未知应用」权限时,宿主会打开系统设置页并记住这次安装:用户授权后回到 App,**自动继续**调起安装,不用你再做任何事;这种情况下返回 `false` 只表示「这次没有立即调起」,不要再当成失败去提示。回到 App 时用户仍然没授权,这次安装才会被放弃(宿主会提示一句) |
| `share(file, mimeType)` | 唤起系统分享(同上,先复制到宿主可对外共享的目录) |
| `icon(name): ImageVector?` | 按名字取宿主图标集里的图标;没有返回 null(名字与自绘做法见 [icons.md](icons.md)) |

```kotlin
val choice = context.ui.choose("选择框架", listOf(
    Ui.Choice("react", "React"),
    Ui.Choice("vue", "Vue"),
))
val result = context.ui.withProgress("安装依赖中") { progress ->
    progress.update("下载中", null)
    // 干活;弹窗被销毁(如切换深色模式)也不影响这里跑完
    context.processes.run(ProcessSpec(
        command = "npm install", workingDir = project.root.absolutePath, timeoutMillis = 300_000
    ))
}
if (result.exitCode == 0) context.ui.toast("依赖装好了")
```

规则:

- 确认 / 警告类交互**必须用这几个函数**,不要在自己画的界面里自造居中弹窗。
- 弹层和悬浮窗由宿主限制最大高度,**内容超出时由你自己加滚动**(`LazyColumn` 或 `verticalScroll`)。
- `toast` 只放轻提示;重要信息引导用户到自己的页面或输出通道。
- 等待类弹窗( confirm / prompt / choose)在界面被销毁时按「无法显示」返回 false / null;`withProgress` 的代码块照常跑完。
- `openSide` 在编辑器里从右侧滑入面板,打开本插件 `container = "editor.side"` 的视图;返回值是视图里 `scope.close(result)` 传出的值,用户按返回键或手势关闭时返回 null。当前不在编辑器里时自动按 `openPage` 打开;面板已经打开时再次打开会替换内容,前一次调用立刻返回 null;插件被停用时面板立即关闭。面板内容区由插件自己画(含标题栏和关闭按钮,关闭用 `scope.close()`),内容超高时自己加滚动;这个容器里 `UiScope.activity` 是编辑器所在的 Activity。

## storage:插件私有键值存储

```kotlin
context.storage.set("token", "abc")     // 值只能是字符串
val token: String? = context.storage["token"]   // get 带运算符重载,也能写成 get("token")
context.storage.remove("token")
context.storage.keys()                  // 全部键
```

内存缓存 + 原子落盘到插件数据目录的 `storage.json`。值只能是字符串。**可以从任意线程调用。**

## settings:声明式设置

```kotlin
val v: Any? = context.settings.get("autoFormat")       // 用户没设置过时返回清单里的 default
context.settings.set("autoFormat", false)
context.settings.changes("autoFormat")                  // Flow<Any?>,值变化时发射
val projectSettings = context.settings.forProject(project)   // project 作用域的键必须经它读写
```

读写带内存缓存,重复读不会反复落盘;`changes` 的通知对**所有**拿到 `Settings` 的地方都生效——详情页、编辑器设置、以及你经 `forProject(project)` 拿到的视图,谁改了都能收到。

卸载插件时,它在内存里的设置缓存会一并失效;重新安装同一个插件后读到的是清单里的默认值(旧设置随插件数据目录一起删掉了)。

设置项在清单 `configuration` 里声明,宿主负责界面与保存(见 [manifest.md](manifest.md))。**可以从任意线程调用。**

## output:输出通道

```kotlin
val out = context.output.channel("build")
out.log("step 1")      // 普通行
out.error("boom")      // 错误行,显示为错误色
```

输出显示在编辑器底部日志弹窗的「日志」页签里(按「插件名 / 通道名」区分),并进入插件日志页。任务句柄(`context.tasks.start` 返回的 `TaskHandle`)上的 `log` / `error` 不走这里,它们进「输出」页签。**可以从任意线程调用。**

## logger:日志

```kotlin
context.logger.i("普通信息")
context.logger.w("警告")
context.logger.e("出错了", error)   // 可带 Throwable
```

写入宿主日志文件与你的插件日志页(标签 `plugin/<你的id>`)。用户在「插件详情 → 查看日志」能看到。**可以从任意线程调用。**

## clipboard:剪贴板

```kotlin
val text: String? = context.clipboard.read()
context.clipboard.write("copied")
```

## editor:编辑器现场与诊断

```kotlin
val snap = context.editor.snapshot()   // suspend;没有打开的文件时返回 null
// EditorSnapshot:
// project   — 快照所属项目(ProjectHandle)
// file      — 当前文件的绝对路径
// line / column — 光标行号与列号,从 1 开始
// selection — 选中的文本,没有选中时是空字符串

val list = context.editor.diagnostics(project)            // 当前文件的诊断
val some = context.editor.diagnostics(project, "main.go") // 指定项目内相对路径
```

`suspend fun diagnostics(project, relativePath = null): List<Diagnostic>`,不传 `relativePath` 表示当前文件。`Diagnostic` 的行号、列号从 1 开始,未知为 0;`severity` 为 `ERROR` / `WARNING` / `INFO`;`source` 目前固定是 `"gopls"`;文件不在项目内或没有语言服务时返回空列表。

`snapshot()` 与 `diagnostics()` 都可以从任意线程调用。

## secrets:加密键值存储

```kotlin
context.secrets.set("api_key", "sk-…")     // 值只能是字符串
val key: String? = context.secrets.get("api_key")
context.secrets.remove("api_key")
context.secrets.keys()                     // 全部键
```

系统加密存储,按插件隔离:你的插件读不到别的插件的 secrets。插件升级数据保留,**卸载即删**。加密存储初始化失败时,宿主自动回退到普通私有存储(不报错)。适合放 API Key、访问令牌这类敏感值。

## peers:其他已启用的插件

```kotlin
for (peer in context.peers.installed) {
    // peer.id / peer.name / peer.version / peer.dir / peer.skillsDir
}
```

`installed` 列出其他已启用的插件,**不含自己**,也不含停用与不兼容的插件。`skillsDir` 是插件包里的 `skills/` 目录(没有就是 null),AI 助手用它发现别的插件贡献的技能。

## tutorials:插件声明的教程

需要清单 `"api": 3`。`context.tutorials.all` 列出**所有已启用插件**(含你自己)在清单 `tutorials` 里声明的教程,按插件名排序:

```kotlin
for (tutorial in context.tutorials.all) {
    val first = tutorial.lessons.first()
    val markdown = File(tutorial.assets_dir, first.file).readText()   // 文件 IO 放到后台线程做
}
```

`Tutorial` 的字段:`owner_id` / `owner_name`(属于哪个插件)、`id`、`title`、`summary`、`category`(没写时是空字符串)、`lessons`(每课有 `id`、`title`、`file`)、`assets_dir`(所属插件包的 `assets/` 目录,找不到插件记录时为 null)。`file` 相对于 `assets_dir`。

学习插件就是靠它把各个插件的教程汇总到「学习」页的;写教程的清单格式见 [extension-points.md](extension-points.md) 的「教程」一节。
