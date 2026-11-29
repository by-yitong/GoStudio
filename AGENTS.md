# GoStudio 仓库约定

Android 上的 Go IDE(Kotlin + Jetpack Compose)。本文件是给人和 agent 看的仓库记忆:目录、命名、契约位置和硬规则。

## 构建与测试

```bash
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :app:assembleDebug
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :app:assembleRelease
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :app:testDebugUnitTest
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :modules:plugin-runtime:testDebugUnitTest
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :modules:plugin-api:testDebugUnitTest
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :modules:plugin-api:exportSdk
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew -p examples/plugins-kotlin/template buildPlugin
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew -p examples/plugins-kotlin/demo-everything buildPlugin
bash scripts/check_plugin_abi.sh app/build/outputs/mapping/release/mapping.txt
```

构建纪律:所有 `./gradlew` 命令一律加 `--no-daemon`(机器内存紧张,不起守护进程);整批构建结束后跑 `./gradlew --stop`,再用 `pgrep -fa gradle` 确认没有残留守护进程。

构建插件包:先跑 `:modules:plugin-api:exportSdk` 生成 `examples/plugins-kotlin/template/libs/plugin-api.jar`,再到模板工程(或示例工程)跑 `buildPlugin`,顺序不能反(`libs/plugin-api.jar` 不入库,删掉后按此步骤重新生成;demo-everything 的构建缺 jar 时会自动从 `template/libs/` 复制)。

同一个工作目录里同一时间只跑一个 Gradle 构建。不得使用安卓模拟器;需要真机验证时交给用户。

## 目录结构(插件相关,节选;app/ 与 modules/ 下还有本表没列的目录)

```
app/                         宿主(App 本体)
  src/main/kotlin/com/jmwl/gostudio/
    plugins/                 插件安装、启停、市场
    plugins/host/            插件服务在宿主侧的实现、事件总线、内置贡献登记
    toolchain/               工具链注册、安装器、环境合并
    runtime/build_exporter.kt   导出到「下载」(ui.saveToDownloads 复用)
modules/plugin-api/          插件公开契约:只有接口和数据类
modules/plugin-runtime/      清单解析、注册表、懒激活、崩溃归属
modules/toolchain-runtime/   proot 命令、进程会话
modules/ui-kit/              宿主与插件共用的界面工具包(主题、动效、通用组件)
plugins/app-ui/              「App 界面」内置代码插件(产物是插件 zip)
plugins/ai-assistant/        「AI 助手」内置代码插件
plugins/git/                 「Git」内置代码插件
plugins/learn/               「Go 学习」内置代码插件
plugins/json-to-go/          「JSON → Go 结构体」内置代码插件
examples/plugins-kotlin/     面向外部开发者的插件模板与官方示例
docs/superpowers/specs/      设计文档
docs/superpowers/plans/      实施计划
docs/plugins/                插件开发者文档
docs/design/                 界面设计稿
scripts/                     发版检查脚本
```

## 契约在哪

- 插件平台技术设计(清单格式、公开接口、运行时接口、生命周期、兼容性):`docs/superpowers/specs/2026-11-26-plugin-platform-design.md`
- 界面与交互:`docs/superpowers/specs/2026-11-26-plugin-platform-ux.md`

`modules/plugin-api` 是对外的插件接口:**只增不改**。改它之前先改设计文档;新增成员必须带默认实现;改完更新 `modules/plugin-api/api/plugin-api.dump`(由接口快照测试比对,快照包含参数与返回值的可空性、参数默认值)。重新生成快照:`PLUGIN_API_DUMP_UPDATE=1 ./gradlew :modules:plugin-api:testDebugUnitTest --tests "*plugin_api_snapshot_test"`,然后去掉环境变量再跑一遍确认一致,并执行 `:modules:plugin-api:exportSdk` 更新示例工程里的 `libs/plugin-api.jar`。

## 命名

- 宿主与内部模块(`plugin-runtime`、`toolchain-runtime`、`app`):文件名、类名、函数名全小写下划线,如 `plugin_runtime.kt`、`toolchain_installer`。
- `modules/plugin-api` 里的公开类型用 PascalCase,如 `GostudioPlugin`、`PluginContext`。
- 清单 `manifest.json` 的键用驼峰,如 `projectTemplates`。

## 插件平台硬规则

1. 界面只从 `extension_registry` 取插件贡献,不扫描插件目录,不在界面代码里特判某个插件或某个内置功能。
2. 用户没点之前就要显示的东西(菜单项、模板、页签、语言、工具链卡片、设置项)必须是清单里的声明式贡献;代码只在第一次用到时加载。
3. 内置功能(Go 语言、Go 工具链、内置模板、内置命令)以 `builtin` 身份登记到同一个注册表。
4. 插件回调一律是挂起函数,运行在插件自己的单线程作用域里;禁止插件自建线程或常驻静态状态。
5. 宿主与插件的进程都只用会话来启停(`guest_process_runner`,宿主自己的构建走 `proot_shell_runner`),停止只影响该会话自己的进程(按会话标记 `GOSTUDIO_SESSION_ID` 发信号)。全仓不得出现 `pkill`、`killall` 或任何按进程名杀进程的代码。
6. 插件异常不得冒泡到宿主:加载失败或崩溃 → 自动停用该插件;命令或工具出错 → 记日志并提示,不停用。
7. 正式版打包必须保留 `app/proguard-rules.pro` 里标注「插件 ABI」的那些包不改名;发版前跑 `scripts/check_plugin_abi.sh`。
8. 启停、卸载、升级插件立即生效,不做「请重启」拦截。
9. 停用插件的顺序:同步撤下贡献 → 停它的进程与任务(停止回调在插件作用域取消之前跑)→ 卸载。
10. 工具链的 `id` 是全局的:不同插件声明同一个 `id` 表示同一套工具链,冲突时以先登记的为准。

## 提交前自查(本项目审查里反复出现过的问题)

1. 阻塞调用(文件读写、解压、等待进程、`stop()`)不要放在主线程,也不要留在调用方所在的线程上;该切 `Dispatchers.IO` 就切。
2. 不要用 `runCatching` 吞掉 `CancellationException`。
3. 返回资源的挂起调用(进程、视图、监听):调用方被取消时不能留下没人持有的资源。
4. 共享的 `StateFlow` 集合用 `update {}` 原子更新;同一操作的并发调用不要重复执行;计数在异常与取消路径上要归零。
5. 界面被销毁(旋转、切换深色模式)时:等待中的确认 / 输入 / 选择返回默认值,不抛异常;进行中的工作继续并返回真实结果(弹窗只是观察者)。
6. 先找宿主里现成的东西再写:原子写文件 `atomic_write_string`、安装弹窗 `install_progress_dialog`、图标 `host_icon_registry`、导出 `build_exporter`、弹窗叠加层 `plugin_dialog_overlay`。
7. 记下调用方的协程上下文供以后使用时,去掉它的 Job(`coroutineContext.minusKey(Job)`),之后用独立的 `SupervisorJob` 启动。
8. 超时或取消之后的等待要有上限。
9. 测试要能区分对错:把修复拿掉之后用例应当失败。
10. 需要宿主或运行时的地方通过转交点间接引用(`plugin_ui_navigator_holder`、`plugin_event_bus.dispatcher`、`editor_project_holder`、`editor_file_opener`),不要直接依赖还没有被接上的对象。
11. 正则里的 `{` 和 `}` 一律写成 `\{`、`\}`(量词 `{n,m}` 除外):手机系统用的正则引擎对没转义的花括号直接报语法错误,而电脑上的单元测试发现不了。`regex_literal_syntax_test` 会扫描全部源码,新加的正则不合规会直接让单测失败。

## 新增一类插槽的步骤

1. 在 `modules/plugin-api` 增加需要的服务或数据类型(带默认实现 / 默认值),把 `PluginApi.LEVEL` 加 1,更新接口快照。
2. 在 `modules/plugin-runtime` 的清单模型与 `extension_registry` 里增加对应的声明和 `StateFlow`。
3. 在宿主对应界面从注册表取数并渲染;触发时调用 `plugin_runtime`。
4. 在 `docs/plugins/` 补文档,并在官方示例插件 `examples/plugins-kotlin/demo-everything` 里用上。

## 代码风格

- 新增代码不写注释,靠命名与结构自解释;需要说明的设计写进 `docs/`。
- 不私自新增第三方依赖;版本一律走 `gradle/libs.versions.toml`。
- 界面颜色、圆角只用 `app_theme_provider.colors` 与现有两档圆角(卡片 12dp、控件 8dp、弹窗 16dp);主题色禁止绿色系、紫色系,强调色是现有的 Teal。
- 界面开发先加载 `ui-conventions` 技能;弹窗、下拉、选择器等用现成组件,不手搓。
