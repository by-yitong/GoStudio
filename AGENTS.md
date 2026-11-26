# GoStudio 仓库约定

Android 上的 Go IDE(Kotlin + Jetpack Compose)。本文件是给人和 agent 看的仓库记忆:目录、命名、契约位置和硬规则。

## 构建与测试

```bash
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :app:assembleDebug
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :app:assembleRelease
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :app:testDebugUnitTest
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :modules:plugin-runtime:testDebugUnitTest
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :modules:plugin-api:testDebugUnitTest
bash scripts/check_plugin_abi.sh app/build/outputs/mapping/release/mapping.txt
```

同一个工作目录里同一时间只跑一个 Gradle 构建。不得使用安卓模拟器;需要真机验证时交给用户。

## 目录结构

```
app/                         宿主(App 本体)
  src/main/kotlin/com/jmwl/gostudio/
    plugins/                 插件安装、启停、市场、数据包工具
    plugins/host/            插件服务在宿主侧的实现、事件总线、内置贡献登记
    toolchain/               工具链注册、安装器、环境合并
    runtime/floating_window_manager.kt   悬浮窗(宿主服务 ui.showFloating 的实现)
modules/plugin-api/          插件公开契约:只有接口和数据类
modules/plugin-runtime/      清单解析、注册表、懒激活、崩溃归属
modules/toolchain-runtime/   proot 命令、进程会话
plugins/app-ui/              「App 界面」内置代码插件(产物是插件 zip)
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

`modules/plugin-api` 是对外的插件接口:**只增不改**。改它之前先改设计文档;新增成员必须带默认实现;改完更新 `modules/plugin-api/api/plugin-api.dump`(由接口快照测试比对)。

## 命名

- 宿主与内部模块(`plugin-runtime`、`toolchain-runtime`、`app`):文件名、类名、函数名全小写下划线,如 `plugin_runtime.kt`、`toolchain_installer`。
- `modules/plugin-api` 里的公开类型用 PascalCase,如 `GostudioPlugin`、`PluginContext`。
- 清单 `manifest.json` 的键用驼峰,如 `projectTemplates`。

## 插件平台硬规则

1. 界面只从 `extension_registry` 取插件贡献,不扫描插件目录,不在界面代码里特判某个插件或某个内置功能。
2. 用户没点之前就要显示的东西(菜单项、模板、页签、语言、工具链卡片、设置项)必须是清单里的声明式贡献;代码只在第一次用到时加载。
3. 内置功能(Go 语言、Go 工具链、内置模板、内置命令)以 `builtin` 身份登记到同一个注册表。
4. 插件回调一律是挂起函数,运行在插件自己的单线程作用域里;禁止插件自建线程或常驻静态状态。
5. 插件进程只能通过 `guest_process_session` 启停;停止只影响该会话自己的进程。不得用 `pkill` 之类按名字杀进程的方式处理插件进程。
6. 插件异常不得冒泡到宿主:加载失败或崩溃 → 自动停用该插件;命令或工具出错 → 记日志并提示,不停用。
7. 正式版打包必须保留 `app/proguard-rules.pro` 里标注「插件 ABI」的那些包不改名;发版前跑 `scripts/check_plugin_abi.sh`。
8. 启停、卸载、升级插件立即生效,不做「请重启」拦截。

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
