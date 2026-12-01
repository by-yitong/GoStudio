# 扩展区域:每个位置怎么写

这篇讲每个扩展区域(插件可以接入的位置)怎么写:清单里声明什么、代码里登记什么、给一个完整可复制的小例子。清单字段的完整定义见 [manifest.md](manifest.md),用到的服务函数的完整签名见 [services.md](services.md)。

所有扩展区域都是同一个套路,先记住这个总纲:

1. **清单里声明**:凡是用户没点之前就要看得见的东西(菜单项、模板卡片、页签、语言、工具链卡片、设置项),写在 `manifest.json` 里。底座不运行你的代码就能把它们显示出来。
2. **代码里实现**:用户点了之后的行为,在 `onLoad` 里用 `context` 登记。清单里声明了的命令 / 工具 / 视图,代码里必须登记实现;声明了却没实现,第一次用到时按插件加载失败处理。

## 命令与菜单

**做什么**:在六个位置加入口,点了执行你的代码。

清单(声明两个入口:一个挂在「更多」菜单、一个挂在工具页):

```jsonc
"commands": [
  { "id": "hello", "title": "打个招呼", "icon": "Info" },
  { "id": "cleanup", "title": "清理缓存", "icon": "Delete" }
],
"menus": [
  { "location": "editor.more", "command": "hello",
    "when": { "projectKind": "go", "fileExtensions": [".go"] } },
  { "location": "tools.page", "command": "cleanup" }
]
```

代码(登记实现):

```kotlin
class DemoPlugin : GostudioPlugin {
    override suspend fun onLoad(context: PluginContext) {
        context.commands.register("hello") { args ->
            context.ui.toast("你好,${args.project?.name ?: "无项目"}")
        }
        context.commands.register("cleanup") { args ->
            if (context.ui.confirm("清理缓存", "确定要清理吗?")) {
                // 干活……
                context.ui.toast("已清理")
            }
        }
    }
    override suspend fun onUnload() {}
}
```

六个 `location` 与 `when` 条件的完整表格见 [manifest.md](manifest.md) 的 menus 一节。三条要点:

- `when` 只能表达「项目类型 / 文件扩展名 / 文件名」三种静态条件,**表达不了「构建中」这类运行状态**。
- 命令处理函数收到的 `CommandArgs` 带 `project`(当前项目)、`file`(触发时的文件,文件树长按时是被长按的文件)、`params`(保留参数)。
- 从菜单或项目动作触发你的命令前,宿主会先把编辑器里未保存的文件保存一遍,你的命令拿到的是刚落盘的内容;工具弹窗执行工具前**不**做这件事。
- 菜单点击时你的处理函数已经跑在插件的串行作用域里,可以直接挂起(比如弹确认框),不用自己开线程。

## 视图(六种界面容器)

**做什么**:用 Compose 画一个界面,出现在六种容器之一。

| container | 出现在哪 | 备注 |
|---|---|---|
| `sheet` | 底部弹层 | 宿主限制最大高度(约半屏) |
| `page` | 主界面整页,从右侧推入,带返回 | 适合长内容;切换深色模式、旋转屏幕时页面保留,不会被关闭 |
| `screen` | 全屏独立界面 | `UiScope.activity` 非空,可以用原生控件;打开时宿主读清单 `title`:空字符串 `""` 不显示顶栏,宿主也不给状态栏、导航栏留位置(全屏沉浸,系统栏的留白由视图自己处理,例如 `Modifier.statusBarsPadding()`);非空显示带标题的顶栏,系统栏的位置由宿主留好;运行中 `scope.setTitle` 只改标题文字,不会让顶栏重新出现 |
| `editor.panel` | 编辑器左侧抽屉的新页签 | 每个插件最多 2 个,超出按 `page` 处理 |
| `editor.output` | 编辑器底部日志弹窗的新页签 | 每个插件最多 2 个,超出按 `page` 处理 |
| `editor.side` | 编辑器内从右侧滑入的面板 | 由 `ui.openSide` 打开;面板已经打开时再开会替换内容;内容区(含标题栏和关闭按钮)由插件自己画 |

**注意:自动出现在界面上的只有 `editor.panel` 与 `editor.output` 两种页签**。`sheet` / `page` / `screen` 都要由你的代码打开:命令里调 `ui.openSheet` / `ui.openPage` / `ui.openScreen`、把视图挂到设置页、或用 `ui.showFloating` 显示成悬浮窗;`editor.side` 由 `ui.openSide` 打开(当前不在编辑器里时自动按 `openPage` 打开)。所以给这几类容器留个命令入口,用户才点得到。

清单:

```jsonc
"views": [
  { "id": "dashboard", "title": "看板", "icon": "Dashboard", "container": "page" }
]
```

代码:

```kotlin
context.views.register("dashboard") { scope ->
    // scope: UiScope,带 plugin / project / input / activity
    val items = remember { mutableListOf("任务一", "任务二") }
    LazyColumn {
        items(items.size) { i ->
            Text(
                items[i],
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { scope.close(items[i]) }   // 关闭并把值作为 openPage 的返回值
                    .padding(16.dp)
            )
        }
    }
}
```

在你自己的命令里打开它:

```kotlin
context.commands.register("open-dashboard") { args ->
    val picked = context.ui.openPage("dashboard", input = "任意要传进去的东西")
    // picked = 视图里 scope.close(result) 传出的值;用户直接返回则是 null
}
```

要点:

- 视图内容(`@Composable`)在**主线程**执行,按普通 Compose 规则写。
- **弹层和悬浮窗的内容超出时,由插件自己加滚动**(宿主只限制最大高度,不帮你包滚动)。给内容套 `LazyColumn` 或 `Modifier.verticalScroll(rememberScrollState())`。
- 全屏(`screen`)容器里可以用 `androidx.activity.compose.BackHandler` 拦截返回:顶栏的返回箭头会先交给视图里登记的返回处理,没有才关闭页面(`androidx.activity` 是宿主自带的库,写 `compileOnly`);顶栏隐藏时(清单 `title` 为空字符串),返回就完全靠系统返回手势 / 按键走这个处理。
- 顶栏显不显示在打开视图时按清单 `title` 定死:`scope.setTitle("…")` 只改标题文字,对本来就没有顶栏的视图不会让它出现。
- 界面配色用 `MaterialTheme.colorScheme`,会自动跟随 App 的深浅色和强调色;不要自造弹窗——确认框、输入框、选择列表用 `ui.confirm` / `ui.prompt` / `ui.choose`(见 [services.md](services.md))。
- 视图里自己叠的子页面(比如设置分区之间推入 / 返回),转场请用界面工具包的 `page_motion`(`push_enter` / `push_exit` / `pop_enter` / `pop_exit`,见 `com.jmwl.gostudio.ui.components.page_motion`):推入是新页从右侧整页滑入、旧页向左让位三成,返回反向,与宿主页面转场同一节奏;不要淡入淡出。底部弹层(sheet)仍是从下往上,不在这套规范里。
- `scope.setTitle("标题")` 和 `scope.close(result)` 可以从任意线程调用。
- 插件被停用 / 出错 / 卸载时,它打开中的界面会被宿主立即关闭。

## 工具

**做什么**:做一个「输入 → 输出」的处理。用户在编辑器里点开一个工具弹窗,输入内容、填几个选项,点「运行」,得到一段可以复制的结果。

清单(带一个开关字段):

```jsonc
"tools": [
  {
      "id": "word-count", "name": "字数统计", "icon": "TextFields", "description": "统计字符数",
    "fields": [
      { "id": "countSpaces", "title": "统计空格", "type": "boolean", "default": false }
    ],
    "timeoutMs": 30000
  }
]
```

代码:

```kotlin
context.tools.register("word-count") { input, options ->
    val countSpaces = options["countSpaces"] == "true"   // 开关传字符串 "true"/"false"
    val text = if (countSpaces) input else input.replace(" ", "")
    "共 ${text.length} 个字符"     // 返回的字符串显示在结果区,可复制
}
```

**入口放在哪**:默认在编辑器右上角「更多」菜单的尾部。想放到编辑工具栏(撤销、重做那一行),或者两处都放,给工具加 `showIn`(需要清单 `"api": 4`):

```jsonc
{ "id": "json2go", "name": "json2go", "description": "粘贴 JSON,生成 Go 结构体", "showIn": ["toolbar"], "timeoutMs": 30000 }
```

| `showIn` 写什么 | 入口在哪 |
|---|---|
| 不写 | 只在「更多」菜单 |
| `["toolbar"]` | 只在编辑工具栏 |
| `["more"]` | 只在「更多」菜单 |
| `["toolbar", "more"]` | 两处都有 |

两处的入口打开的是同一个弹窗。编辑工具栏只在打开了文件、且不在 Markdown 预览时才显示,上面的入口是纯文字按钮;「更多」菜单里的入口带图标。写了不认识的值,或者数组是空的,装包时会报错。

要点:处理函数超过 `timeoutMs`(默认 60 秒)会被终止并按失败显示;工具是串行执行的,慢工具会挡住同一插件的其他处理函数,耗时活建议转 `tasks`(见 [threading-and-errors.md](threading-and-errors.md))。

## 项目模板

**做什么**:在「新建项目」弹窗加一张模板卡,可带表单字段、创建后自动执行命令。

清单:

```jsonc
"projectTemplates": [
  {
    "id": "demo-site", "title": "Demo 站点", "icon": "Link", "description": "一个演示站点",
    "directory": "assets/site-template",
    "projectNameField": "appName",
    "fields": [
      { "id": "appName", "title": "应用名称", "type": "text", "required": true },
      { "id": "packageName", "title": "包名", "type": "text", "required": true,
        "pattern": "^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$", "auto": "com.gs.{{slug:appName}}" },
      { "id": "icon", "title": "应用图标", "type": "image", "default": "icon.png" }
    ],
    "config": { "app.app_name": "{{appName}}", "app.package_name": "{{packageName}}", "app.icon_path": "{{icon}}" },
    "afterCreate": ["npm install"]
  }
]
```

上面三行字段对应三种常用写法:`projectNameField` 让应用名称直接当项目名(弹窗不再问「项目名称」);`auto` 让包名跟着应用名称自动填、用户改过就不再变;`image` 让用户可选一张图当图标(不选就用模板目录里 `icon.png` 那张)。都可省略,最简单的模板一个字段都不写也行。字段与占位符的完整说明见 [manifest.md](manifest.md)。

模板文件放在插件包的 `assets/site-template/`(源码里放 `plugin-assets/site-template/`,打包时映射为 `assets/`)。创建项目时:

1. 整个目录拷贝到新项目根(符号链接不拷贝;二进制与非 UTF-8 文件原样拷贝、不重新编码;字段值里含 `..` 时直接拒绝创建);
2. 文件名和 UTF-8 文本内容里的 `{{projectName}}`、`{{<字段id>}}` 被替换成真实值;
3. `config` 里的键值写进项目配置(值同样支持占位符):键是点路径,都会写进去——`app.*` 对应配置里的 `app` 段(`app.app_name` / `app.package_name` 留空时回退项目名 / `com.gs.<项目名的英文数字串>`),`demo.framework` 这类自造前缀写到独立的段;之后用户在 IDE 里保存项目配置,不会丢掉插件写进去的键;
4. 项目根 `go.mod` 里写的 Go 版本比用户装的工具链旧时,抬到已装工具链的主次版本(装的是 1.26.4 就写 `go 1.26`);不会降、也不会高过已装版本,子目录里模块自己的 `go.mod` 不动;
5. 依次执行 `afterCreate` 里的命令(在容器内、项目根目录,环境带全部已安装工具链;每条命令最多 10 分钟)。创建与执行期间主界面右下角显示「正在创建 <项目名>」浮标。

失败分两种,别混:第 1–4 步(**生成模板文件**)失败 → 删除半成品目录、不写项目配置、不进入项目,提示失败原因;第 5 步 **`afterCreate` 命令失败或超时** → 项目保留、项目配置照常写入、照常进入项目,只提示「初始化命令执行失败: <那条命令>」,进项目后可以手动补跑。

注意:想让用户以后能改 `config` 写进去的值(如应用名),同时声明一个 `scope = "project"` 的设置项,不要只依赖配置文件。

## 项目类型

**做什么**:定义一类新项目(比如 React 站点),给它配运行 / 构建 / 打包等动作。

清单:

```jsonc
"projectKinds": [
  {
      "id": "demo-site", "title": "Demo 站点", "template": "demo-site", "icon": "Link",
    "markers": ["demo.config.json"],
    "actions": {
      "run": "run", "build": "build", "preview": "preview", "pack": "pack", "design": "design"
    }
  }
]
```

动作对应的命令也要声明和实现:

```jsonc
"commands": [
  { "id": "run", "title": "运行", "icon": "PlayArrow" },
  { "id": "build", "title": "构建", "icon": "Build" }
]
```

```kotlin
context.commands.register("run") { args ->
    val project = args.project ?: return@register
    // 启动长驻进程,把它的输出搬进任务(任务输出自动进编辑器输出面板)
    val server = context.processes.start(
        ProcessSpec(command = "demo-server", workingDir = project.root.absolutePath)
    )
    val task = context.tasks.start(
        // 用户点运行按钮旁的「停止」时,宿主先调用 stop,再强制收尾
        TaskSpec(title = "运行 ${project.name}", project = project, stop = { server.stop() })
    )
    context.scope.launch {
        for (line in server.stdout) task.log(line)
        task.finish(true)
    }
    context.scope.launch {
        for (line in server.stderr) task.error(line)
    }
}
```

要点:

- 判定顺序:项目配置的 `template` 命中 → 全部 `markers` 文件存在 → 都不中为内置 `go`。
- 上面的例子里模板和项目类型的 `id` 都叫 `demo-site`,没问题:查重只在同一类贡献内部做。想区分得更清楚也可以起不同的名字(内置「App 界面」插件就是模板 `app-ui`、项目类型 `app-ui-project`)。
- `actions` 的键只有五个:`run` / `build` / `preview` / `pack` / `design`;未声明的动作不出现在界面上。
- 运行按钮:类型声明了 `run` 就执行它;类型既不是 `go` 又没声明 `run` 的项目,不显示运行和构建按钮。
- `run` / `build` 这类动作常用 `tasks` + `processes` 配合,写法见 [services.md](services.md) 的 Tasks 一节。
- `pack` 动作对应的命令负责产出安装包。用户在「项目配置 → 签名」里给项目配了自己的签名文件时,宿主**只**在执行这个命令时带上四个参数:`args.params["signing.keystore"]` 是签名文件在宿主私有目录里的路径(JKS / PKCS12 / BKS),`signing.store_password` 是密钥库口令,`signing.alias` 留空表示用文件里的第一个条目,`signing.key_password` 留空表示同密钥库口令;没配签名时没有这些键,按你自己的默认方式签名。口令是敏感信息,不要写进日志、项目文件或分享出去的安装包。

## 语言

**做什么**:让编辑器支持一门新语言——高亮、注释、可选的语言服务(补全 / 诊断 / 格式化)。

清单:

```jsonc
"languages": [
  {
    "id": "demo", "name": "Demo", "extensions": [".demo"], "fileNames": ["Demofile"],
    "grammar": "assets/demo.tmLanguage.json",
    "configuration": "assets/demo-language-configuration.json",
    "lineComment": "//", "blockComment": ["/*", "*/"],
    "lsp": {
      "command": ["demo-language-server", "--stdio"],
      "requiresToolchain": "node",
      "initializationOptions": { "provideFormatter": true }
    }
  }
]
```

语法文件用 TextMate 格式(`*.tmLanguage.json`),放进插件包的 `assets/`。要点:

- 文件到语言的匹配:先 `fileNames` 精确匹配,再 `extensions` 小写匹配;都不命中按纯文本处理(不会默认当成 Go)。
- **注释按钮按语言出现**:声明了 `lineComment` / `blockComment` 的语言,编辑器才有对应的注释切换和快捷键。比如 Go 有行注释与块注释;JSON 没声明任何注释符,就没有注释按钮。
- `lsp.command` 在容器内执行、走标准输入输出,环境包含全部已安装工具链;`requiresToolchain` 指向的工具链没装时,该语言服务不启动(其他功能如高亮不受影响)。
- 一门语言声明了多个扩展名(外层 `extensions` 两项以上,或 `lsp.extensions` 两项以上)时,**每个扩展名各起一条语言服务连接**,不共享——一个扩展名的进程挂了不会拖累另一个。
- 编辑器里现有的补全 / 悬浮 / 格式化等开关,对你的语言服务同样生效。

## 工具链

**做什么**:声明一个可安装的环境(如 Node.js),用户在工具页一键安装;装好后它的 PATH 与环境变量对构建、终端、语言服务和插件进程都生效。

清单:

```jsonc
"toolchains": [
  {
    "id": "node", "name": "Node.js", "category": "development", "description": "JavaScript 运行环境",
    "version": "22",
    "path": ["/usr/local/node/bin"],
    "env": { "NODE_PATH": "/usr/local/node/lib/node_modules" },
    "detect": { "file": "/usr/local/node/bin/node" },
    "install": {
      "type": "archive", "url": "https://example/node.tar.gz", "sha256": "…",
      "stripComponents": 1, "target": "/usr/local/node"
    },
    "uninstall": { "type": "delete", "target": "/usr/local/node" }
  }
]
```

要点:

- **`id` 是全局的**:不同插件声明同一个 `id` 表示**同一套**工具链。两个插件都需要 `node` 时,用户只装一次;配方冲突时以先登记的为准。所以优先复用已有的 id(如 `node`、`git`),不要另起名字。
- 安装配方三种:`archive`(下载解压,支持镜像与校验和,或用插件自带的 `asset`)、`apk`(容器内包管理器)、`script`(容器内执行命令);卸载配方:`delete` / `apk` / `script`,不声明则只能装不能卸。
- `target` 是容器内绝对路径,路径换算规则与删除护栏见 [manifest.md](manifest.md)。
- 代码里可以查询和安装:`context.toolchains.states` 观察状态,`context.toolchains.ensureInstalled("node")` 未装时弹宿主的安装进度并等装完(见 [services.md](services.md))。

## 设置

**做什么**:声明设置项,宿主自动渲染界面、自动保存;代码里读值、监听变化。

清单(三种作用域各来一个):

```jsonc
"configuration": [
  { "key": "autoFormat", "title": "自动格式化", "type": "boolean", "default": true, "scope": "plugin" },
  { "key": "fontSize", "title": "字号", "type": "number", "default": 14, "scope": "editor" },
  { "key": "serverPort", "title": "服务端口", "type": "number", "default": 8080, "scope": "project" }
]
```

代码:

```kotlin
val autoFormat = context.settings.get("autoFormat")            // 没设置过时返回清单里的 default
context.settings.set("autoFormat", false)
context.settings.changes("autoFormat")                          // Flow,值变化时发射

val port = context.settings.forProject(project).get("serverPort")   // project 作用域必须经 forProject
context.settings.forProject(project).set("serverPort", 9090)
```

三个作用域的界面位置:

| scope | 用户在哪看到 | 存到哪 |
|---|---|---|
| `plugin` | 插件详情页的设置区 | 插件数据目录 |
| `editor` | 「编辑器设置」页的插件分组 | 插件数据目录 |
| `project` | 编辑器「项目配置」面板的「插件」分组(只显示**当前项目类型所属插件**的设置项);代码里经 `settings.forProject` 读写 | 项目目录内(`<项目>/.gostudio/plugins/<插件id>/settings.json`),随项目走 |

要点:`scope = "project"` 的键必须经 `settings.forProject(project)` 读写,直接 `settings.get` 会报错。改动即保存,重启后仍在。

## 设置页

想让详情页的「插件设置 >」跳到一个你自己画的界面(而不只是宿主渲染的开关列表)时用:

```jsonc
"settingsPages": [ { "id": "settings", "title": "Demo 设置", "view": "dashboard" } ]
```

`view` 必须是本插件 `views` 里已有的视图 id。

## 输出通道

**做什么**:在编辑器输出区拥有自己的输出,适合打印过程日志。

```kotlin
val out = context.output.channel("build")    // 通道名,随意
out.log("开始构建…")
out.error("编译失败:…")                      // 带错误标记,显示为错误色
```

每个通道在输出区按「插件名 / 通道名」区分显示,同时进入该插件的日志页(插件详情页 →「查看日志」)。长驻任务的输出更适合用 `tasks.start`,输出自动进入输出面板,不用你自己逐行写。

## 事件

**做什么**:在特定时机执行代码(项目打开、文件保存……)。

清单里声明 `activationEvents`(哪些事件发生时要先把插件激活),代码里订阅:

```jsonc
"activationEvents": ["project.opened", "file.saved"]
```

```kotlin
context.events.subscribe("file.saved") { event ->
    val file = event.data["file"]        // 涉及文件的事件带绝对路径
    context.logger.i("saved: $file")
}
```

七个事件与发布时机:

| 事件名 | 什么时候发 | data |
|---|---|---|
| `app.started` | App 启动完成 | — |
| `project.opened` | 编辑器打开项目 | — |
| `project.closed` | 编辑器关闭项目 | — |
| `file.saved` | 保存文件成功 | `file`(绝对路径) |
| `files.changed` | 外部改动了文件(约 400ms 防抖) | `files`(变更的绝对路径列表) |
| `editor.file.opened` | 文件标签页被打开 | `file`(绝对路径) |
| `editor.file.closed` | 文件标签页被关闭 | `file`(绝对路径) |

要点:

- 事件处理函数最多跑 30 秒,超时按出错处理(只提示、不停用插件)。
- 各插件之间并行派发,单个插件的失败不影响其他插件;但**同一插件内部仍是串行的**。

## 悬浮窗

**做什么**:把一个视图显示成系统悬浮窗(浮在 App 上方,可以拖动)。

```kotlin
val handle = context.ui.showFloating("dashboard")   // 参数是本插件登记过的视图 id
// handle.close() 关闭悬浮窗
```

要点:

- 没有悬浮窗权限时,宿主会跳系统设置引导授权;拿不到权限则返回一个已关闭的句柄。
- **悬浮窗不获取键盘焦点**:`FLAG_NOT_FOCUSABLE`,里面的输入框拿不到键盘。需要输入的场景请用弹层或整页。
- 悬浮窗内容区有最大高度,**内容超出时由插件自己加滚动**。
- 悬浮窗外的区域正常点按,不会把 App 挡死;关闭插件开关,悬浮窗立即消失。

## AI 助手(assistant)

**做什么**:把你的插件登记成宿主的 AI 助手——编辑器和设置里的 AI 入口都交给它。

清单:

```jsonc
"assistant": { "name": "我的助手", "open": "open", "explain": "explain", "fix": "fix", "settings": "settings" }
```

`name` 可省略(默认用插件名);可选的命令(`explain` / `fix` / `settings`)不提供就删掉字段。四个命令都要在 `commands` 里声明并在代码里实现。

宿主把这些入口交给「默认 AI 助手」:

| 入口 | 调用的命令 |
|---|---|
| 编辑器工具栏的 AI 按钮 | `open` |
| 选中文本弹条的「问 AI」 | `explain`(有默认助手且它声明了 `explain` 才出现) |
| 错误面板的「AI 修复」 | `fix`(有默认助手且它声明了 `fix` 才出现) |
| 设置里的「AI 助手」入口 | `settings`(有默认助手且它声明了 `settings` 才出现) |

要点:

- 命令处理函数用 `args.params["source"]` 区分来源:`toolbar` / `selection` / `diagnostics` / `settings`。
- 选中文本和诊断由插件自己读:`context.editor.snapshot()` 拿光标与选区,`context.editor.diagnostics(project)` 拿错误列表(见 [services.md](services.md) 的 editor 一节)。
- **可以同时装多个助手插件**,设置里的「默认 AI 助手」决定这些入口交给谁(装了两个及以上才出现这个选项)。
- 助手面板用 `editor.side` 容器 + `ui.openSide` 打开。

## 首页标签(homeTabs)

**做什么**:在首页底部加一个自己的标签页(每个插件最多 1 个)。

清单:

```jsonc
"homeTabs": [ { "id": "learn", "title": "学习", "icon": "School", "view": "learn-home" } ]
```

`view` 必须是本插件 `views` 里 `container` 为 `page` 的视图。首页底部标签变成「项目、插件标签(按登记顺序,最多显示 3 个)、设置」。要点:

- 标签内容直接渲染该视图:`scope.project` 是当前项目(可能为空),`scope.activity` 是主界面。
- 插件停用后标签消失;正停在该标签时回到「项目」。
- 标签里的子页面用 `ui.openPage` 推入。

## 首页卡片(homeCards)

**做什么**:在首页「项目」标签加快捷卡片(每个插件最多 3 个),点击执行你的命令。

清单:

```jsonc
"homeCards": [ { "id": "clone", "title": "克隆 Git 项目", "description": "从仓库地址导入", "icon": "CloudDownload", "command": "clone" } ]
```

卡片显示在首页「项目」标签现有两张卡片之后;点击执行 `command` 指向的本插件命令(`args.project` 是当前项目,可能为空)。

## 教程(tutorials)

**做什么**:插件在自己的包里带几篇 Markdown 教程,学习插件把它们和自带的课程一起显示在首页的「学习」页里。用户停用你的插件,你的教程也从学习页消失。需要清单 `"api": 3`。

清单(字段的限制见 [manifest.md](manifest.md) 的「tutorials」一节):

```jsonc
"tutorials": [
  {
    "id": "git-basics",
    "title": "Git 入门",
    "summary": "克隆仓库、提交改动、看历史和分支",
    "category": "Git",
    "lessons": [
      { "id": "clone", "title": "克隆一个仓库", "file": "tutorials/git-basics/01-clone.md" }
    ]
  }
]
```

课程文件放在 `plugin-assets/tutorials/…`(打包后是插件包的 `assets/tutorials/…`),写法是 Markdown 的一个子集:

| 写法 | 在学习页里 |
|---|---|
| `# 标题`、`## 小节`、`### 小节` | 每个标题开一节;一节就是学习页里的一步,标题是这一步的标题。只有标题没有内容的小节会被丢掉 |
| 一段文字 | 正文;支持 `**粗体**` 和 `` `行内代码` `` |
| `- 一项` | 列表,每项一行 |
| ```` ```go ```` … ```` ``` ```` | 代码块(只读、可横向滚动) |
| `> 提示:…` | 提示框:以「提示」「小技巧」「建议」开头是提示样式,以「注意」「警告」「小心」开头是警告样式,其余是普通说明 |
| 表格、链接、图片 | 不支持,按普通文字显示 |

几个约定:

- 学习进度按「插件 id / 教程 id / 课程 id」记录,这些 id 定下来后别改,否则用户已学过的记录会对不上。
- 读不到的课程文件、空文件会被跳过;一个教程一课都剩不下就不显示。
- 学习页上,教程按 `category` 分组,`category` 不写就用你的插件名。

其他插件也能读到全部教程:`context.tutorials.all`(见 [services.md](services.md))。
