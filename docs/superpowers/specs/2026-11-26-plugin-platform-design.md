# GoStudio 插件平台设计(重做)

日期:2026-11-26
状态:用户已确认(三个决定:接受安装包增大;「App 界面」这次就做成插件;整体按本方案做)
替代:分支 `feature/plugin-system` 上的《Kotlin 插件系统设计》(2026-09-25),该分支不合并、仅作参考

配套文档:
- 交互流程与界面决定:`docs/superpowers/specs/2026-11-26-plugin-platform-ux.md`
- 界面设计稿:`docs/design/plugins/*.html`
- 实施计划:`docs/superpowers/plans/2026-11-26-plugin-platform.md`

## 1. 目标与非目标

**目标**
1. 第三方开发者用 Kotlin 编写插件 → 发布到 GitHub 插件市场(gostudio-plugins 仓库,PR 审核)→ 用户在 App 内下载 → 直接使用(不用重启)。
2. App 改成「底座 + 插件」:底座只提供**插槽**(插件可接入的固定位置)和**服务**(插件可调用的能力);各种功能——包括现在内置的——都按同一套插槽接入。
3. 以后新增功能(支持 React 写网站、新的「App 界面」类项目……)不需要改 App 本体代码;新增一类插槽只是在底座加一处,已有插件不受影响。
4. 「App 界面」项目类型做成真正的代码插件(随 App 内置分发,也可经市场更新)。
5. 调试版和正式版行为一致:正式版的代码混淆不影响插件。

**非目标(本期不做,但结构上留口)**
- 进程级隔离 / 权限弹窗:插件在 App 进程内运行,拥有 App 的全部权限;靠「市场审核 + 详情页固定声明」建立信任。
- 插件签名与作者身份验证(包格式预留)。
- 主题、AI 工具、调试器适配器等更多插槽类型(机制通用,以后按需新增)。
- 迁移 Git 面板、AI 助手等核心编辑器面板为插件。

## 2. 概念模型

| 词 | 含义 |
|---|---|
| 底座(host) | App 本体:实现服务、在各界面提供插槽 |
| 插件(plugin) | 一个目录:`manifest.json`(声明贡献)+ `code.jar`(Kotlin 编译出的 dex)+ 可选的文件 |
| 插槽(extension area) | 底座里允许插件接入的固定位置,例如「编辑器更多菜单」「新建项目模板列表」 |
| 服务(service) | 底座暴露给插件调用的能力,例如「跑一个后台进程」「弹一个确认框」 |
| 声明式贡献 | 写在 `manifest.json` 里的贡献(菜单项、模板、语言、工具链……)。底座**不运行插件代码**就能登记和展示 |
| 代码注册 | 插件被激活后在 `onLoad` 里用 `PluginContext` 登记的实现(命令做什么、界面画什么) |
| 激活(activate) | 底座加载 `code.jar`、实例化入口类、调用 `onLoad`。**懒加载**:第一次用到插件的某个贡献时才激活 |
| 内置贡献(owner = `builtin`) | 底座自己通过同一套注册表登记的功能(Go 语言、内置模板、内置命令) |

设计要点:
1. **声明在前,代码在后**:凡是用户没点之前就要看得见的东西(菜单项、模板卡片、页签、语言、工具链卡片、设置项),一律写在清单里;点了之后才需要插件代码。
2. **注册表是唯一事实来源**:每个界面只从对应注册表取数据,不各自扫描、不写死。
3. **注册表可观察**:全部是 `StateFlow`,插件启停后界面立即变化,不需要重启。
4. **内置功能走同一套注册表**:Go 语言、Go 工具链、5 个可见内置项目模板(代码里另有 3 个隐藏模板,供 `projectKinds.template` 引用)、「更多」菜单里的内置命令,都以 `builtin` 身份登记;界面代码里不再有针对它们的特判。

## 3. 插件包与清单

### 3.1 包格式

```
<id>/                         目录名必须等于 manifest.id
├── manifest.json             必需
├── code.jar                  代码插件必需:zip,内含 classes.dex、classes2.dex…(支持多 dex)
├── assets/                   可选:插件自带的只读文件(模板、语法文件、壳 APK…)
├── skills/  tools/           可选:沿用数据包插件的 AI 技能与工具声明
└── config.json               可选:沿用(数据包工具弹窗的配置,由宿主代存)
```

- 代码插件 = 清单里有 `entry`。没有 `entry` 的就是老的数据包插件,行为完全不变。
- 插件的持久数据不放在安装目录(升级会被整个覆盖),放在独立的数据目录:`<filesDir>/home/gostudio/plugin-data/<id>/`,卸载时一并删除。
- 内置代码插件以 zip 形式随 APK 发布:`assets/plugins-code/<id>.zip`,首次启动释放到插件目录并自动启用。

### 3.2 目录约定(宿主侧)

| 路径 | 内容 |
|---|---|
| `<filesDir>/home/gostudio/plugins/<id>/` | 插件安装目录 |
| `<filesDir>/home/gostudio/plugins/enabled.json` | 启用状态(沿用现有格式) |
| `<filesDir>/home/gostudio/plugins/state.json` | 每个插件的来源与出错记录(见 §6.5) |
| `<filesDir>/home/gostudio/plugin-data/<id>/` | 插件持久数据:`storage.json`、`settings.json`、其余由插件自由使用 |
| `<cacheDir>/plugins/<id>-<n>/` | DexClassLoader 的优化输出目录,可随时清空 |

### 3.3 manifest.json(v2)

未列出的键一律忽略(向前兼容)。标「代码」的字段只有代码插件才允许出现。

```jsonc
{
  "id": "com.example.demo",            // 必填。点分小写(每段可用小写字母/数字/下划线/连字符),不能叫 builtin,与目录名一致
  "name": "示例插件",                   // 必填
  "version": "1.0.0",                  // 必填。语义化版本
  "description": "一句话描述",
  "author": "作者",
  "category": "plugin",                // builtin = 随 App 发布;是否按内置对待由安装来源决定,此值只用于展示
  "min_app_version": 0,                // 可选,沿用:要求的最小宿主 versionCode

  "api": 1,                            // 代码必填。需要的插件接口等级,见 §10.1
  "entry": "com.example.demo.Plugin",  // 代码必填。实现 GostudioPlugin 的类全名
  "loadAtStartup": false,              // 代码可选。true = App 启动就激活
  "activationEvents": ["project.opened"],  // 代码可选。这些事件第一次发生时激活
  "permissions": ["processes", "files", "ui"],  // 可选,仅用于详情页展示,取值见 §3.4

  "commands": [
    { "id": "build", "title": "构建", "icon": "Build" }
  ],
  "menus": [
    { "location": "editor.more", "command": "build", "when": { "projectKind": "demo" } }
  ],
  "views": [
    { "id": "dashboard", "title": "看板", "icon": "Dashboard", "container": "page" }
  ],
  "tools": [
    {
      "id": "word-count", "name": "字数统计", "icon": "TextFields", "description": "统计字符数",
      "fields": [
        { "id": "countSpaces", "title": "统计空格", "type": "boolean", "default": false }
      ],
      "timeoutMs": 30000
    }
  ],
  "projectTemplates": [
    {
      "id": "demo-site", "title": "Demo 站点", "icon": "Link", "description": "一句话描述",
      "directory": "assets/site-template",
      "fields": [
        { "id": "framework", "title": "框架", "type": "select", "default": "react",
          "options": [ { "value": "react", "label": "React" }, { "value": "vue", "label": "Vue" } ] },
        { "id": "appName", "title": "应用名称", "type": "text", "required": true, "pattern": "^[a-z][a-z0-9_]*$" }
      ],
      "config": { "demo.framework": "{{framework}}" },
      "afterCreate": ["npm install"]
    }
  ],
  "projectKinds": [
    {
      "id": "demo-site", "title": "Demo 站点", "template": "demo-site", "icon": "Link",
      "markers": ["demo.config.json"],
      "actions": { "run": "run", "build": "build", "preview": "preview", "pack": "pack", "design": "design" }
    }
  ],
  "languages": [
    {
      "id": "demo", "name": "Demo", "extensions": [".demo", ".demox"], "fileNames": ["Demofile"],
      "grammar": "assets/demo.tmLanguage.json",
      "configuration": "assets/demo-language-configuration.json",
      "lineComment": "//", "blockComment": ["/*", "*/"],
      "lsp": {
        "command": ["demo-language-server", "--stdio"],
        "extensions": [".demo"],
        "requiresToolchain": "node",
        "initializationOptions": { "provideFormatter": true }
      }
    }
  ],
  "toolchains": [
    {
      "id": "node", "name": "Node.js", "category": "development", "description": "JavaScript 运行环境",
      "version": "22", "path": ["/usr/local/node/bin"], "env": { "NODE_PATH": "/usr/local/node/lib/node_modules" },
      "requires": [],
      "detect": { "file": "/usr/local/node/bin/node" },
      "install": {
        "type": "archive", "url": "https://example/node.tar.gz", "mirrors": ["https://mirror/node.tar.gz"],
        "sha256": "…", "stripComponents": 1, "target": "/usr/local/node"
      },
      "uninstall": { "type": "delete", "target": "/usr/local/node" }
    }
  ],
  "configuration": [
    { "key": "autoFormat", "title": "自动格式化", "description": "保存时格式化", "type": "boolean", "default": true, "scope": "plugin" }
  ],
  "settingsPages": [
    { "id": "settings", "title": "Demo 设置", "view": "dashboard" }
  ]
}
```

### 3.4 字段细则

**permissions**(仅展示):`processes` 执行命令、`network` 访问网络、`files` 读写文件、`clipboard` 剪贴板、`ui` 显示界面、`floatingWindow` 悬浮窗、`installApk` 安装应用。未声明时详情页按「拥有全部权限」的固定文案展示。

**commands**:`id` 在插件内唯一;全局唯一键为 `<插件id>/<命令id>`(下文记作「命令全名」)。`icon` 是 Material 图标名,由宿主按「宿主图标集」解析(取值见 `docs/plugins/icons.md`),解析不到用默认图标。

**图标(重要)**:图标库 `androidx.compose.material.icons` **不在正式版保留清单里**。插件代码不得直接引用它(调试版能跑、正式版会崩)。插件界面里要图标:`ui.icon("Add")` 取 `ImageVector`;宿主图标集里没有的,用 `ImageVector.Builder` 把图标写成代码。打包插件时会检查这一点,违反则打包失败并提示改法。

**menus**:`command` 指向本插件 `commands` 里的 `id`。`location` 取值:

| location | 出现在哪 | `when` 可用条件 |
|---|---|---|
| `editor.more` | 编辑器「更多」菜单 | projectKind、fileExtensions、fileNames |
| `editor.toolbar` | 编辑器顶部工具栏(图标按钮) | 同上 |
| `fileTree.context` | 文件树长按菜单(`file` = 被长按的文件) | 同上 |
| `project.actions` | 编辑器「更多」菜单最前面的项目动作区(和项目类型的动作放在一起) | projectKind |
| `tools.page` | 「工具」页的卡片 | 无 |
| `settings.main` | 「设置」页的卡片 | 无 |

`when` 对象里的条件全部满足才显示;省略 `when` 表示总是显示。`projectKind` 与当前项目类型的 `id` 比较;`fileExtensions` 与当前文件扩展名(含点,小写)比较;`fileNames` 与文件名比较。没有项目时,带 projectKind 条件的项不显示;没有文件时,带文件条件的项不显示。

**views**:`container` 取值与摆放:

| container | 摆放方式 | 数量限制 |
|---|---|---|
| `sheet` | 底部弹层 | 不限 |
| `page` | 主界面内的整页(从右侧推入,带返回;切换深色模式 / 旋转屏幕时保留,不关闭) | 不限 |
| `screen` | 全屏独立界面(独占一个窗口,`UiScope.activity` 非空;顶栏按清单 `title` 是否为空决定) | 不限 |
| `editor.panel` | 编辑器左侧抽屉的新页签 | 每个插件最多 2 个 |
| `editor.output` | 编辑器输出区的新页签 | 每个插件最多 2 个 |

超出的 `editor.panel` / `editor.output` 视图按 `page` 处理。同一个 `view.id` 也可不声明在清单里、只在代码里注册,供本插件自己用 `ui.openPage` 等打开。

**`sheet` / `page` / `screen` 不会自动出现在任何界面上**(自动陈列的只有 `editor.panel` 与 `editor.output` 两种页签):要靠插件自己的代码打开——命令里调 `ui.openSheet` / `ui.openPage` / `ui.openScreen`、把视图挂到 `settingsPages`、或用 `ui.showFloating` 显示成悬浮窗。

**tools**:`fields` 的取值经工具弹窗传给处理函数的 `options`(键 = 字段 id,值为字符串;开关转 `"true"`/`"false"`)。`timeoutMs` 默认 60000。`showIn`(等级 4,见 §19)决定入口放在编辑工具栏、「更多」菜单还是两处都有,省略时只在「更多」菜单。

**表单字段**(`tools[].fields` 与 `projectTemplates[].fields` 同一结构):
- `type`:`text` | `select` | `boolean`
- `text`:有 `pattern` 时输入不匹配则不能提交;`required` 为 true 且为空时不能提交
- `select`:`options` 必填,取 `value`;界面按 `label` 显示

**projectTemplates**:`directory` 是插件目录下的相对路径,创建项目时整目录拷贝到新项目根;文件名和文本文件内容里的占位符会被替换。内置模板由宿主代码直接提供生成函数,不走目录。占位符:`{{projectName}}`(项目名)、`{{<字段id>}}`(用户填的值)。
- `config`(可选):创建项目时写进项目配置的键值。键是点路径(如 `app.app_name`),值支持占位符;**任意点路径都会写进项目配置**(`app.*` 对应配置里的 `app` 段,其他前缀写到独立的段;`app.app_name` / `app.package_name` 留空时回退项目名 / `com.gs.<项目名>`),之后保存 IDE 配置不会丢掉插件写进去的键。
- `app` 段这类插件专属配置没有编辑界面;需要让用户改的,做成 `scope = project` 的设置项。

**afterCreate**:项目创建后在项目根目录依次执行的 guest(容器内)shell 命令,环境包含已安装的全部工具链;每条命令最多 10 分钟,超时按失败处理。创建与执行期间主界面右下角显示「正在创建 <项目名>」浮标。失败分两种:**模板文件生成失败** → 删除半成品目录、不写项目配置、不进入项目,提示失败原因;**afterCreate 命令失败或超时** → 项目保留、项目配置照常写入、照常进入项目,只提示「初始化命令执行失败: <那条命令>」。

**projectKinds**:项目的类型判定顺序——① 项目配置里的 `template` 等于某个类型的 `template`;② 项目根同时存在某类型的全部 `markers`;③ 都不命中则为内置类型 `go`。`actions` 的键只能是 `run` / `build` / `preview` / `pack` / `design`,值是本插件 `commands` 里的 `id`;未声明的动作不出现。

项目不一定有 `go.mod`:目录下有 `go.mod` 或有 `.gostudio/.gostudio-project.json` 之一即为 GoStudio 项目(纯前端等项目类型没有 `go.mod`)。导入与克隆流程仍要求有 `go.mod`。

**languages**:`grammar` / `configuration` 是插件目录下的相对路径。`lsp.command` 是 argv 数组,在容器内执行、走标准输入输出;环境包含全部已安装工具链。`extensions` 是这个语言服务要接管的扩展名(默认取外层的 `extensions`);**写了多个扩展名时每个扩展名各自一条语言服务连接,不共享**。`requiresToolchain` 声明依赖的工具链,未安装时该语言服务不启动。

**toolchains**:
- `category`:`core`(核心组件)| `languageServer`(语言服务器)| `development`(开发工具),决定它在工具页的哪个分组。
- `id` 是全局的:不同插件声明同一个 `id` 表示同一套工具链(例如两个插件都需要 `node`);配方不一致时以先登记的为准并记日志。
- `detect` 二选一(写了 `detect` 就必须恰好给一个,同时写或都不写在安装时拒绝):`{ "file": "<容器内绝对路径>" }`(文件存在即视为已安装,版本取 `version`;没写 `version` 则视为已安装、版本未知;路径换算规则同 `target`)或 `{ "command": ["node", "--version"], "outputPattern": "v([0-9.]+)" }`(在容器内执行,最多 10 秒;第一个捕获组作为已安装版本,没有捕获组时取整个匹配)。
- `install` 三种配方:
  - `archive`:`url` + 可选 `mirrors`(逐个尝试)+ `sha256`;或 `asset`(插件目录下的相对路径,取自带文件)。`stripComponents` 去掉几层目录,解到 `target`(相对 rootfs)。
  - `apk`:`packages` 数组,经容器内包管理器安装(沿用现有镜像测速与重试)。
  - `script`:`command`,在容器内执行的 shell 命令(环境含全部已安装工具链)。
- `uninstall` 三种:`delete`(删 `target` 目录)| `apk`(`packages`)| `script`(`command`)。未声明则只能安装不能卸载。
- `target` 是**容器内**的绝对路径:以 `/home/gostudio/` 开头的对应宿主的 gostudio 目录,以 `/home/` 开头的对应宿主的 home 目录,其余对应容器根文件系统内的路径(不带前导 `/` 的按根文件系统内的相对路径理解)。路径先规范化;解析后不得等于或包含这三个根目录本身。
- `path` 追加到容器内 PATH;`env` 合并进所有命令的环境;`requires` 声明前置工具链,安装前自动先装。

**configuration**:`scope` 为 `plugin`(插件级,详情页设置区) | `editor`(出现在「编辑器设置」页的插件分组) | `project`(按项目保存,经 `settings.forProject` 读写)。`type`:`boolean` | `string` | `number` | `select`。

**settingsPages**:`view` 指向本插件的一个 `views[].id`,在详情页显示「插件设置 >」入口。

### 3.5 安装期校验(代码插件)

任一不满足则拒绝安装并给出明确原因:
1. `api`、`entry` 必填;`code.jar` 存在且至少含一个 `classes*.dex`。
2. `api` 是正整数,且不大于宿主的 `PluginApi.LEVEL`(否则「需要更新 App」)。
3. `id` 与目录名一致、符合格式(点分小写,每段可用小写字母/数字/下划线/连字符)且不叫 `builtin`;`version` 为语义化版本(沿用现有规则)。
4. 同一类贡献内部的 `id` 不得重复(commands / views / tools / projectTemplates / projectKinds / languages / toolchains / settingsPages 各自查重,设置项按 `key` 查重)。
5. `menus[].command` 必须能在本插件 `commands` 里找到;`projectKinds[].actions.*` 同理;`settingsPages[].view` 必须能在 `views` 里找到;`projectKinds[].template` 若非空,必须能在全部已登记模板里找到。
6. `timeoutMs` 必须大于 0;表单字段的 `pattern` 必须是合法正则、`type` 必须是 `text` / `select` / `boolean`。
7. 取值无法识别时拒绝安装并指出位置:未知的视图 `container`、菜单 `location`、设置 `scope` / `type`、工具链 `category` 等枚举;`projectKinds[].actions` 里五个动作之外的键;`toolchains[].detect` 不是 `file`、`command` 二选一;`delete` 配方缺少 `target`;`toolchains[].env` 的值不是字符串;`apk` 配方的包名不合法。

## 4. 公开接口(plugin-api,等级 1)

模块 `modules/plugin-api`,包 `com.jmwl.gostudio.pluginapi`。**公开类名一律 PascalCase**。本节的签名一经发布只增不改。`ImageVector` 来自 `androidx.compose.ui.graphics.vector`(模块对 `androidx.compose.ui:ui` 与 `androidx.compose.ui:ui-graphics` 是 `compileOnly` 依赖,版本走 compose BOM)。

```kotlin
object PluginApi {
    const val LEVEL: Int = 1
}

interface GostudioPlugin {
    suspend fun onLoad(context: PluginContext)
    suspend fun onUnload() {}
}

interface PluginContext {
    val plugin: PluginSelf
    val host: HostInfo
    val scope: CoroutineScope
    val commands: Commands
    val views: Views
    val tools: Tools
    val events: Events
    val processes: Processes
    val tasks: Tasks
    val terminals: Terminals
    val workspace: Workspace
    val toolchains: Toolchains
    val ui: Ui
    val storage: Storage
    val settings: Settings
    val output: Output
    val logger: PluginLogger
    val clipboard: Clipboard
}

data class PluginSelf(val id: String, val version: String, val dir: File, val assetsDir: File, val dataDir: File)
data class HostInfo(val appVersionName: String, val appVersionCode: Int, val apiLevel: Int)

interface Commands {
    fun register(id: String, handler: suspend (CommandArgs) -> Unit)
}
data class CommandArgs(val project: ProjectHandle?, val file: String?, val params: Map<String, String>)

interface Views {
    fun register(id: String, content: @Composable (UiScope) -> Unit)
}
interface UiScope {
    val plugin: PluginSelf
    val project: ProjectHandle?
    val input: Any?
    val activity: Activity?
    fun setTitle(title: String)
    fun close(result: Any? = null)
}

interface Tools {
    fun register(id: String, handler: suspend (input: String, options: Map<String, String>) -> String)
}

interface Events {
    fun subscribe(name: String, handler: suspend (PluginEvent) -> Unit)
}
data class PluginEvent(val name: String, val project: ProjectHandle?, val data: Map<String, Any?>)
object PluginEvents {
    const val APP_STARTED = "app.started"
    const val PROJECT_OPENED = "project.opened"
    const val PROJECT_CLOSED = "project.closed"
    const val FILE_SAVED = "file.saved"
    const val FILES_CHANGED = "files.changed"
    const val EDITOR_FILE_OPENED = "editor.file.opened"
    const val EDITOR_FILE_CLOSED = "editor.file.closed"
}

interface Processes {
    suspend fun run(spec: ProcessSpec): ProcessResult
    suspend fun start(spec: ProcessSpec): ProcessHandle
    fun guestPath(hostPath: String): String?
}
data class ProcessSpec(
    val command: String,
    val workingDir: String? = null,
    val env: Map<String, String> = emptyMap(),
    val stdin: Boolean = false,
    val timeoutMillis: Long = 0L
)
data class ProcessResult(val exitCode: Int, val stdout: String, val stderr: String, val timedOut: Boolean)
interface ProcessHandle {
    val stdin: OutputStream?
    val stdout: ReceiveChannel<String>
    val stderr: ReceiveChannel<String>
    val exitCode: StateFlow<Int?>
    suspend fun awaitExit(): Int
    fun stop()
}

interface Tasks {
    suspend fun start(spec: TaskSpec): TaskHandle
}
data class TaskSpec(val title: String, val project: ProjectHandle?, val stop: suspend () -> Unit)
interface TaskHandle : OutputSink {
    fun finish(success: Boolean)
}

interface Terminals {
    fun open(title: String, sessions: List<TerminalSpec>)
}
data class TerminalSpec(val command: String, val workingDir: String? = null, val env: Map<String, String> = emptyMap(), val title: String? = null)

data class ProjectHandle(val root: File, val name: String, val kind: String?)
data class ProjectEntry(val name: String, val relativePath: String, val isDirectory: Boolean)
interface ProjectConfig {
    operator fun get(key: String): Any?
    fun set(key: String, value: Any?)
    fun save(): Boolean
}

interface Workspace {
    val currentProject: ProjectHandle?
    fun readFile(project: ProjectHandle, relativePath: String): String?
    fun writeFile(project: ProjectHandle, relativePath: String, content: String): Boolean
    fun list(project: ProjectHandle, relativeDir: String = ""): List<ProjectEntry>
    fun projectFile(project: ProjectHandle, name: String): File
    fun config(project: ProjectHandle): ProjectConfig
}

interface Toolchains {
    val states: StateFlow<List<ToolchainState>>
    suspend fun ensureInstalled(id: String): Boolean
}
data class ToolchainState(val id: String, val name: String, val installedVersion: String?, val status: ToolchainStatus)
enum class ToolchainStatus { NOT_INSTALLED, INSTALLED, INSTALLING, FAILED }

interface OutputSink {
    fun log(line: String)
    fun error(line: String)
}
interface Output {
    fun channel(name: String): OutputSink
}

interface Storage {
    operator fun get(key: String): String?
    fun set(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}

interface Settings {
    operator fun get(key: String): Any?
    fun set(key: String, value: Any?)
    fun forProject(project: ProjectHandle): Settings
    fun changes(key: String): Flow<Any?>
}

interface PluginLogger {
    fun i(message: String)
    fun w(message: String)
    fun e(message: String, error: Throwable? = null)
}

interface Clipboard {
    fun read(): String?
    fun write(text: String)
}

interface Ui {
    fun toast(message: String)
    suspend fun confirm(title: String, message: String, confirmText: String = "确定", cancelText: String? = "取消"): Boolean
    suspend fun prompt(title: String, message: String = "", initial: String = ""): String?
    suspend fun choose(title: String, options: List<Choice>): Choice?
    suspend fun <T> withProgress(title: String, block: suspend (Progress) -> T): T
    suspend fun openSheet(viewId: String, title: String? = null, input: Any? = null): Any?
    suspend fun openPage(viewId: String, input: Any? = null): Any?
    suspend fun openScreen(viewId: String, input: Any? = null): Any?
    suspend fun openWeb(url: String, title: String? = null)
    fun openFile(file: String, symbol: String? = null)
    fun showFloating(viewId: String, input: Any? = null): FloatingHandle
    fun saveToDownloads(file: File): Boolean
    suspend fun installApk(file: File): Boolean
    fun share(file: File, mimeType: String)
    fun icon(name: String): ImageVector?

    data class Choice(val id: String, val label: String)
    fun interface Progress {
        fun update(message: String, percent: Int?)
    }
}
interface FloatingHandle {
    fun close()
}
```

### 4.1 各服务语义

| 服务 | 语义 |
|---|---|
| `scope` | 插件专属协程作用域:单线程串行(同一插件的回调不会并发),停用时取消。**禁止插件自建线程和常驻静态状态。** |
| `commands.register` | 登记清单里声明的命令的实现。同一个 `id` 后登记的覆盖先登记的。登记了清单里没有的命令 id 视为插件错误(onLoad 失败)。 |
| `views.register` | 登记视图内容。清单里声明的视图 id 必须在这里登记实现;清单里没有的视图 id 也允许登记(只供本插件自己用 `ui.openPage` 等打开)。 |
| `tools.register` | 同命令:必须是清单里声明的工具 id。处理函数超时抛异常,由宿主显示为失败。 |
| `events.subscribe` | 订阅事件。清单的 `activationEvents` 里声明过的事件,第一次发生时宿主会先激活插件再派发。 |
| `processes.run` | 一次性命令:等结束,返回完整输出。执行期间持续收集两路输出(输出很多也不会卡住)。`timeoutMillis` > 0 时超时即终止并 `timedOut = true`,输出是超时前已收到的部分。`workingDir` 是宿主上的绝对路径(例如 `project.root.absolutePath`);也接受以 `/home/` 开头的容器内路径。 |
| `processes.start` | 长驻命令:按行读取标准输出/标准错误两个独立通道;`stdin = true` 时可写。`stop()` 只终止这一个进程及其子进程,**不影响任何别的进程**。每路通道的缓冲是有限的(256 行):插件不及时读取时,输出线程会等待,进程写满管道后也随之暂停——这是有意的背压,防止内存无限增长。只关心退出结果的场景用 `run()`;长驻进程要持续读取两路输出,或者改用 `tasks.start`(输出自动进入输出面板)。`stop()` 的做法:每个会话启动时带一个唯一的环境变量 `GOSTUDIO_SESSION_ID`(proot 和它启动的全部进程都有);停止时先对所有带这个标记的进程发终止信号(proot 收到后会带走它启动的全部进程),500 毫秒后仍存活再强杀,最后再按标记强制结束可能残留的本会话进程。宿主自己的构建与安装命令、插件进程、插件语言服务进程都用这一套办法停止;gopls 沿用现有做法(关闭输入流,让它自行退出)。全仓不再有按进程名杀进程的做法。
- 进程启动途中调用方被取消:进程一旦起来就必须有人负责停掉,不能留下无人持有的进程。
- 超时只对「等进程退出」计时:进程按时退出后,剩余输出会继续读完再返回(`timedOut = false`,输出完整);只有进程一直不退出才会 `timedOut = true`,此时输出是终止前已收到的部分。 |
| `processes.guestPath` | 把宿主上的文件路径换算成容器内的路径(供插件把它拼进命令文本);不在容器可见范围内的路径返回 null。 |
| 进程的公共行为 | 宿主启动任何容器进程之前都先刷新容器内的 DNS 配置(沿用现有 `sandbox_dns`);环境变量 = 全部已安装工具链的环境 + 调用方给的 `env`(后者覆盖同名键)。 |
| `tasks.start` | 在编辑器里登记一个「任务」:运行按钮变成停止、输出进入输出面板;用户点停止时宿主先调用 `stop`,10 秒后仍未 `finish` 则强制结束。插件停用时宿主对它的全部任务执行同样的流程。`stop` 回调在该插件自己的作用域上执行,与插件的其他回调串行(记下的是 `Tasks.start` 被调用时的调度器,不依赖那次调用所在的协程是否还在运行);插件的作用域已经取消时直接强制结束。 |
| `terminals.open` | 打开终端界面,每个 `TerminalSpec` 一个页签并立即执行命令。 |
| `workspace` | 当前打开的项目;文件读写限制在项目根内(规范化路径后必须仍在根下,拒绝 `..` 逃逸)。`projectFile` 返回 `<项目>/.gostudio/plugins/<插件id>/<name>`,插件专属、可读写。`config` 以点路径读写项目配置树(如 `app.app_name`),`save()` 落盘;值读成普通类型(布尔 / `Long` / `Double` / 字符串 / `List` / `Map`),数组与对象不暴露 JSON 库类型。 |
| `toolchains` | `states` 是全部已登记工具链的状态(`installedVersion` 是实际探测到的版本;已安装但探测不到版本时是空字符串)。`ensureInstalled`:未安装则显示宿主的安装进度界面并等待完成;返回是否已安装。安装过程在后台线程执行;弹窗只是观察进度(可以收起,收起后安装继续),弹窗所在的界面被销毁时安装照常完成并返回真实结果。 |
| `ui.toast/confirm/prompt/choose/withProgress` | 宿主代为显示的提示、确认框、输入框、选择列表(底部弹层)、带进度的等待。插件自己的界面里不应自造居中弹窗。`withProgress` 传入的代码块在调用它的插件协程里执行(不在主线程),弹窗只是观察进度;弹窗所在的界面被销毁(例如切换深色模式)时代码块照常跑完并返回结果。`confirm` / `prompt` / `choose` 在界面被销毁时按「无法显示」返回 false / null。等待期间代码块里可以再调用别的界面服务。 |
| `ui.icon` | 按名字取宿主图标集里的图标(`ImageVector`);名字不在图标集里返回 null。 |
| `ui.openSheet/openPage/openScreen` | 打开本插件登记的视图;`openScreen` 时 `UiScope.activity` 非空。返回值 = 视图 `close(result)` 传入的值。用哪个容器由调用的方法决定(清单里的 `container` 只决定视图作为扩展区域出现在哪);弹层和悬浮窗由宿主限制最大高度,内容超出时由插件自己加滚动(`LazyColumn` 或 `verticalScroll`);`UiScope.setTitle` / `close` 可以从任意线程调用,`setTitle` 只改全屏顶栏标题文字,不会让打开时因空标题而隐藏的顶栏重新出现。`page` 视图在界面重建(切换深色模式、旋转屏幕)后保留。 |
| `ui.openWeb` | 用宿主内置的网页预览界面打开网址(主要用于本地开发服务器)。 |
| `ui.openFile` | 在编辑器里打开文件;`symbol` 非空时跳到该名字的函数/声明处。 |
| `ui.showFloating` | 把本插件登记的视图显示成系统悬浮窗;没有悬浮窗权限时由宿主引导授权,拿不到权限则返回已关闭的句柄。 |
| `ui.saveToDownloads / installApk / share` | 导出到「下载」、安装 APK、系统分享。`installApk` 与 `share` 会先把文件复制到宿主可对外共享的目录再交给系统,原文件不动。 |
| `storage` | 插件私有键值存储,内存缓存、原子落盘到 `plugin-data/<id>/storage.json`。 |
| `settings` | 声明式设置的取值(未设置时返回清单里的 `default`);读写带内存缓存;`changes` 在取值变化时发射,通知对所有拿到 `Settings` 的地方都生效(含经 `forProject` 得到的视图);`scope = project` 的键必须经 `forProject` 读写。插件卸载时它的设置内存缓存一并丢弃,重新安装同一个插件后读到的是清单默认值(旧设置随数据目录一起删除)。 |
| `output.channel` | 命名输出通道。每个通道在编辑器输出区按「插件名 / 通道名」区分显示,并进入该插件的日志页。用 `error` 写入的行带错误标记(显示为错误色)。 |
| `logger` | 写入宿主日志文件与该插件的日志页,标签 `plugin/<id>`。 |
| `clipboard` | 剪贴板读写。 |

### 4.2 线程规则

1. `onLoad` / `onUnload` / 命令处理 / 工具处理 / 事件处理都在 `scope` 里执行(后台单线程),可以挂起,不得阻塞等待。`onLoad` 最多 30 秒,事件处理最多 30 秒,工具处理最多 `timeoutMs`,`onUnload` 最多 5 秒;超时按出错处理。
2. 视图内容(`@Composable`)在主线程执行。例外:插件视图内可以使用宿主提供的、**随视图销毁自动取消的 IO 作用域**做文件读写等耗时操作;作用域由宿主持有、视图销毁即取消,不算「自建线程 / 常驻静态状态」。
3. 除 `storage`、`settings`、`output`、`logger`、`toast` 这几个明确设计为可从任意线程调用的同步接口外,其余一律是挂起函数或返回不可变数据。

## 5. 宿主内部:运行时模块(plugin-runtime)

模块 `modules/plugin-runtime`,包 `com.jmwl.gostudio.pluginruntime`。内部代码沿用仓库的全小写下划线命名。它只依赖 plugin-api,不依赖 App 的任何代码;需要 App 能力的地方通过下面两个接口由 App 注入。

```kotlin
data class plugin_dirs(val plugins_dir: File, val data_dir: File, val cache_dir: File)

interface plugin_context_factory {
    fun create(loaded: loaded_plugin, scope: CoroutineScope): PluginContext
}

interface plugin_events_sink {
    fun on_user_error(plugin_id: String, plugin_name: String, message: String)
    fun on_broken(plugin_id: String, plugin_name: String, reason: String)
}

class plugin_runtime(
    dirs: plugin_dirs,
    factory: plugin_context_factory,
    sink: plugin_events_sink,
    scope: CoroutineScope,
    code_loader: plugin_code_loader = dex_plugin_code_loader(),
) {
    val registry: extension_registry
    val states: StateFlow<List<plugin_state>>

    fun sync(sources: List<plugin_source>)
    suspend fun activate(plugin_id: String): loaded_plugin
    suspend fun invoke(owner: String, id: String, args: CommandArgs): Result<Unit>
    suspend fun invoke_tool(owner: String, id: String, input: String, options: Map<String, String>): Result<String>
    suspend fun resolve_view(owner: String, id: String): (@Composable (UiScope) -> Unit)?
    suspend fun dispatch(event: PluginEvent)
    suspend fun unload(plugin_id: String)
    fun on_uncaught(error: Throwable): String?
    fun is_loaded(plugin_id: String): Boolean
    fun clear_broken(plugin_id: String)

    fun register_command_impl(owner: String, id: String, handler: suspend (CommandArgs) -> Unit)
    fun register_view_impl(owner: String, id: String, content: @Composable (UiScope) -> Unit)
    fun register_tool_impl(owner: String, id: String, handler: suspend (String, Map<String, String>) -> String)
    fun register_event_subscription(owner: String, name: String, handler: suspend (PluginEvent) -> Unit)
}

data class plugin_source(val id: String, val name: String, val version: String, val dir: File, val manifest: String)
data class loaded_plugin(val id: String, val name: String, val version: String, val dir: File, val class_loader: ClassLoader)
enum class plugin_status { DISABLED, READY, ACTIVE, BROKEN, INCOMPATIBLE }
data class plugin_state(
    val id: String, val name: String, val version: String,
    val status: plugin_status, val error: String?, val error_at: Long?
)
```

| 成员 | 语义 |
|---|---|
| `sync(sources)` | 传入「当前已启用且安装校验通过」的全部代码插件。运行时解析清单,登记声明式贡献;不在列表里的插件立即撤下全部贡献并卸载。某个插件的清单或版本变了:`sync` 返回前贡献就已经是新清单的,旧实例的卸载在后台完成。已处于 `BROKEN` 的插件在宿主调用 `clear_broken` 之前不会被重新登记、不会被重新激活,也不会重复上报。可重复调用。 |
| `activate` | 懒加载且幂等:加载 `code.jar` → 实例化 `entry` → `factory.create` 造上下文 → `onLoad`(最多 30 秒)。任一步失败:标记 `BROKEN`、`sink.on_broken`、抛异常。调用方在 `onLoad` 期间被取消时:只做清理,状态保持 `READY`,把取消继续抛出,不算加载失败。加载完成时复核「该插件仍在列表里、清单没变、没被停用」,不满足就丢弃刚加载的实例并报错。清单声明但没有实现的命令/视图,在第一次用到时同样按加载失败处理。每个插件一把激活锁,一个插件加载慢不影响别的插件。 |
| `invoke` | `owner == "builtin"` 时执行内置命令的处理函数;否则先激活插件再执行。异常被捕获:记日志 + `sink.on_user_error`,返回失败,**不停用插件**。 |
| `invoke_tool` | 同上,另加超时(`timeoutMs`,默认 60000);超时以普通失败返回(不是协程取消)。 |
| `resolve_view` | 先激活插件,返回该视图的内容函数;找不到返回 null。 |
| `dispatch` | 把事件派发给所有已订阅的插件;清单 `activationEvents` 含该事件的插件会先被激活。各插件并行派发,每个处理函数最多 30 秒;单个插件的失败或超时不影响其他插件(按命令异常处理)。 |
| `unload` | 取消插件作用域 → 在插件自己的线程上调用 `onUnload`(最多 5 秒;抛异常只记日志)→ 关闭该线程 → 丢弃实现登记。任何情况下卸载都会走完,状态回到未加载。实例与类加载器不再使用(彻底释放要等下次启动)。 |
| `on_uncaught` | 崩溃归属:沿异常的 cause 链逐层扫描栈帧,只要有一帧的类是**某个已加载插件的类加载器定义的**,就返回该插件 id 并立即 `unload` + 标记 `BROKEN` + `sink.on_broken`。判定方法:`Class.forName(name, false, loader).classLoader === loader`。 |
| `is_loaded` | 插件当前是否处于已激活状态。 |
| `clear_broken` | 宿主在用户点「重新启用」时调用:清除出错标记,之后 `sync` 才会重新登记、才允许激活。 |
| `register_command_impl` / `register_view_impl` / `register_tool_impl` / `register_event_subscription` | 宿主实现 `PluginContext` 里的 `commands` / `views` / `tools` / `events` 时,把插件登记的实现转交运行时保管的通道。命令和工具登记了清单里没有的 id 会抛异常(导致 `onLoad` 失败);视图和事件订阅不受此限。 |

`plugin_code_loader` 是加载 `code.jar` 的接口(`fun load(code_file: File, cache_dir: File): ClassLoader`),默认实现 `dex_plugin_code_loader` 用 `DexClassLoader`;单元测试注入别的实现。

### 5.1 注册表

```kotlin
data class command_def(val owner: String, val id: String, val title: String, val icon: String) { val key: String }
data class menu_context(val project_kind: String? = null, val file: String? = null)
data class view_def(val owner: String, val id: String, val title: String, val icon: String, val container: String) { val key: String }
data class tool_def(val owner: String, val id: String, val name: String, val icon: String, val description: String,
                    val fields: List<form_field_def>, val timeout_millis: Long) { val key: String }
data class project_template_def(val owner: String, val id: String, val title: String, val icon: String, val description: String,
                                val fields: List<form_field_def>, val directory: File?, val after_create: List<String>,
                                val config: Map<String, String>) { val key: String }
data class project_kind_def(val owner: String, val id: String, val title: String, val template: String?, val icon: String?,
                            val markers: List<String>, val actions: Map<String, String>)
data class language_def(val owner: String, val id: String, val name: String, val extensions: List<String>, val file_names: List<String>,
                        val grammar_path: String?, val configuration_path: String?,
                        val line_comment: String?, val block_comment: List<String>?, val lsp: lsp_spec?)
data class lsp_spec(val extensions: List<String>, val command_provider: () -> List<String>,
                    val initialization_options: String?, val requires_toolchain: String?)
data class toolchain_def(val id: String, val owner: String, val name: String, val category: String, val description: String,
                         val version: String?, val path: List<String>, val env: Map<String, String>, val requires: List<String>,
                         val detect: () -> String?, val install: (suspend (toolchain_log) -> Boolean)?,
                         val uninstall: (suspend (toolchain_log) -> Boolean)?,
                         val install_recipe: toolchain_recipe?, val uninstall_recipe: toolchain_recipe?,
                         val detect_recipe: toolchain_detect_recipe? = null)
sealed interface toolchain_detect_recipe {
    val file: String?
    val argv: List<String>
    val output_pattern: String
    data class guest_file(override val file: String) : toolchain_detect_recipe {
        override val argv: List<String> get() = emptyList()
        override val output_pattern: String get() = ""
    }
    data class guest_command(override val argv: List<String>, override val output_pattern: String) : toolchain_detect_recipe {
        override val file: String get() = ""
    }
}
sealed interface toolchain_recipe {
    val target: String
    data class archive(val url: String?, val mirrors: List<String>, val asset: String?, val sha256: String?,
                       val strip_components: Int, override val target: String) : toolchain_recipe
    data class apk(val packages: List<String>, override val target: String = "") : toolchain_recipe
    data class script(val command: String, override val target: String = "") : toolchain_recipe
    data class delete(override val target: String) : toolchain_recipe
}
interface toolchain_log {
    fun log(line: String)
    fun progress(percent: Int)
}
data class configuration_def(val owner: String, val key: String, val title: String, val description: String,
                             val type: String, val default: Any?, val options: List<form_field_option>, val scope: String)
data class form_field_def(val id: String, val title: String, val type: String, val default: String?, val placeholder: String?,
                          val required: Boolean, val pattern: String?, val options: List<form_field_option>)
data class form_field_option(val value: String, val label: String)

class extension_registry {
    val commands: StateFlow<List<command_def>>
    val views: StateFlow<List<view_def>>
    val tools: StateFlow<List<tool_def>>
    val project_templates: StateFlow<List<project_template_def>>
    val project_kinds: StateFlow<List<project_kind_def>>
    val languages: StateFlow<List<language_def>>
    val toolchains: StateFlow<List<toolchain_def>>
    val configurations: StateFlow<List<configuration_def>>
    val settings_pages: StateFlow<List<settings_page_def>>
    fun menu(location: String, context: menu_context): List<command_def>

    fun add_builtin(owner: String, build: builtin_contribution_builder.() -> Unit)
    fun remove_builtin(owner: String)
    fun builtin_command_handler(key: String): (suspend (CommandArgs) -> Unit)?
    fun builtin_view_content(key: String): (@Composable (UiScope) -> Unit)?
    fun builtin_template_factory(key: String): (suspend (File, Map<String, String>) -> Unit)?
    fun builtin_tool_handler(key: String): (suspend (String, Map<String, String>) -> String)?
}

data class settings_page_def(val owner: String, val id: String, val title: String, val view: String)

class builtin_contribution_builder {
    fun command(id: String, title: String, icon: String, handler: suspend (CommandArgs) -> Unit)
    fun menu(location: String, command: String, project_kind: String? = null,
             file_extensions: List<String> = emptyList(), file_names: List<String> = emptyList())
    fun view(id: String, title: String, icon: String, container: String, content: @Composable (UiScope) -> Unit)
    fun tool(id: String, name: String, icon: String, description: String, fields: List<form_field_def> = emptyList(),
             timeout_millis: Long = 60000, handler: suspend (String, Map<String, String>) -> String)
    fun project_template(id: String, title: String, icon: String, description: String, fields: List<form_field_def> = emptyList(),
                         after_create: List<String> = emptyList(), config: Map<String, String> = emptyMap(),
                         factory: suspend (File, Map<String, String>) -> Unit)
    fun project_kind(id: String, title: String, template: String?, icon: String?, markers: List<String> = emptyList(),
                     actions: Map<String, String> = emptyMap())
    fun language(id: String, name: String, extensions: List<String>, file_names: List<String> = emptyList(),
                 grammar_path: String?, configuration_path: String?, line_comment: String?, block_comment: List<String>?,
                 lsp: lsp_spec? = null)
    fun toolchain(id: String, name: String, category: String, description: String, version: String?,
                  path: List<String> = emptyList(), env: Map<String, String> = emptyList(), requires: List<String> = emptyList(),
                  detect: () -> String?, install: (suspend (toolchain_log) -> Boolean)? = null,
                  uninstall: (suspend (toolchain_log) -> Boolean)? = null,
                  install_recipe: toolchain_recipe? = null, uninstall_recipe: toolchain_recipe? = null)
    fun configuration(key: String, title: String, description: String, type: String, default: Any?,
                      options: List<form_field_option> = emptyList(), scope: String = "plugin")
    fun settings_page(id: String, title: String, view: String)
}
```

内置贡献的全局唯一键同样是 `<owner>/<id>`。工具链的执行:有 `install` 函数就执行函数,否则由宿主按 `install_recipe` 执行(见 §7.3)。

排序规则:内置贡献排最前,其后按插件名排序,同一插件内按清单顺序。

## 6. 生命周期

### 6.1 状态

`DISABLED`(已安装未启用)→ `READY`(已启用、登记了贡献、代码未加载)→ `ACTIVE`(已激活);任一状态下加载失败或崩溃 → `BROKEN`(已自动停用);`api` 高于宿主 → `INCOMPATIBLE`(不能启用)。

### 6.2 启用

立即生效,不需要重启:`sync` 登记贡献 → 界面立刻出现。代码在第一次用到时才加载。

### 6.3 停用 / 卸载 / 升级

立即生效:同步撤下贡献(界面入口立刻消失)→ 在后台停掉它的全部进程、对它的全部任务执行「先停、10 秒后强制结束」(在插件的作用域取消之前做,这样停止回调与插件的其他回调串行)→ `unload`。已打开的该插件界面立即关闭。已加载进内存的类要等下次启动才彻底释放,这不需要用户操心,也不提示。
升级:覆盖安装目录(数据目录不动)→ 仍在启用状态则按「停用 + 启用」处理。

### 6.4 出错策略

| 情形 | 处理 |
|---|---|
| 加载失败(`code.jar` 坏、入口类不存在、`onLoad` 抛异常或超过 30 秒、声明的贡献没有实现) | 标记 `BROKEN` 并自动停用;记日志;详情页显示原因;用户可「重新启用」 |
| 未捕获异常且归属到某插件(崩溃) | 标记 `BROKEN` + 自动停用 + 卸载;App 的崩溃处理照常进行;崩溃页与下次的插件列表显示是哪个插件 |
| 命令 / 工具 / 事件处理抛异常或超时 | 记日志 + 提示「插件「X」出错:原因」;**不停用** |
| 后台进程意外退出 | 通道关闭、`exitCode` 更新;由插件自行处理 |

「重新启用」清除出错记录后按 §6.2 启用。

### 6.5 state.json

```json
{ "<插件id>": { "source": "market", "broken": { "reason": "onLoad: …", "at": 1732600000000, "version": "1.0.0" } } }
```
内置代码插件另有一个全表的 `released` 记录(已释放的插件版本与当时的 App 版本号),相同就不必再碰 zip。

`source`:`builtin` | `market` | `local`。`broken` 为 null 表示正常。原子写入(临时文件 + 改名)。

### 6.6 安装来源与默认状态

| 来源 | 默认 | 说明 |
|---|---|---|
| 内置(随 APK 发布的代码插件、内置数据包) | 启用 | 可停用、不可卸载 |
| 市场 | 启用 | 装完即可用 |
| 本地导入(ZIP / 文件夹) | 停用 | 用户看过详情后手动启用 |

内置代码插件只有**首次释放**才默认启用;之后随 App 升级(版本升高或 zip 摘要变化)覆盖新版本时,保持用户当前的启用 / 停用状态——用户手动停用过的内置插件,升级后仍是停用的。

## 7. 扩展区域与宿主接线点

| 区域 | 界面从哪取数 | 触发什么 | 现有接线位置(master) |
|---|---|---|---|
| 命令 + 菜单 | `registry.menu(location, menu_context)` | `plugin_runtime.invoke(owner, id, args)` | 「更多」菜单 `editor_chrome.kt`(约 399–456 行的 DropdownMenu);工具栏按钮(约 351–369 行);文件树长按 `modules/project-file-tree/src/main/kotlin/com/jmwl/gostudio/ui/dialogs/editor/editor_file_tree_dialogs.kt`(约 41–95 行);工具页 `main_tools_screen.kt`;设置页 `main_settings_screen.kt` |
| 视图 | `registry.views` | `plugin_runtime.resolve_view(owner, id)` | 侧边抽屉 `editor_sidebar.kt`(枚举 + 列表 + when);输出区 `editor_output_panel.kt`;主界面导航 `main_navigation.kt`;新增通用全屏容器 Activity |
| 工具 | `registry.tools` | `plugin_runtime.invoke_tool` | 「更多」菜单里的插件工具项 + `editor_tool_dialog.kt` |
| 项目模板 | `registry.project_templates` | 拷目录 + 替换占位符 + `afterCreate` 命令;内置模板走 factory | `new_project_dialog.kt`(写死的 6 个模板与表单);`project_manager.create_project` / `create_go_project` |
| 项目类型 | `registry.project_kinds` | 运行按钮与「更多」菜单里的项目动作 → `invoke` | `editor_chrome.kt` 运行/构建按钮;`editor_activity.kt` 的 `handle_build_button_click` / `run_go_project`;`main_screen.kt` 项目图标 |
| 语言 | `registry.languages` | 打开文件时查语言;语言服务按 `lsp` 启动 | `gostudio_application.get_language_scope_name` 与 `init_textmate`;`editor_activity` 的 `apply_textmate_language` 与 gopls 装配(`is_go_file` 各处) |
| 工具链 | `registry.toolchains` | 安装 / 更新 / 卸载 / 状态 | `toolchain_manager.project_environment`(PATH 与环境);`toolchain_install_tasks.kt`;工具页卡片 |
| 设置 | `registry.configurations`、`registry.settings_pages` | 读写 `settings` | 插件详情页;`main_settings_screen.kt`;`editor_settings_*` |
| 输出通道 | `output.channel(name)` | 写入输出区 | `editor_output_panel.kt` 及其状态 |

### 7.1 运行按钮与项目动作

- 运行按钮:项目类型声明了 `run` 就执行它;否则(内置类型 `go`)保持现有行为。类型既不是 `go`、又没有声明 `run` 时,不显示运行按钮和构建按钮。
- 项目动作:该类型的 `build` / `preview` / `pack` / `design` + `project.actions` 菜单贡献,合并在编辑器右上角「更多」菜单的最前面(运行按钮旁边不再单独放一个下拉);一个都没有时这一组不出现。
- 插件登记的任务(`tasks.start`)一开始,编辑器左侧日志面板自动打开到「IDE日志」页签——任务输出走的是插件输出通道的 `tasks` 通道,合并显示在这一页。
- 有任务在跑时运行按钮变成停止;点击停止 = 对当前项目的全部活动任务执行「先停、10 秒后强制结束」。内置类型 `go` 现有的构建/停止行为不变。
- 内置的「构建 / 测试 / tidy」命令只在**当前项目根目录有 `go.mod`** 时出现在「更多」菜单里(按文件判断,不看项目类型 id——「App 界面」项目的类型不是 `go`,但它有 `go.mod`,所以照样出现);构建 / 测试 / tidy 任一进行中,这三条都不出现(避免重复触发),结束后立即恢复。「更多」菜单对同一命令去重,重复的只出现一次(比如 `pack` 既是项目动作又挂在 `editor.more`,只出现一次)。

### 7.2 语言

- 文件 → 语言:先按 `fileNames` 精确匹配,再按 `extensions`(小写)匹配;都不命中按纯文本处理(不再默认当成 Go)。
- 语法文件:宿主向 TextMate 注册表登记一个「插件目录文件解析器」,并在语言登记时加载 `grammar`。
- 注释符:切换注释、注释快捷键按语言的 `line_comment` / `block_comment`。
- 语言服务:宿主提供通用的「按 `lsp_spec` 启动语言服务」装配(标准输入输出、容器内执行),替换现在写死的 gopls 装配。现有「补全 / 悬浮 / 格式化」等编辑器设置对所有语言服务一律生效。同一门语言声明多个扩展名时,每个扩展名各自一条连接(`lsp_spec.extensions` 里一个扩展名一个定义,不共享)。
- 错误面板:内置类型 Go 的诊断面板保持现状;其他语言的诊断由编辑器内的语言服务标注展示。

### 7.3 工具链

- 环境:`PATH = 全部已安装工具链的 path 之和 + 现有 PATH`,`env` 同理合并;构建环境、插件进程、终端、语言服务共用这一套。
- 「已安装」的判定由宿主执行:工具链带 `detect_recipe` 时按配方求解(`guest_file`:容器内该文件存在即已安装,版本取 `version`;`guest_command`:在容器内执行,第一个捕获组作为版本),否则调用 `detect()`。运行时模块只负责把清单里的 `detect` 解析成 `detect_recipe`,自己不碰容器。
- 工具页卡片全部来自注册表(内置的 Go、gopls、git、gcc 以 `builtin` 身份登记),分组取 `category`。冷启动、状态还没刷新完成时,卡片不显示「未安装」和「安装」按钮(避免把「还没查完」误显示成「未安装」),刷新完成后按真实状态显示。
- 安装与卸载同一时间只执行一个(内置工具链的安装函数里不要再调用安装器,否则会互相等待)。下载的归档放在 `gostudio/cache/toolchain/`,已存在且校验和相符就复用。删除目标目录时不跟随软链接。
- 删除护栏:`target` 规范化后不得是 gostudio 目录、home 目录、根文件系统目录这三个根本身或它们的上级目录,也不得是 gostudio 目录下的 `projects`、`plugins`、`plugin-data`、`alpine-rootfs` 这几个目录本身。
- 正常执行完毕的命令不做残留清理(不扫描进程列表);只有取消、超时和显式停止时才走会话停止流程。
- 安装流程统一:进度弹窗(日志 + 进度,可最小化),沿用现有组件;失败可在弹窗里重试。

### 7.4 事件发布点

| 事件 | 在哪发布 |
|---|---|
| `app.started` | `gostudio_application.onCreate` 末尾 |
| `project.opened` / `project.closed` | 编辑器打开 / 关闭项目时 |
| `file.saved` | `editor_activity` 保存文件成功处 |
| `files.changed` | 文件监听(`editor_file_watcher`,沿用 400ms 防抖),`data["files"]` 为变更的绝对路径列表 |
| `editor.file.opened` / `editor.file.closed` | 文件标签页打开 / 关闭 |

`data` 约定:涉及文件的事件带 `data["file"]`(绝对路径)。

### 7.5 界面容器与主题

- 插件界面一律用标准的 `MaterialTheme.colorScheme` 取颜色,不依赖宿主的私有色板(强调色与宿主一致)。
- 宿主的每种容器(底部弹层、整页、全屏界面、悬浮窗)都把插件内容包在宿主的根主题里,保证 `MaterialTheme.colorScheme` 反映用户当前的明暗与强调色。
- 全屏容器 `plugin_screen_activity`:继承 `AppCompatActivity`,清单属性与被替换的两个界面一致——`android:exported="false"`、`android:windowSoftInputMode="adjustResize"`、`android:theme="@style/Theme.GoStudio.MaterialSharedAxis"`、`android:configChanges="orientation|screenSize|keyboardHidden"`。这样插件里的原生控件(Material 按钮等)能正常渲染。
- 全屏容器顶栏的返回箭头先交给视图里的返回处理(插件可用 `androidx.activity.compose.BackHandler` 登记),没有登记才走默认的关闭。顶栏显不显示由打开时读到的清单 `views[].title` 决定:标题为空字符串时不显示顶栏(全屏沉浸),返回完全靠系统返回手势 / 按键与视图里的返回处理;标题非空时显示带标题与返回箭头的顶栏。视图运行中调 `UiScope.setTitle` 只改标题文字,不会让打开时已隐藏的顶栏重新出现。
- `page` 容器是主界面内的整页:切换深色模式、旋转屏幕(界面重建)时页面保留并恢复原样,不会被关闭。

## 8. App 侧目录与模块

```
modules/plugin-api/        公开契约(Android library,仅接口与数据类)
modules/plugin-runtime/    清单解析、注册表、懒激活、崩溃归属(Android library,只依赖 plugin-api)
app/src/main/kotlin/com/jmwl/gostudio/
  plugins/                 现有:安装 / 启停 / 市场 / 数据包工具(扩展:来源、state.json、v2 校验、内置代码插件释放)
  plugins/host/            新增:PluginContext 与全部服务的宿主实现、事件总线、内置贡献登记
  plugins/host/builtin_*.kt  内置贡献:Go 语言、Go 工具链、内置模板、默认 go 项目类型、内置命令
  ui/screens/main/plugin_*.kt        插件列表 / 详情 / 日志 / 市场详情 / 通用插件页面
  activity/plugin_screen_activity.kt 通用全屏容器
plugins/app-ui/            「App 界面」内置代码插件(独立模块,产物是插件 zip)
plugins/app-ui/plugin-assets/        插件自带文件(模板、壳 APK、签名材料、NDK sysroot)
examples/plugins-kotlin/template/   面向外部开发者的插件模板
examples/plugins-kotlin/demo-everything/  官方示例:覆盖全部插槽
docs/plugins/              插件开发者文档
scripts/check_plugin_abi.sh  发版 ABI 检查
```

构建命令(本仓库约定):
`GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew <任务>`

## 9. 兼容性保障

### 9.1 接口等级

- `PluginApi.LEVEL` 是宿主当前提供的插件接口等级。宿主每新增一类插槽或服务就把等级 +1;**只加不改**。
- 插件在清单里写 `"api": N`:宿主等级 ≥ N 才能启用,否则显示「需要更新 App」。
- 接口新增成员必须带默认实现;数据类新增字段必须带默认值并保证旧的构造调用仍可用(新增字段放在参数列表末尾,并保留旧签名的次构造函数)。

### 9.2 正式版的代码保留清单(ABI)

插件按原始类名引用下面这些包,正式版打包时它们**不得改名、不得裁剪、不得内联改签名**:

```
com.jmwl.gostudio.pluginapi.**
kotlin.**
kotlinx.coroutines.**
androidx.compose.**(不含 androidx.compose.material.icons 的扩展图标)
com.google.android.material.**
androidx.appcompat.**
androidx.core.**
androidx.activity.**
androidx.lifecycle.**
androidx.drawerlayout.**
com.android.apksig.**(已有规则)
```

插件打包时:上面这些依赖一律 `compileOnly`,不得打进 `code.jar`。图标库 `androidx.compose.material.icons` **不在**保留清单里,原因与替代做法见 §3.4。

实测(master 上 `:app:assembleRelease` 的未签名包体积,2026-11-26):

| 保留范围 | 体积 |
|---|---|
| 现状(不保留) | 14.3 MB |
| kotlin + coroutines + compose(不含扩展图标) | 19.0 MB(+4.7 MB,用户已确认接受) |
| 再加 material + appcompat + core + activity + lifecycle(「App 界面」做成插件所需) | 20.2 MB(+5.9 MB) |

另保留 `androidx.drawerlayout`(「App 界面」的可视化设计器用到;体量很小,未单独测量)。图标库不保留(全保留会再增加约 4.1 MB)。

插件的类加载器是标准的父优先:先查宿主,查不到再查插件包里的类。所以宿主提供的库只有一份;随包带进来的、宿主也有的类只是用不到的冗余,不会与宿主冲突。

插件可以用第三方库:`implementation` 声明的依赖及其传递依赖随插件包分发。打包时按**具体的库**(Maven 坐标)排除宿主自己携带的那几组——Kotlin 标准库、协程、`androidx.compose.*`、Material、appcompat、core、activity、lifecycle、drawerlayout、apksig、插件接口——而不是按包名:例如 Kotlin 的反射库(`kotlin-reflect`)宿主没有带,插件的依赖里若有它,会随插件包分发。不同库带有同名类时打包直接失败并列出冲突。插件包只承诺类,不带依赖里的资源文件、`META-INF/services` 声明和原生库;依赖里有这些内容时打包会给出警告。

### 9.3 发版检查

`scripts/check_plugin_abi.sh <mapping.txt> [<apk>...]`:对保留清单里的每个包,要求映射文件中「原名 → 新名」完全相同;保留类块下的成员行(方法 / 字段)同样不得改名——带行号的方法行按 caller range 分组(R8 里同一组内最后一行是外层帧),只要求外层帧保持原名,前面的内联帧与 R8 合成成员不管。出现任何改名或删除即失败。给了 APK 参数时还会解出全部 `classes*.dex`,确认插件依赖的关键类真实存在。发版工作流在 `assembleRelease` 之后执行它(并设为严格模式:找不到 `dexdump` 也算失败)。

### 9.4 接口快照测试

`modules/plugin-api` 里有一个单元测试,用反射导出全部公开类与成员的签名文本(**包括参数与返回值的可空性、参数默认值**),与 `modules/plugin-api/api/plugin-api.dump` 逐行比对:任何改动或删除即失败;只允许新增后更新快照。

## 10. 市场、安装与升级

- `index.json` 条目新增两个可选字段:`kind`(`"code"` | `"data"`,缺省 `data`)和 `api`(代码插件的接口等级)。其余字段不变。
- 市场详情页(新增)展示介绍、提供的功能、权限声明,再决定安装。
- 安装:下载 → sha256 校验(沿用)→ 安装期校验(§3.5)→ 落盘 → 记 `source = market` → 启用。
- 更新:同安装,保留数据目录与启用状态。
- 不兼容(`api` 过高或 `min_app_version` 过高):安装按钮禁用并说明原因。

## 11. 内置功能登记清单

| 功能 | 登记方式 |
|---|---|
| Go 语言(语法高亮、注释符 `//` 与 `/* */`、gopls 语言服务) | `builtin` 的 `language("go", …)`;gopls 的启动命令用 `command_provider` 动态取现有解析结果 |
| 工具链 go / gopls / git / gcc | `builtin` 的 `toolchain(…)`,安装与卸载调用现有函数 |
| 内置项目模板 hello / cli / database / gin / gorm | `builtin` 的 `project_template(…)`,生成函数用现有代码 |
| 默认项目类型 go | `builtin` 的 `project_kind("go", …)`,无动作(保持现有运行行为) |
| 「更多」菜单里的内置项(构建、测试、tidy、打包、生成…、项目配置)与工具栏按钮 | `builtin` 的 `command(…)` + `menu(…)`,菜单界面改为从注册表渲染 |
| 数据包工具 json-to-go | 保持现有数据包机制,在工具列表里与代码插件工具合并展示 |
| 编辑器核心页签(文件、搜索、结构、错误、Git、日志、终端) | 不改为注册(属于编辑器核心面板);插件页签追加在它们之后 |

登记完成后,界面上不得残留对具体内置功能的特判(例如 `template == "hello"`、`is_go_file` 决定是否有语言支持)。

## 12. 「App 界面」内置代码插件

### 12.1 形态

- 插件 id `com.gostudio.appui`,`category = builtin`,随 APK 以 `assets/plugins-code/com.gostudio.appui.zip` 发布,首次启动释放并启用;也可经市场更新。
- 源码在 `plugins/app-ui`(根工程内的 Android library 模块),只依赖 `project(":modules:plugin-api")`(compileOnly)和保留清单里的库;其余需要的库自己带。
- Gradle 任务 `:plugins:app-ui:buildPluginZip` 产出插件 zip,App 的资产合并依赖它(构建期生成,不提交二进制)。

### 12.2 贡献

| 清单部分 | 内容 |
|---|---|
| `projectTemplates` | `app-ui`:字段 `appName`(应用名称)、`packageName`(包名);模板文件在 `plugin-assets/template/`,含入口 Go 文件、`layout.xml`、`floats/note.xml`、`go.mod`、`gostudio/` SDK 目录与 `sdk_version.txt` |
| `projectKinds` | `app-ui-project`(模板 id 仍是 `app-ui`;宿主只查同一类贡献内部的 id 重复,项目类型与模板本来可以同名,这里不同名只是为了看清单时一眼分清):`run` / `build` / `pack` / `design` 四个动作 |
| `menus` | `editor.toolbar`「可视化编辑」(当前文件扩展名 `.xml` 且项目类型 `app-ui-project`);`editor.more`「打包 APK」「生成控件声明」(项目类型 `app-ui-project`) |
| `views` | `designer`(screen,可视化设计器)、`runtime`(screen,运行界面;清单 `title` 是空字符串,所以宿主内运行时不显示顶栏,全屏沉浸) |
| `activationEvents` | `project.opened`(SDK 自动升级) |
| `toolchains` | so 构建所需:`zig` 与 `ndk-sysroot`(后者用 `asset` 方式安装) |
| `permissions` | `processes`、`files`、`ui`、`floatingWindow`、`installApk` |

### 12.3 迁移对照

| 现在在 App 里的 | 迁移后 |
|---|---|
| `runtime/` 包:布局加载器、进程桥、覆盖层、视频控件、主题运行时、APK 打包、二进制 Manifest 编辑、so 构建支持、导出器 | 移入插件 |
| `runtime/runtime_host_activity.kt` | 改写为插件 `runtime` 视图里的界面控制器:用 `UiScope.activity` 完成窗口标志、权限申请、Activity 结果、返回键(经 `onBackPressedDispatcher`)、`startActivity`、`finish` → `UiScope.close` |
| `designer/layout_designer_activity.kt` 及弹层 | 移入插件,作为 `designer` 视图;原来的 `setResult` → `UiScope.close(result)`,由 `design` 命令接住后调用 `ui.openFile(main.go, symbol = 事件函数名)` |
| `runtime/floating_window_manager.kt` | 移入插件:它是「App 界面」专用的(按 XML 布局加载悬浮窗、按 JSON 协议通信),行为保持不变。宿主另有一个通用的悬浮窗承载(`plugins/host/plugin_floating_host.kt`)实现 `ui.showFloating`,给其他插件用 |
| `runtime/build_exporter.kt` | **留在宿主**(通用的「导出到下载」),成为 `ui.saveToDownloads` 的实现;编辑器里其他导出也继续用它 |
| `assets/apkpack/*`(壳模板 APK、NDK sysroot、签名材料)| 移到 `plugins/app-ui/plugin-assets/apkpack/` |
| `assets/templates/app-ui/*`(Go SDK)| 移到 `plugin-assets/template/gostudio/` |
| `project_manager` 里 app-ui 的模板字符串与建项目分支、`new_project_dialog` 的 app-ui 表单 | 删除,由插件模板与声明式字段替代(生成内容保持等价) |
| `editor_activity` 里的 app-ui 运行 / 打包 / 设计器 / SDK 升级 / 生成控件声明代码 | 删除,由插件命令替代 |
| 清单里的 `runtime_host_activity`、`layout_designer_activity` | 删除,由通用全屏容器 `plugin_screen_activity` 替代 |
| `project_app_config`(项目配置的 `app` 段)| 保留在宿主数据模型;插件经 `workspace.config` 读写 |

### 12.4 行为要求

与迁移前一致:新建 App 界面项目生成的文件内容等价;在宿主内运行;可视化编辑并可跳到事件函数;打包 APK(签名、安装或导出);SDK 自动升级;悬浮窗。

宿主内运行与打包成 APK 后的行为一致:例如运行界面里选图,用户点「取消」也会通知 Go 侧一次(内容是空字符串),不是静默不回调;选图成功则回传项目内拷好的文件路径。

迁移时必须改掉的宿主依赖(现状都写在 App 模块里):

| 现在的写法 | 迁移后 |
|---|---|
| `app_theme_provider.colors`(宿主私有色板,设计器里约 20 处) | `MaterialTheme.colorScheme` 的对应角色(设计 §7.5) |
| `Icons.Default.*`(图标库,共用到 12 个:Add、AddBox、AccountTree、ChevronRight、Close、Dashboard、Delete、DragHandle、ExpandLess、ExpandMore、Save、Sort) | `ui.icon("Add")` 等;这 12 个名字必须在宿主图标集里 |
| `proot_manager` / `toolchain_manager.project_environment` 起进程 | `processes` / `tasks` |
| `sandbox_dns.refresh` | 不再需要(宿主起进程前统一刷新) |
| NDK sysroot 放在 gostudio 目录下的 `.ndk-sysroot` | 工具链条目,`target: "/home/gostudio/.ndk-sysroot"`,`asset` 安装 |
| zig(`apk add zig`) | 工具链条目,`apk` 配方 |
| zig 全局缓存目录 | 插件数据目录下的 `.cache/zig`,经 `processes.guestPath` 取容器内路径 |
| `app_toast` | `ui.toast` |
| `build_exporter.export_to_downloads` | `ui.saveToDownloads` |
| 项目的 `app` 段由宿主在建项目时写入 | 模板的 `config` 字段(应用名、包名),打包时经 `workspace.config` 读取 |

插件 zip 由本仓库的 Gradle 任务生成,里面的 `ndk-sysroot.tar.gz` 不会再被打包工具自动解压;现有的「有 gzip 头就去压」的兼容代码保留。

## 13. 开发者工作流

1. 下载模板 `examples/plugins-kotlin/template/`(`libs/plugin-api.jar` 由 `:modules:plugin-api:exportSdk` 生成、不入库;依赖版本锁定在模板自带的 `gradle/libs.versions.toml` 里)。
2. 写清单与代码,`./gradlew buildPlugin` 产出 `<id>-<版本>.zip`(构建时校验:清单合法、入口类在 dex 里且实现 `GostudioPlugin`、没有把保留清单里的库打进 dex)。
3. 本地验证:App 插件页 → 开发者入口 → 从 ZIP / 文件夹导入 → 启用。
4. 发布:fork gostudio-plugins → 放 zip、在 `index.json` 加条目 → PR → 审核合并。
5. 文档在 `docs/plugins/`:快速开始、清单字段参考、各扩展区域怎么写、服务参考、线程与出错规则、兼容性(接口等级与保留清单)。

## 14. 测试与验收

自动化(必须全绿):
1. plugin-api:接口快照测试(签名文本含参数与返回值的可空性、参数默认值)。
2. plugin-runtime:清单解析与校验、注册表排序与 `when` 过滤、懒激活与失败处理、停用撤下贡献、崩溃归属(含 cause 链与 lambda 帧)、状态流转——用测试用的类加载器加载一个编译好的测试插件。
3. 宿主服务:存储并发与原子写、项目文件逃逸防护、进程会话的独立停止、工具链环境合并、项目类型判定、模板占位符替换。
4. 构建:debug 与 release 都能出包;`check_plugin_abi.sh` 通过;内置插件 zip 在 release 包的 `assets/plugins-code/` 里。

真机(需要用户执行,清单见 `docs/plugins/acceptance.md`):市场安装一个插件后立即可用;停用后入口消失;React 示例走查;App 界面项目新建、运行、设计器、打包、升级旧项目 SDK;插件崩溃只停用插件。

## 15. 用例走查

**React 写网站**:项目模板(字段:框架三选一)+ `afterCreate: npm install` → §3.4;Node 与 TS 语言服务器 → `toolchains`;五种语言的高亮与 TS 语言服务 → `languages`;构建 / 运行 / 预览 → `projectKinds.actions` + `tasks` + `processes` + `ui.openWeb`;设置开关 → `configuration(scope = editor)`;「预览前端」菜单 → `menus`。不需要改 App。

**App 界面**:见 §12。宿主新增的通用能力只有三项:`ui.showFloating`、`ui.saveToDownloads` / `installApk` / `share`、`ui.openFile(symbol)`。

## 16. 界面

见 `docs/superpowers/specs/2026-11-26-plugin-platform-ux.md`:插件列表页(六种状态卡片)、详情子页面(权限声明固定首屏)、市场详情页、安装即启用、出错提示、开发者入口收进溢出菜单、五种界面容器的摆放规则、贡献项排在宿主项之后不加角标、工具链并入工具页既有分组、新建项目弹窗平铺追加并在第二步注明来源。

## 17. 接口等级 2:AI 助手、编辑器侧边面板、首页扩展点、编辑器现场

等级 2 补齐三类能力。一,编辑器里需要 AI 与小工具,但现有的整页容器会把人带回主界面、打断编辑状态,所以新增 `editor.side` 容器与 `ui.openSide`:面板从编辑器右侧滑入,不离开编辑现场。二,AI 不再由宿主内置:宿主不内置任何 AI 实现,只认清单里的 `assistant` 声明,把工具栏、选中、错误面板等入口交给「默认 AI 助手」,因此可以同时装多个助手插件。三,首页开放 `homeTabs` / `homeCards` 两个轻量扩展点,配套 `context.editor`(现场与诊断)、`context.secrets`(加密存储)、`context.peers`(发现其他插件)。旧的 AI / Git / 学习 / JSON 转 Go 实现将整体迁成内置插件,与第三方插件走同一套接口。旧实现已删除,宿主不再包含任何 AI / Git / 学习 / JSON 转换的业务代码。

## 18. 接口等级 3:插件教程

等级 3 只加一类声明式插槽:`tutorials`。功能拆成插件以后(AI 助手、Git、App 界面各是一个插件),教程应当跟着功能走——由提供功能的插件自己写、随自己的版本更新;学习插件(`com.gostudio.learn`)负责统一呈现:它读注册表里所有已启用插件的教程,和自带的 Go 课程一起列在首页「学习」页,按教程的 `category` 分组(缺省用插件名)。用户停用某个插件,它的教程随之消失。

- **清单**:`tutorials[]`,每个教程有 `id` / `title` / `summary` / `category` / `lessons[]`,每课有 `id` / `title` / `file`(相对于插件包 `assets/` 的 Markdown 文件)。校验:`api ≥ 3`、每个插件最多 5 个、id 合法且不重复、`file` 是 `assets/` 内的相对路径且以 `.md` 结尾、每个教程至少一课。课程正文不解析进注册表:注册表只存目录,学习页打开时才读文件。
- **注册表**:`registry.tutorials: StateFlow<List<tutorial_def>>`,和其他贡献一样按插件汇总、随停用撤下。
- **服务**:`context.tutorials.all: List<Tutorial>`。`Tutorial` 带所属插件的 `owner_id` / `owner_name` 和 `assets_dir`(找不到插件记录时为 null),课程文件由使用方自己读。接口只加不改:新接口 `Tutorials` 在 `PluginContext` 里带默认实现(等级低于 3 的宿主上是空列表),`PluginApi.LEVEL` 升到 3,接口快照随之更新。
- **学习页的呈现**:每课按 Markdown 的 `#` / `##` / `###` 标题分成几步,支持正文(`**粗体**`、`` `行内代码` ``)、列表、代码块和提示框;进度按「插件 id / 教程 id / 课程 id」记录。读不到或空白的课跳过,一课不剩的教程不显示。

Markdown 子集的写法见 `docs/plugins/extension-points.md`。

## 19. 接口等级 4:工具的显示位置

等级 4 只给已有的工具插槽加一个可选字段:`tools[].showIn`。此前宿主把注册表里的每个工具同时画在两个位置——编辑工具栏(撤销、重做那一行)和「更多」菜单尾部,插件无从选择,常用工具因此总是重复出现。现在由清单决定入口。

- **清单**:`showIn` 是字符串数组,取值 `toolbar`(编辑工具栏)/ `more`(「更多」菜单),可以两个都写;省略等于 `["more"]`。校验:写了 `showIn` 要求 `api ≥ 4`、数组非空、取值只能是这两个。
- **注册表**:`tool_def.show_in` 存解析后的位置列表(清单省略时是默认值),界面按它过滤,不再各自把全部工具画一遍。
- **宿主接线**:编辑工具栏与「更多」菜单分别取 `show_in` 含 `toolbar` / `more` 的工具,打开的仍是同一个工具弹窗(`plugin_runtime.invoke_tool`)。工具的实现方式不变。
- **接口只加不改**:`plugin-api` 没有新增成员,只把 `PluginApi.LEVEL` 升到 4,接口快照随之更新。不写 `showIn` 的旧插件不用改清单:入口仍在「更多」菜单,只是不再自动出现在工具栏上。

字段说明见 `docs/plugins/manifest.md` 的「tools」一节。
