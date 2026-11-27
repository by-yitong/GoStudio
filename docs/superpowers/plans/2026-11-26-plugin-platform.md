# 插件平台实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把 App 改成「底座 + 插件」:提供插槽与服务,内置功能走同一套注册表,「App 界面」做成内置代码插件,外部开发者可写插件并经 GitHub 市场分发。

**Architecture:** `modules/plugin-api`(公开契约)← `modules/plugin-runtime`(清单解析、注册表、懒激活、崩溃归属)← `app`(宿主服务与各界面接线)。插件 = `manifest.json`(声明式贡献)+ `code.jar`(懒加载的代码)。正式版用 R8 保留规则保证插件依赖的库不改名。

**Tech Stack:** Kotlin 2.3.10、AGP 8.13.0、Compose BOM 2025.10.01、kotlinx-coroutines、DexClassLoader、JUnit4 + Truth。

设计依据(任务卡里只写与该任务有关的部分,细则以设计文档为准):
- 技术设计:`docs/superpowers/specs/2026-11-26-plugin-platform-design.md`(下称「设计 §x」)
- 交互与界面:`docs/superpowers/specs/2026-11-26-plugin-platform-ux.md`(下称「UX §x」)
- 设计稿:`docs/design/plugins/*.html`
- 仓库约定:`AGENTS.md`

## Global Constraints

- 工作目录 `/home/admins/projects/GoStudio-plugin-platform`,分支 `feat/plugin-platform`。不得改动 `/home/admins/projects/GoStudio` 主仓和任何其他 `GoStudio-*` 目录。
- 构建命令前缀:`GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew`。同一时间只跑一个 Gradle 构建。不得使用安卓模拟器。
- 新增代码不写注释(靠命名与结构自解释);需要说明的设计写进 `docs/`。
- 宿主与内部模块的类名、函数名、文件名全小写下划线;`modules/plugin-api` 的公开类型用 PascalCase。
- 不新增第三方依赖;版本一律走 `gradle/libs.versions.toml`。
- `modules/plugin-api` 只增不改;`PluginApi.LEVEL == 1`。
- 插件代码(含内置的「App 界面」插件、官方示例、开发者模板)不得引用图标库 `androidx.compose.material.icons`:它不在正式版保留清单里,引用了会在正式版崩溃。图标一律经 `ui.icon(名字)` 取宿主图标集,或用 `ImageVector.Builder` 写成代码。
- 精确字符串(不得改写):
  - 清单键:`api`、`entry`、`loadAtStartup`、`activationEvents`、`permissions`、`commands`、`menus`、`views`、`tools`、`projectTemplates`、`projectKinds`、`languages`、`toolchains`、`configuration`、`settingsPages`
  - 菜单位置:`editor.more`、`editor.toolbar`、`fileTree.context`、`project.actions`、`tools.page`、`settings.main`
  - 视图容器:`sheet`、`page`、`screen`、`editor.panel`、`editor.output`
  - 事件:`app.started`、`project.opened`、`project.closed`、`file.saved`、`files.changed`、`editor.file.opened`、`editor.file.closed`
  - 工具链分组:`core`、`languageServer`、`development`;设置作用域:`plugin`、`editor`、`project`
  - 内置贡献的 owner:`builtin`
- 插件异常不得冒泡到宿主;插件的进程只经 `guest_process_session` 启停,不得用 `pkill` 处理插件进程。
- 界面颜色与圆角只用 `app_theme_provider.colors` 和现有三档圆角;强调色是现有 Teal,禁止绿色系、紫色系。
- 每个任务结束时:`:app:compileDebugKotlin` 通过、任务涉及的单元测试通过、`git status` 干净(已提交)。提交信息用中文,格式 `feat|fix|docs|chore: 一句话`。
- 单元测试用 JUnit4 + Truth,测试名用反引号中文句子。

---

### Task 1: 契约模块 plugin-api 与运行时模块 plugin-runtime

**目标**:建立公开契约和运行时(清单解析与校验、注册表、懒激活、崩溃归属),全部在 JVM 单元测试里验证。

**Files:**
- Create: `modules/plugin-api/build.gradle.kts`、`modules/plugin-api/src/main/kotlin/com/jmwl/gostudio/pluginapi/*.kt`
- Create: `modules/plugin-api/src/test/kotlin/com/jmwl/gostudio/pluginapi/plugin_api_snapshot_test.kt`、`modules/plugin-api/api/plugin-api.dump`
- Create: `modules/plugin-runtime/build.gradle.kts`、`modules/plugin-runtime/src/main/kotlin/com/jmwl/gostudio/pluginruntime/*.kt`
- Create: `modules/plugin-runtime/src/test/kotlin/com/jmwl/gostudio/pluginruntime/*_test.kt`(含测试用插件夹具)
- Modify: `settings.gradle.kts`(include 两个模块)、`gradle/libs.versions.toml`(缺的别名)

**Interfaces:**
- Produces:设计 §4 的全部公开类型,逐字照抄签名;设计 §5、§5.1 的运行时与注册表类型。
- 模块形态:两个都是 `com.android.library` + `kotlin.android`;plugin-api 另加 `kotlin.compose` 插件,`compileOnly` 依赖 compose BOM 下的 `androidx.compose.runtime:runtime`、`androidx.compose.ui:ui`、`androidx.compose.ui:ui-graphics` 与 `kotlinx-coroutines-core`;plugin-runtime 只 `api(project(":modules:plugin-api"))`。单元测试加 `testImplementation("org.json:json:20240303")`。
- 运行时内部必须提供:`plugin_manifest_parser.parse(json: String): plugin_manifest_v2`、`plugin_manifest_validator.validate(manifest: plugin_manifest_v2, all_template_ids: Set<String>): List<String>`(实现设计 §3.5 的 2–5 条,返回给用户看的原因)、`plugin_code_loader`(接口:`fun load(code_file: File, cache_dir: File): ClassLoader`;默认实现用 `DexClassLoader`,父加载器为宿主类加载器)、`builtin_owner == "builtin"`。
- `plugin_runtime` 的构造函数另有一个带默认值的参数 `code_loader`,并公开设计 §5 列出的四个 `register_*_impl` 方法(宿主实现 `PluginContext` 时转交插件登记的实现);两个模块都启用 `kotlin.compose` 编译器插件(否则 `@Composable` 函数类型在两个模块里的编译产物不一致)。

**实现要求:**
1. 模块代码不得调用 Android 运行时(日志经 `plugin_events_sink` 或注入的输出,保证 JVM 单测可跑)。
2. `sync` 只解析清单和登记贡献,不加载代码。`activate` 用 `Mutex` 保证并发调用只激活一次;类加载器记录在运行时里供崩溃归属使用。
3. `on_uncaught` 的归属判定:沿 cause 链(防环)逐帧尝试 `Class.forName(name, false, loader)`,结果类的 `classLoader === loader` 即命中;命中后 `unload` 并回调 `sink.on_broken`。
4. 命令与工具的异常处理按设计 §5 的 `invoke` / `invoke_tool`。
5. 注册表排序:内置在前,其后按插件名、清单顺序。`menu(location, context)` 按设计 §3.4 的 `when` 规则过滤。
6. `loadAtStartup = true` 的插件在 `sync` 时立即激活;清单 `activationEvents` 里的事件第一次发生时,`dispatch` 先激活再派发。`sync` 发现某个已激活插件的版本或清单内容变了:先 `unload` 再按新清单登记。清单 `api` 大于 `PluginApi.LEVEL` 的插件状态为 `INCOMPATIBLE`,不登记贡献、不能激活。
7. 接口快照测试:反射导出 `com.jmwl.gostudio.pluginapi` 下全部公开类型与成员的一行一条签名文本(含参数与返回值的可空性、参数默认值),排序后与 `api/plugin-api.dump` 逐行比对。
8. 超时与线程(设计 §4.2、§5):`onLoad` 最多 30 秒,事件处理最多 30 秒,`onUnload` 最多 5 秒且在插件自己的线程上执行;工具超时以普通失败返回(不是协程取消)。每个插件一把激活锁;事件向各插件并行派发,一个插件卡住不影响其他插件。
9. 健壮性:`onUnload` 抛异常只记日志,卸载一定走完(状态回到未加载、线程关闭);`onLoad` 期间调用方被取消时只做清理、状态保持 `READY`、把取消继续抛出;激活完成时在锁内复核「仍在列表里、清单没变、没被停用」,不满足就丢弃刚加载的实例并报错。新增 `fun clear_broken(plugin_id: String)`:`BROKEN` 的插件在它被调用之前,`sync` 不会重新登记、不会重新激活、不会重复上报;清单或版本变化时 `sync` 返回前贡献就已经是新清单的(旧实例卸载在后台完成)。
10. 登记规则:命令、工具必须是清单里声明的 id,否则登记时抛异常;视图和事件订阅不受此限。
11. 校验补充(设计 §3.5 第 6 条):未知的视图 `container`、`projectKinds[].actions` 里五个动作之外的键、`delete` 配方缺少 `target`、`toolchains[].env` 的值不是字符串,各返回一条带位置的原因。
12. 契约补充(设计 §3.3、§3.4、§4 已更新):
    - `Ui` 增加 `fun icon(name: String): ImageVector?`(`ImageVector` 来自 `androidx.compose.ui.graphics.vector`)。
    - `Processes` 增加 `fun guestPath(hostPath: String): String?`。
    - 清单 `projectTemplates[].config`(对象,键是点路径,值支持占位符)解析进 `plugin_manifest_v2`,并出现在 `project_template_def` 末尾的新字段 `config: Map<String, String>`(内置登记的 builder 方法 `project_template` 同样增加带默认值 `emptyMap()` 的 `config` 参数)。
13. `sync` 对每份清单调用 `plugin_manifest_validator.validate`(全部模板 id = 这次传入的各清单声明的模板 id 并上注册表里已有的模板 id);有校验原因的插件按「清单解析失败」同样的方式处理(状态、原因文本、只上报一次)。

**验收(必须全部通过的用例):**
- 清单:完整清单解析出全部贡献;未知键被忽略;无 `entry` 的老数据包清单解析后不是代码插件。
- 校验:缺 `api` 或 `entry`、`menus` 引用不存在的命令、`projectKinds` 引用不存在的命令或模板、`settingsPages` 引用不存在的视图,各返回一条明确原因。
- 注册表:内置在前;按插件名排序;`menu` 的 `projectKind`、`fileExtensions`、`fileNames` 条件分别生效,无项目或无文件时带对应条件的项不返回。
- 懒激活:`sync` 后没有任何类被加载;`invoke` 触发激活且再次调用不重复激活;`onLoad` 抛异常后状态为 `BROKEN`、`on_broken` 被调用、贡献被撤下。
- 卸载:`unload` 后贡献消失、`onUnload` 被调用、再 `invoke` 返回失败。
- 即时生效:`loadAtStartup` 的插件在 `sync` 后就是已激活;`activationEvents` 声明的事件先触发激活再到达处理函数;`sync` 传入同 id 的新版本后旧实现被卸载、新贡献生效;`api` 过高的插件状态为 `INCOMPATIBLE` 且注册表里没有它的贡献。
- 崩溃归属:测试插件里 lambda 抛出的异常能归属;宿主类抛出的异常返回 null;异常藏在 cause 链里也能归属。
- 卸载健壮性:`onUnload` 抛异常时卸载仍然完成、状态为未加载、再 `invoke` 失败;`onUnload` 在插件自己的线程上执行(断言线程名);同一插件的回调串行执行。
- 取消:`onLoad` 期间调用方被取消 → 状态保持 `READY`、不调用 `on_broken`。
- 并发:激活过程中被 `sync` 移除、被 `unload`、或清单被换掉 → 加载结果被丢弃,不留线程与实例;一个插件的 `onLoad` 卡住时另一个插件仍能激活;一个事件处理卡住时另一个插件仍收到事件。
- 出错保持:`BROKEN` 的插件 `sync` 后仍是 `BROKEN`、不重复调用 `on_broken`;`clear_broken` 后恢复登记。
- 登记规则:清单外的命令 id、工具 id 登记时抛异常;清单外的视图 id 可以登记。
- 贡献映射:清单里的菜单、项目模板、项目类型、语言、工具链、设置项、设置页都逐项映射进注册表。
- 校验补充:未知 `container`、`actions` 里的未知键、`delete` 缺 `target`、`env` 非字符串,各返回一条带位置的原因。
- 契约补充:清单里的 `projectTemplates[].config` 逐项进入注册表的 `project_template_def.config`;没写 `config` 时是空映射;接口快照包含 `Ui.icon` 与 `Processes.guestPath`。
- 接口快照:测试通过;临时改一个签名后测试失败(改回)。
- 命令:`./gradlew :modules:plugin-api:testDebugUnitTest :modules:plugin-runtime:testDebugUnitTest` 全绿。

---

### Task 2: 进程会话与工具链安装器

**目标**:给插件用的「只影响自己」的进程会话,以及按清单配方执行的工具链安装器,并把工具链对 PATH 与环境变量的贡献合并进现有构建环境。

**Files:**
- Create: `modules/toolchain-runtime/src/main/kotlin/com/jmwl/gostudio/toolchain/runtime/guest_process_runner.kt`
- Create: `app/src/main/kotlin/com/jmwl/gostudio/toolchain/toolchain_installer.kt`、`app/src/main/kotlin/com/jmwl/gostudio/toolchain/toolchain_environment.kt`、`app/src/main/kotlin/com/jmwl/gostudio/toolchain/toolchain_archive_extractor.kt`、`toolchain_detector.kt`、`toolchain_archive_downloader.kt`
- Modify: `app/src/main/kotlin/com/jmwl/gostudio/toolchain/toolchain_runtime_provider.kt`、`modules/toolchain-runtime/src/main/kotlin/com/jmwl/gostudio/toolchain/runtime/proot_shell_runner.kt`(停止方式,见第 8 条)、`app/build.gradle.kts`(加 `implementation(project(":modules:plugin-runtime"))`,为了使用 Task 1 的类型)、`modules/toolchain-runtime/build.gradle.kts`(该模块现在没有测试,按 app 模块的写法加 `testImplementation` 的 junit 与 truth)、`app/src/main/kotlin/com/jmwl/gostudio/toolchain/toolchain_manager.kt`(`project_environment`)
- Test: `modules/toolchain-runtime/src/test/.../guest_command_spec_test.kt`;`app/src/test/kotlin/com/jmwl/gostudio/toolchain/toolchain_archive_extractor_test.kt`、`toolchain_environment_test.kt`

**Interfaces:**
- Consumes:Task 1 的 `toolchain_def`、`toolchain_recipe`、`toolchain_detect_recipe`、`toolchain_log`。
- Produces(包 `com.jmwl.gostudio.toolchain.runtime`):
  ```kotlin
  data class toolchain_environment_snapshot(val path: String, val env: Map<String, String>)
  data class guest_command_spec(val command: String, val working_dir: String? = null, val env: Map<String, String> = emptyMap(), val stdin: Boolean = false, val timeout_millis: Long = 0L)
  data class guest_command_result(val exit_code: Int, val stdout: String, val stderr: String, val timed_out: Boolean)
  class guest_process_session {
      val stdin: java.io.OutputStream?
      val stdout_lines: kotlinx.coroutines.channels.ReceiveChannel<String>
      val stderr_lines: kotlinx.coroutines.channels.ReceiveChannel<String>
      val exit_code: kotlinx.coroutines.flow.StateFlow<Int?>
      fun stop()
      suspend fun await_exit(): Int
  }
  class guest_process_runner(paths: toolchain_runtime_paths, environment: () -> toolchain_environment_snapshot, before_start: () -> Unit = {}) {
      suspend fun run(spec: guest_command_spec): guest_command_result
      suspend fun start(spec: guest_command_spec): guest_process_session
  }
  ```
  `toolchain_runtime_provider.guest_runner(): guest_process_runner`。
- Produces(包 `com.jmwl.gostudio.toolchain`):
  ```kotlin
  object toolchain_contributions {
      fun set_provider(provider: () -> List<toolchain_def>)
      fun all(): List<toolchain_def>
      fun installed(): List<toolchain_def>
  }
  object toolchain_environment {
      fun snapshot(): toolchain_environment_snapshot
      suspend fun refresh()
  }
  object toolchain_detector { suspend fun installed_version(def: toolchain_def): String? }
  object toolchain_installer {
      suspend fun install(def: toolchain_def, log: toolchain_log): Boolean
      suspend fun uninstall(def: toolchain_def, log: toolchain_log): Boolean
  }
  ```
  `toolchain_def.detect_recipe`(`guest_file` / `guest_command`)由 Task 1 提供,本任务只负责按配方求解。

**实现要求:**
1. `guest_process_runner` 复用 `proot_command_builder` 与 `proot_process_runner` 的启动方式(带 `--kill-on-exit`:proot 退出时带走它启动的全部进程)。停止必须可靠地终止这一棵进程树:优先依靠 `--kill-on-exit`,必要时在命令前加 `exec`。标准输出与标准错误各由一个读线程按行送进各自的 `Channel`(缓冲 256 行,`Channel.BUFFERED`);`stdin = true` 时暴露 `process.outputStream`。`stop()` = 关闭 stdin、销毁进程,500ms 后仍存活则强杀;**不调用任何按名字杀进程的函数**。进程退出后两个通道关闭、`exit_code` 更新。每次 `run` / `start` 启动进程前先调用 `before_start`;`toolchain_runtime_provider.guest_runner()` 传入 `{ sandbox_dns.refresh(gostudio_application.instance) }`,与 `proot_manager` 现有做法一致(不刷新的话容器内的网络解析会超时)。
2. `run` 用 `start` 实现:收集两路输出直到退出或超时;超时 `stop()` 并返回 `timed_out = true`。输出是原始行,不加前缀、不去缩进。
3. 已安装的判定统一走 `toolchain_detector.installed_version(def)`(挂起函数):有 `detect_recipe` 时按配方求解——`guest_file`:容器内该文件存在(宿主路径按设计 §3.4 的 `target` 换算规则)则版本取 `def.version`;`guest_command`:在容器内执行,第一个捕获组作为版本;没有配方就调用 `def.detect()`。结果非 null 即已安装。因为 `guest_command` 要起进程,不能在每次起进程时现算:`toolchain_contributions.installed()` 返回的是缓存,由 `toolchain_environment.refresh()` 重新计算(对 `all()` 里每个工具链调用 `toolchain_detector`),`toolchain_installer` 安装或卸载结束后必须调用 `refresh()`。缓存还没算过时(例如刚启动)`installed()` 返回空列表。
   `toolchain_environment.snapshot()`:PATH = 已安装工具链的 `path`(容器内路径,按注册顺序)依次前置 + 基础 PATH;env = 基础环境 + 已安装工具链的 `env`(后者覆盖同名键)。
4. 基础 PATH 与基础环境 = 现有 `toolchain_manager.project_environment` 里组装的那一套(Go 的 GOROOT、GOPATH、GOBIN、GOPROXY、GOSUMDB、GOTOOLCHAIN、CGO_ENABLED 与 PATH)。把这部分抽成 `toolchain_manager.base_environment(): Map<String, String>`(PATH 仍在里面),`project_environment` 与 `toolchain_environment.snapshot()` 都用它。`project_environment` 在基础环境之上并入已安装工具链的 `path` 与 `env`;现有 Go 构建的行为不变(没有安装任何插件工具链时,环境与改造前逐项相同)。
5. `toolchain_archive_extractor.extract(archive: File, target_dir: File, strip_components: Int)`:支持 `.tar.gz`、`.tgz`、`.tar.xz`、`.tar`、`.zip`,用仓库已有的 Apache Commons Compress 与 xz;保留可执行位;解到临时目录成功后原子改名到目标(目标已存在则先删)。防路径穿越。
6. `toolchain_installer.install`:有 `install` 函数就执行它;否则按 `install_recipe`:
   - `archive`:先对 `requires` 里的每个工具链递归 `install`;`asset` 是相对插件目录的路径,插件目录用 `plugin_manager.dir_of(def.owner)` 取;`url` 失败依次试 `mirrors`;下载用 `java.net.HttpURLConnection`(不新增依赖,放在 `toolchain_archive_downloader.kt`,按 Content-Length 报进度,支持断点不需要);`sha256` 必填且不匹配就失败;解到 `target` 对应的宿主目录(换算规则见设计 §3.4:`/home/gostudio/` 开头对应 gostudio 目录,`/home/` 开头对应 home 目录,其余对应 rootfs 内的路径),换算写成独立的纯函数便于单测。
   - `apk`:沿用现有镜像测速与 `apk update && apk add`。
   - `script`:在容器内执行 `command`。
   两种配方执行时都通过 `proot_manager`(与现有安装任务同一条路径,自带 DNS 刷新)。
   `uninstall` 同理:函数 → 配方(`delete` / `apk` / `script`);两者都没有时返回 false 并写日志。
7. `toolchain_contributions` 默认提供空列表(Task 4 接上注册表;启动时调用 `toolchain_environment.refresh()` 也由 Task 4 接)。
8. 停止只影响自己的进程树(设计 §4.1 `processes.start` 行):新增统一的会话停止函数,`guest_process_runner` 与现有的 `proot_shell_runner` 都用它——(a) 关闭 stdin;(b) 对所有带本会话标记的进程(proot 和它启动的进程)发终止信号(`android.system.Os.kill(pid, OsConstants.SIGTERM)`;proot 收到后会带走它启动的全部进程);(c) 最多等 500 毫秒;(d) 仍存活则 `destroyForcibly()`;(e) 按「会话标记」清掉可能残留的本会话进程:每个会话启动时生成随机 id,以环境变量 `GOSTUDIO_SESSION_ID=<id>` 经 `extra_environment` 进入 guest 环境和 proot 的宿主环境;清理时遍历 `/proc/<数字>/environ`,内容含该标记的进程一律 `SIGKILL`(跳过自己的 pid;读不到的跳过)。安卓的 `java.lang.Process` 没有 `pid()`,所以不取进程号、不用反射。正常执行完毕的命令不走停止流程、不扫描 `/proc`。**删除 `proot_shell_runner.kill_build_processes()`(按进程名 `pkill -f go` / `gopls`)**:它会把所有插件进程和 gopls 一起杀掉。现有 Go 构建、取消构建的行为变化只有一点:只终止这次构建自己的进程树,gopls 不再被连带杀掉。
9. 安装与卸载用一个全局 `Mutex` 串行;`guest_file` 命中但清单没写 `version` 时返回空字符串(已安装、版本未知),不能判为未安装;下载的归档已存在且 sha256 相符就复用;`shell_quote` 在本模块只留一份供各处复用。
10. 启动途中被取消与护栏(设计 §4.1、§7.3):`start()` 在进程已经拉起之后,不论调用方是否被取消,都要保证「会话交付给调用方」或「会话被停掉」二者之一(用 `suspendCancellableCoroutine` 交付,取消回调里 `stop()`);`stop()` 里对进程的等待要包在 `runCatching` 里,按标记强制结束的那一步放在 `finally`;`run()` 超时分支里等收集协程要有上限;删除护栏的拒绝名单增加 gostudio 目录下的 `projects`、`plugins`、`plugin-data`、`alpine-rootfs` 目录本身;`visiting` 在递归返回后移除(菱形依赖不能被误判成循环依赖)。

**验收:**
- `guest_command_spec_test`:命令与工作目录的拼装结果(空工作目录回落 `/home`;工作目录、额外环境变量正确进入最终的命令行与环境)。
- `toolchain_archive_extractor_test`:tar.gz 与 zip 正确解出、去掉指定的目录层、可执行位保留、条目路径含 `..` 时抛异常且目标目录不被破坏。
- `toolchain_environment_test`:多个工具链的 path 全部前置且顺序稳定;env 合并时后者覆盖;未在已安装缓存里的工具链不贡献;`refresh()` 之前 `installed()` 为空且 snapshot 等于基础环境。目标路径换算(三种前缀)与 `base_environment` 抽取后与改造前逐项相同,各有用例。
- `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --tests 'com.jmwl.gostudio.toolchain.*' :modules:toolchain-runtime:testDebugUnitTest` 通过。
- `run` 输出很大且带超时:JVM 上用 `sh -c "seq 1 2000"`、超时 5 秒,2 秒内收齐 2000 行且 `timed_out = false`(把进程创建抽成可注入的工厂后在 JVM 上测)。
- `requires` 成环:互相依赖的两个工具链,安装返回 false 并写「循环依赖」日志,不抛异常。
- 删除护栏:`delete` 的目标或归档的 `target` 解析后等于三个根目录之一、或带 `..` 逃出目标时拒绝执行。
- zip 条目没有 unix mode:解出的文件可读(可执行名或 `.sh` 保留可执行位)。
- `guest_file` 命中但没有 `version`:判为已安装、版本为空字符串。
- 会话标记:`/proc` 条目内容的匹配逻辑是纯函数,有单测;全仓 `git grep -n pkill` 在 `app/src/main` 与 `modules/*/src/main` 下没有结果。
- 启动途中取消:JVM 上工厂里先等 300 毫秒再起一个 `sleep 30`,期间取消调用方,进程 1 秒内消失。
- 菱形依赖(A→B、C;B、C→D)不被误判成循环依赖。
- 删除护栏:`/home/gostudio/projects`、`/home/gostudio/plugins`、`/home/gostudio/plugin-data`、`/home/gostudio/alpine-rootfs` 被拒绝。
- `proot_shell_runner` 正常执行完毕时不调用会话停止函数(用可注入的钩子断言调用次数为 0)。

---

### Task 3: 宿主服务

**目标**:实现插件能调用的全部服务(设计 §4.1),不依赖插件管理界面与编辑器接线。

**Files:**
- Create: `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/plugin_*_service.kt`(每个服务一个文件)、`plugin_ui_navigator.kt`、`plugin_event_bus.kt`、`editor_task_store.kt`、`plugin_output_channels.kt`、`host_icon_registry.kt`、`foreground_activity_tracker.kt`、`plugin_dialog_overlay.kt`
- Modify: `app/build.gradle.kts`(加 `:modules:plugin-api` 依赖;`:modules:plugin-runtime` 依赖 Task 2 已加)、`app/src/main/kotlin/com/jmwl/gostudio/activity/terminal_activity.kt` 与 `app/src/main/kotlin/com/jmwl/gostudio/ui/terminal/terminal_panel.kt`(多页签运行)
- Test: `app/src/test/kotlin/com/jmwl/gostudio/plugins/host/*_test.kt`

**Interfaces:**
- Consumes:Task 1 的公开类型;Task 2 的 `guest_process_runner`、`toolchain_installer`、`toolchain_environment`、`toolchain_contributions`。
- Produces(包 `com.jmwl.gostudio.plugins.host`,除标注外):
  ```kotlin
  class plugin_storage_service(dir: File) : Storage
  class plugin_settings_service(plugin_id: String, data_dir: File, defs: List<configuration_def>) : Settings
  class plugin_output_service(plugin_id: String, plugin_name: String) : Output
  class plugin_logger_impl(plugin_id: String) : PluginLogger
  class plugin_clipboard_service(context: Context) : Clipboard
  class plugin_workspace_service(plugin_id: String) : Workspace
  class plugin_process_service(plugin_id: String, runner: guest_process_runner) : Processes
  class plugin_tasks_service(plugin_id: String, plugin_name: String) : Tasks
  class plugin_terminal_service(context: Context) : Terminals
  class plugin_toolchains_service : Toolchains
  class plugin_ui_service(plugin_id: String, context: Context) : Ui

  object plugin_process_registry { suspend fun stop_all_of(plugin_id: String) }
  object plugin_event_bus { suspend fun publish(event: PluginEvent) }
  object plugin_output_channels {
      val channels: StateFlow<List<plugin_output_channel>>
      fun log(plugin_id: String, plugin_name: String, channel: String, line: String, error: Boolean)
  }
  data class plugin_output_channel(val key: String, val plugin_id: String, val plugin_name: String, val name: String, val lines: List<String>)

  object editor_task_store {
      val active: StateFlow<List<editor_task>>
      suspend fun register(spec: TaskSpec, plugin_id: String, plugin_name: String): plugin_task_handle
      suspend fun stop_all_of(plugin_id: String)
      suspend fun stop_all_of_project(project_root: String)
      suspend fun stop_all()
  }
  data class editor_task(val id: Long, val plugin_id: String, val plugin_name: String, val title: String, val project_root: String?, val running: Boolean)
  class plugin_task_handle : TaskHandle

  interface plugin_ui_navigator {
      suspend fun open_sheet(owner: String, view_id: String, title: String?, input: Any?): Any?
      suspend fun open_page(owner: String, view_id: String, input: Any?): Any?
      suspend fun open_screen(owner: String, view_id: String, input: Any?): Any?
      suspend fun open_web(url: String, title: String?)
      fun open_file(file: String, symbol: String?)
      fun show_floating(owner: String, view_id: String, input: Any?): FloatingHandle
  }
  object plugin_ui_navigator_holder { var navigator: plugin_ui_navigator? }
  ```

**实现要求:**
1. 存储:内存缓存 + 互斥锁;读改写整体串行;临时文件 + 改名原子落盘到 `<data_dir>/storage.json`。
2. 设置:按 `defs` 校验键合法;取值先读 `<data_dir>/settings.json`,没有则返回默认值;`scope = project` 的键在未 `forProject` 时抛 `IllegalStateException`;`forProject` 读写 `<项目>/.gostudio/plugins/<插件id>/settings.json`;`changes(key)` 用 `MutableSharedFlow` 发射。
3. 输出通道:每通道最多保留 1000 行;通道按「插件 id / 通道名」唯一。
4. 工作区:文件读写规范化路径后必须仍在项目根内;`config(project)` 直接读写 `<项目>/.gostudio/.gostudio-project.json` 的 JSON 树,点路径取值与设值,`save()` 原子写回。用 Gson 的 `JsonParser` 直接操作 JSON 树(现有 `project_manager` 也用 Gson 写这个文件,但它的配置数据类是私有的,不要反序列化成它);`save()` 必须保留别的键和插件写入的未知字段,只改动被设置过的路径。
5. 进程:每次 `start` 都登记到 `plugin_process_registry`,退出后自动移除;`stop_all_of(plugin_id)` 停掉该插件全部会话。`run` 的默认超时 0(不限)。
6. 任务:`tasks.start` 登记到 `editor_task_store`,`stop` 协程取消与 `finish` 都会让任务离开列表;`stop_all_of*` 先调用插件给的 `stop`,10 秒后仍未结束则强制移除并取消。任务句柄的 `log` / `error` 写入输出区(经 `plugin_output_channels` 的 `tasks` 通道,带插件名前缀)。
7. 终端:当前 `terminal_activity` 只支持单条命令。分支 `feat/web-projects` 里已经写好了「一次打开多个命令页签」的实现,移植过来:用 `git show feat/web-projects:app/src/main/kotlin/com/jmwl/gostudio/activity/terminal_activity.kt` 查看,配套改动用 `git diff 502e43c...feat/web-projects -- app/src/main/kotlin/com/jmwl/gostudio/ui/terminal/` 找(只读查看,不要 checkout 那个分支,不要进别的目录)。原有单命令调用的行为保持不变。
8. 工具链:`states` 用 `toolchain_contributions.all()` 与 `toolchain_contributions.installed()`(已安装缓存,Task 2 提供)算出,安装期间该工具链状态为 `INSTALLING`。`ensureInstalled`:已安装直接返回 true;未安装时在当前前台 Activity 上显示进度弹窗(与现有 `install_progress_dialog` 同款的界面:标题、进度、日志),执行 `toolchain_installer.install` 并等它结束;成功返回 true,失败或用户关闭弹窗返回 false。
9. 界面服务:新建 `foreground_activity_tracker`(用 `Application.registerActivityLifecycleCallbacks` 记录当前前台 Activity,在 `plugin_host.init` 里注册)。`toast` / `confirm` / `prompt` / `choose` / `withProgress` 显示在当前前台 Activity 上(没有前台 Activity 时 `confirm` 返回 false、`prompt` / `choose` 返回 null、`withProgress` 仍然执行);弹窗、选择列表用 Material3 / 现有组件,不手搓。导航类方法转给 `plugin_ui_navigator_holder.navigator`(为空时返回 null 并记日志);`saveToDownloads` 复用现有的 `com.jmwl.gostudio.runtime.build_exporter.export_to_downloads(context, file, name, subdir)`(它已经处理了 Android 10 的 `MediaStore` 与旧系统的直接写文件,不要重写);`installApk` 照 `update/app_updater.kt` 里安装更新包的做法:先判断 `canRequestPackageInstalls`,没有权限就引导用户去系统设置,再用 FileProvider(`${applicationId}.file_provider`)的 URI 发 `ACTION_VIEW`;`share` 用同一个 FileProvider 的 URI 发 `ACTION_SEND`。
   弹窗的实现方式:新建 `plugin_dialog_overlay.kt`,在前台 Activity 的内容视图上叠加一个 `ComposeView`(包在宿主根主题 `app_theme_provider { }` 里),用 Material3 的 `AlertDialog`、`ModalBottomSheet` 与进度弹窗渲染;关闭时移除视图并完成那次挂起调用。同一时间只显示一个弹窗,后来的排队。
10. 事件总线:`publish` 转给运行时的 `dispatch`;运行时未初始化时直接返回。
11. 图标(设计 §3.4):`host_icon_registry` 用 `when` 直接引用的方式登记「宿主图标集」(名字 → `ImageVector`),提供 `fun icon(name: String): ImageVector?` 与 `val names: Set<String>`;`plugin_ui_service.icon(name)` 从这里取,大小写不敏感,找不到返回 null。图标集包含现有 `editor_chrome.kt` 里 `plugin_tool_icon` 白名单的全部名字,再加上:Add、AddBox、AccountTree、ArrowBack、ArrowDropDown、ArrowForward、Build、BugReport、Check、CheckCircle、ChevronLeft、ChevronRight、Clear、Close、Code、ContentCopy、ContentCut、ContentPaste、Create、Dashboard、DateRange、Delete、Done、Download、DragHandle、Edit、Email、ErrorOutline、ExpandLess、ExpandMore、Extension、FileCopy、Folder、FolderOpen、Fullscreen、FullscreenExit、Home、Info、KeyboardArrowDown、KeyboardArrowLeft、KeyboardArrowRight、KeyboardArrowUp、List、Lock、Menu、MoreVert、MoreHoriz、OpenInNew、Pause、PlayArrow、Refresh、RemoveRedEye、Save、Search、Send、Settings、Share、Sort、Star、Stop、Storage、Sync、Terminal、TouchApp、Undo、Redo、Upload、Visibility、VisibilityOff、Warning、Tune、Flag、History、Layers、Link、Palette、PushPin、Schedule、SelectAll、TextFields、ViewList、Widgets。某个名字在当前版本的图标库里解析不到,就把它从集合里去掉并在报告里列出(不要为此新增依赖或改版本)。
12. 线程(设计 §4.1、§4.2):`toast` 切到主线程显示;工具链安装的全部阻塞工作(下载、校验、解压)在 `Dispatchers.IO`;`withProgress` 传入的代码块在调用方协程里执行,弹窗只是观察进度(进度经 `StateFlow` 喂给界面),等待期间不占用「同一时间只显示一个弹窗」的排队锁,所以代码块里可以再调用别的界面服务。
13. 界面被销毁(切换深色模式、旋转等)时:`confirm` / `prompt` / `choose` 返回 false / null;`withProgress` 与安装流程继续执行并正常返回结果。
14. 契约补齐:输出行带错误标记(`plugin_output_channel` 的行改成带 `error: Boolean` 的数据类);`ToolchainState.installedVersion` 用实际探测到的版本(给 `toolchain_contributions` 加一个只读访问器 `installed_version_of(def): String?`);任务停止回调在插件的作用域上执行——`Tasks.start` 被调用时记下调用方的协程上下文,`stop_all_of*` 用它启动 `stop` 并等待,插件作用域已取消时直接强制结束(启动与等待做成可注入的钩子)。
15. `choose` 的选项列表可滚动。安装进度的弹窗直接用现有的 `install_progress_dialog`(放在叠加层里),不要另写一份。
16. 安装流程的执行方式:实际工作(安装器)在调用方协程里跑,日志与进度写进共享的 `StateFlow`;叠加层里的 `install_progress_dialog` 只做观察(传给它的 `task` 只是收集这些日志 / 进度并等待结果)。「后台」按钮 = 收起弹窗、安装继续。
18. 停止流程的两个小点:启动 `stop` 之后检查 Job 是否存活(调度器已关闭时 `launch` 不抛异常而是返回已取消的 Job,要按「无法启动」处理并记日志,不要空等);超时取消后等待 `join` 最多 1 秒。
19. 工具链安装的并发与体验(主 agent 定):`ensureInstalled` 对同一个工具链串行——第二个调用等第一个装完,然后发现已安装就直接返回 true,不重复安装;`installing` 集合用原子更新(按工具链计数),先结束的那个不能把另一个还在用的键摘掉;没有前台 Activity 时**静默安装**(不显示弹窗)并返回真实结果,不再直接返回 false。
20. 进度弹窗的投递:用带取消回调的 `continuation.resume(handle) { handle.close() }`,避免取消恰好落在「判断活跃」与「记录句柄」之间时留下关不掉的弹窗;安装日志用 `log_lines.update { it + line }` 追加。
17. 任务停止回调的上下文:`Tasks.start` 被调用时记下 `coroutineContext.minusKey(Job)`(保留插件的单线程调度器等,不要带上那次调用所在协程的 Job),停止时用独立的 `SupervisorJob` 在这个上下文里启动 `stop`——这样登记任务的协程早已结束时 `stop` 仍会被调用,`stop` 协程也不会挂在登记协程上。超时取消后等待 `join`,最多 1 秒。

**验收:**
- 存储:并发 8 线程各写 25 个键全部落盘;文件损坏时写入被放弃、文件保持原样。
- 设置:默认值、设值持久化、非法键抛异常、`scope = project` 的键未指定项目时抛异常、`changes` 发射。
- 工作区:`..` 逃逸被拒;`config` 点路径读写并落盘。
- 输出通道:超过 1000 行只保留最后 1000 行;通道唯一。
- 任务:登记与移除;`stop_all_of_plugin` 触发插件的 `stop`;超时强制移除;`stop` 经注进来的钩子在调用方作用域上执行;**登记任务的协程已经结束之后,`stop_all_of_plugin` 仍然调用 `stop`**。
- 进度弹窗:调用方在弹窗显示之前被取消时,不留下关不掉的弹窗,之后的 `withProgress` 仍能正常显示。
- 界面在弹窗显示到一半时被销毁:`confirm` / `prompt` / `choose` 返回 false / null(不抛异常);安装流程继续并返回真实结果。
- 设置:`set("retries", 3)` 之后 `get` 读回整数(不是 3.0);`forProject` 视图读写插件级键时回落到插件级文件。
- 工作区:项目配置文件损坏时 `set` / `save` 抛 `IllegalStateException`、文件保持原样;`writeFile` 的目标是已存在的目录时返回 false 且目录不被删;符号链接指向项目外时读写被拒。
- 输出通道:用 `error` 写入的行带错误标记。
- `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --tests 'com.jmwl.gostudio.plugins.host.*'` 通过。

---

### Task 4: 宿主引导

**目标**:把运行时接进 App:启停即生效、安装来源与出错记录、内置代码插件释放、崩溃归属接线、插件上下文的创建。

**Files:**
- Create: `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/plugin_host.kt`、`plugin_context_factory_impl.kt`、`builtin_code_plugins.kt`
- Modify: `app/src/main/kotlin/com/jmwl/gostudio/plugins/plugin_manager.kt`、`plugin_manifest.kt`、`gostudio_application.kt`、`app/src/main/kotlin/com/jmwl/gostudio/activity/crash/crash_activity.kt`
- Test: `app/src/test/kotlin/com/jmwl/gostudio/plugins/plugin_manager_v2_test.kt`、`builtin_code_plugins_test.kt`

**Interfaces:**
- Consumes:Task 1 的 `plugin_runtime` 与注册表;Task 2 的 `toolchain_contributions`;Task 3 的全部服务。
- Produces:
  ```kotlin
  // com.jmwl.gostudio.plugins.host
  object plugin_host {
      val runtime: plugin_runtime
      val scope: CoroutineScope
      fun init(context: Context)
      fun sync()
      suspend fun reload(plugin_id: String)
      suspend fun reload_all()
  }
  // com.jmwl.gostudio.plugins
  enum class plugin_install_source { BUILTIN, MARKET, LOCAL }
  data class plugin_broken_record(val reason: String, val at: Long, val version: String)
  // plugin_manager 新增:
  fun set_source(id: String, source: plugin_install_source)
  fun source_of(id: String): plugin_install_source
  fun record_broken(id: String, reason: String)
  fun clear_broken(id: String)
  fun broken_of(id: String): plugin_broken_record?
  fun enabled_code_plugins(): List<plugin_source>
  fun install_reject_reasons(manifest_json: String, dir: File): List<String>
  // com.jmwl.gostudio.plugins.host
  object builtin_code_plugins { fun release(context: Context) }
  ```

**实现要求:**
1. `plugin_host.init`:创建运行时 `plugin_runtime(plugin_dirs(plugins_dir, data_dir, cache_dir), plugin_context_factory_impl(…), sink, CoroutineScope(SupervisorJob() + Dispatchers.Default))`(目录见设计 §3.2:`plugins_dir` 沿用现有插件目录,`data_dir = <filesDir>/home/gostudio/plugin-data`,`cache_dir = <cacheDir>/plugins`);调用 `builtin_code_plugins.release`,然后 `sync()`。`sync()` = `runtime.sync(plugin_manager.enabled_code_plugins())`。
   `sink` 的两个回调:`on_user_error` → 写宿主日志 + 提示「插件「X」出错:原因」;`on_broken` → 写宿主日志 + `plugin_manager.record_broken` + `plugin_manager.set_enabled(id, false)` + 提示「插件「X」出错,已停用」。两个回调都必须包在 `runCatching` 里(它们可能在崩溃处理的线程上被调用)。
   `init` 里给 Task 3 留下的转交点赋值:`plugin_event_bus.dispatcher = runtime::dispatch`、`foreground_activity_tracker.register(context.applicationContext)`(`plugin_ui_navigator_holder.navigator` 由 Task 5 赋值)。
   `init` 末尾:在宿主作用域里异步执行 `toolchain_environment.refresh()` 与 `plugin_event_bus.publish(PluginEvent(PluginEvents.APP_STARTED, null, emptyMap()))`。
2. 上下文工厂:插件的作用域由运行时创建(每个插件一个单线程执行器),经 `plugin_context_factory.create(loaded, scope)` 传进来;宿主实现把 Task 3 的服务接上(存储目录 `<data_dir>/<id>`),`PluginContext.scope` 就是传入的这个 scope,不要再自己建。
3. `plugin_manager`:
   - 安装(ZIP、目录、市场三条路径都走 `install` / `install_from_directory`)在现有校验之后增加设计 §3.5:对代码插件调用 `install_reject_reasons`(清单解析 + 引用完整性 + `code.jar` 存在且含 `classes*.dex` + `api` 不超过 `PluginApi.LEVEL`)。
   - `set_enabled(true)`:该插件有出错记录(`broken_of(id) != null`)时先 `runtime.clear_broken(id)`、`clear_broken(id)`;运行时状态为 `INCOMPATIBLE` 的插件不允许开启(返回 false);然后 `sync()`。
   - `set_enabled(false)` / `uninstall`:`set_enabled`、`uninstall` 是现有的同步函数(界面直接调用)。做法分两段。同步段:改启用状态或删目录、`runtime.withdraw(id)`(立即撤下贡献,界面入口马上消失)、`discover()`、`notify_changed()`。异步段(宿主作用域里按顺序执行):`plugin_process_registry.stop_all_of(id)` → `editor_task_store.stop_all_of(id)`(停止回调要在插件的作用域取消之前跑)→ `runtime.unload(id)` → `sync()`。卸载同时删除数据目录与出错记录。
   - 为此在 `modules/plugin-runtime` 的 `plugin_runtime` 增加公开方法 `fun withdraw(plugin_id: String)`:同步撤下该插件的全部贡献(相当于调用注册表的 `remove`),不卸载实例、不改状态;之后 `unload` / `sync` 的行为不变。补一个用例:`withdraw` 后注册表里没有它的贡献、插件仍是已加载、`unload` 后正常。
   - 安装或更新代码插件(`install` / `install_from_directory` 成功且清单有 `entry`):调用 `plugin_host.reload(id)`——先 `runtime.unload(id)` 再 `sync()`,保证同版本重新导入也能换上新代码。
   - 来源:市场安装成功后 `set_source(id, MARKET)` 并自动启用;本地导入 `set_source(id, LOCAL)`;内置为 `BUILTIN`。来源与出错记录写 `plugins/state.json`,原子写入。
   - 启动时发现 `api` 超过宿主等级的代码插件,状态显示为不兼容、开关不可用。
4. `builtin_code_plugins.release`:遍历 `assets/plugins-code/*.zip`,文件名即插件 id;内置标记记录版本;版本不同就解压覆盖安装目录(数据目录不动),保证其启用。
5. `gostudio_application.onCreate`:在 `plugin_manager` 初始化与内置数据包释放之后调用 `plugin_host.init(this)`;`setup_uncaught_exception_handler` 的处理器第一步 `runCatching { plugin_host.runtime.on_uncaught(error) }`,把返回的插件 id 传给崩溃页(新 extra;`crash_activity` 在堆栈上方显示一行「可能由插件「X」引起,已自动停用」)。
6. `toolchain_contributions.set_provider { plugin_host.toolchain_defs() }`:`toolchain_defs()` = 注册表里全部工具链按 `id` 去重后的列表(内置优先,其后按注册顺序;同一个 `id` 的定义与先登记的不一致时以先登记的为准,并记一条日志)。工具链的安装器与 `ensureInstalled(id)` 都按这个全局 `id` 查找。
7. `plugin_host` 未初始化时任何调用都安全返回(供单元测试与预览)。
8. 开工前顺手修两条 Task 3 遗留的小问题(都在 `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/` 与它的测试里):`editor_task_store.kt` 里启动 `stop` 之后的存活检查从 `!job.isActive` 改成 `job.isCancelled`(秒完成的 `stop` 不应被记成「调度器已拒绝任务」);`app/src/test/.../plugin_toolchains_service_test.kt` 在 `setUp` 里覆写了 `toolchain_contributions` 的 provider、`toolchain_installer.paths_provider`、`plugin_dir_of`,要保存旧值并在 `@After` 里还原(避免影响同一 JVM 里后面的测试)。
9. 运行时 `sync` 的复活规则(审查严重 1;允许本任务修改 `modules/plugin-runtime` 的 `plugin_runtime.sync` 并补用例):条目存在、状态为「未加载」(DISABLED)、清单与版本都没变、且不是 `BROKEN` 时,视为需要重新登记——贡献重新登记、状态回到 `READY`。也就是说「已卸载但仍在启用列表里」的插件,每次 `sync` 都会恢复成可用,不需要用户关一次再开。
10. `reload(id)` / `reload_all()` 复用 `disable_async` 的流程:停进程 → 停任务 → 卸载 → `sync`(升级按「停用 + 启用」处理,旧实例的进程与任务都要停)。
11. `plugin_host.sync()`:在宿主作用域里先等所有未完成的收尾任务(`disable_async` 返回的 Job)结束,再调用 `runtime.sync`;不阻塞调用方。这样别的插件出错、用户切换别的插件时,不会抢先卸载一个停止回调还在跑的插件。
12. `plugin_host.init`:先 `sync()` 一次(已安装的插件立即可用);内置代码插件的释放与随后的 `sync()` 放到宿主作用域里在 `Dispatchers.IO` 上做;读 zip 里的清单用 `java.util.zip.ZipFile`(不要用 `ZipInputStream` 把整个包扫一遍)。释放失败时不要 `set_enabled(true)`、不要记「已释放」。
13. 安装校验先用现有的宽松解析结果判断:清单没有 `entry` 就直接返回空,不跑严格解析(老的数据包插件行为完全不变——它的清单里可能有严格解析不接受的值,例如 `"min_app_version": "104"`)。
14. `plugin_manager` 里改状态的操作(`set_enabled`、`save_enabled_state`、`discover`、`uninstall`、state.json 的读写)加同一把锁,保证从非主线程调用(出错回调、崩溃处理的线程)也安全;`save_state` 在锁内写文件;`uninstall` 同时清掉 state.json 里的来源。
15. 删除本轮新增代码里的注释(仓库规则:新增代码不写注释,靠命名自解释)。
16. `plugin_host.reset()` 要复位 `code_loader_factory`;`scope` 未初始化时不要凭空创建一个并缓存。
17. 工具链重复 id 的日志只在首次发现时记一次;崩溃页显示插件名称而不是插件 id。
18. `init` 的收尾:内置释放之后的同步必须先于 `app.started` 事件——尾部代码块里用 `join_teardowns(); sync_now()`,不要用发完就返回的 `sync()`;`join_teardowns` 循环等到没有未完成的收尾任务为止(等的过程中可能有新的收尾任务进来)。
19. 内置代码插件:把「已释放的插件版本 + 当时 App 的 versionCode」记进 state.json;相同时启动不碰 zip(不拷贝到缓存目录);从 zip 里取清单时优先取根目录的 `manifest.json`。
20. 运行时 `unload` 对 `BROKEN` 的条目保留出错状态(不改成未加载、不清错误),避免被 `sync` 的复活分支绕过「出错后冻结」;补用例。`init` 收尾代码块加一个只给测试用的内部钩子,用来断言它在注入的执行器线程上执行(任务卡第 12 条的可测写法)。

**验收:**
- `install_reject_reasons`:合法代码插件返回空;缺 `code.jar`、`api` 过高、引用不存在的命令各返回一条原因;老数据包清单返回空。
- 内置代码插件:首次释放后目录存在且启用;同版本不重复释放;版本升高后覆盖且数据目录保留。
- 出错记录:`record_broken` 后 `broken_of` 能读回、`clear_broken` 清除;`state.json` 损坏时按空处理。
- 启用 / 停用 / 卸载后运行时里的贡献与状态随之变化(用运行时的测试夹具插件验证)。
- `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` 全量通过;`:modules:plugin-runtime:testDebugUnitTest` 通过。
- 同版本重新导入(只换 `code.jar`)后:插件仍是就绪状态、贡献仍在、执行的是新代码。
- 「重新加载全部插件」后:所有已启用插件仍是就绪状态、贡献仍在。
- 停用后立刻重新启用,等收尾任务跑完:仍是就绪状态、贡献仍在。
- 内置代码插件首次释放(装好运行时之后走 `release`):等异步任务都结束后状态为 `READY`。
- 升级(`reload`)会停掉旧实例的进程与任务。
- 老数据包清单(含严格解析不接受的值,例如 `"min_app_version": "104"`)仍能正常安装。
- 从非主线程调用 `set_enabled(false)` 的同时主线程在开关别的插件:不抛异常、两边状态都正确落盘。
- `init` 里内置代码插件的释放与解压不在主线程执行(用可注入的执行器断言,或说明如何在真机上验证)。

---

### Task 16: 插件开发模板、打包任务与冒烟插件

> 执行顺序:紧接 Task 4 之后、Task 5 之前。提前做的原因:真机上要验证「插件代码能不能在 App 里加载」,得先有一个能装进 App 的插件包。

**目标**:外部开发者有一套不依赖本仓库其他模块、一条命令就能打出插件包的模板;用这个模板产出一个最小的冒烟插件,供真机验证。

**Files:**
- Create: `modules/plugin-api` 构建脚本里新增任务 `exportSdk`(或 `modules/plugin-api/export_sdk.gradle.kts`)
- Create: `examples/plugins-kotlin/template/**`(独立 Gradle 工程:`settings.gradle.kts`、`build.gradle.kts`、`gradle/libs.versions.toml`、`libs/plugin-api.jar`(由 `exportSdk` 生成,不入库)、`gradle/wrapper/*`、`.gitignore`、`plugin/manifest.json`、`src/main/kotlin/.../smoke_plugin.kt`、`plugin-assets/`)
- Modify: `AGENTS.md`(写明「先跑 `:modules:plugin-api:exportSdk` 再构建插件」)

**Interfaces:**
- Consumes:`modules/plugin-api`(导出 jar)。
- Produces:Gradle 任务 `:modules:plugin-api:exportSdk`(把模块的 `classes.jar` 复制为 `examples/plugins-kotlin/template/libs/plugin-api.jar`);模板工程任务 `buildPlugin` → `dist/<id>-<版本>.zip`。

**实现要求:**
1. 模板工程不依赖本仓库的其他模块:`compileOnly(files("libs/plugin-api.jar"))`;Kotlin、Compose、coroutines 的版本在模板自带的 `libs.versions.toml` 里锁定为与宿主相同的值(2.3.10、2025.10.01、1.10.2);插件模块 release 不开混淆。
2. `buildPlugin` 任务:release 编译 → d8 出 `code.jar`(`--min-api 26 --release`,全部 `classes*.dex`)→ 与 `plugin/manifest.json`、`plugin-assets/` 压成 `<id>-<版本>.zip`。构建时做四项校验:清单合法(模板是独立工程,校验用 `org.json` 实现「必填字段 + `menus` / `actions` / `settingsPages` 引用完整」这些规则,不依赖本仓库模块)、入口类在 dex 里且实现 `GostudioPlugin`、没有把保留清单里的库打进 dex、dex 里没有对图标库 `androidx/compose/material/icons/` 的引用——有就失败并提示「用 ui.icon(名字) 或把图标写成代码」。
3. 模板里的冒烟插件(id `com.gostudio.smoke`,`loadAtStartup: true`):`onLoad` 把下面几项各写进自己的键值存储一个键:`loaded = 1`、`app_version`(宿主版本名)、`api_level`、`plugin_dir_exists`(自己的安装目录是否存在)、`assets_dir_exists`;再登记一个命令 `smoke`(执行时写 `storage.set("smoke_command", "ok")`)和一个视图 `smoke-view`(`sheet` 容器,显示一行文字)。这些值用于真机上验证整条加载链路。
   `onLoad` 里还要在自己的作用域里(`scope.launch`)做下面两件事,结果各写一个键,供真机上验证进程链路:(a)`processes.run(ProcessSpec(command = "echo gostudio-smoke"))`,把 `exitCode` 与 `stdout` 分别写进 `run_exit`、`run_out`;(b)`processes.start(ProcessSpec(command = "sh -c 'sleep 600'"))`,2 秒后调用返回句柄的 `stop()`,再等 1 秒,把 `exitCode.value` 写进 `process_stop_exit`(取不到写 `none`),把句柄两路输出通道是否已结束写成 `process_channels_closed`。真机验证时用 `adb shell run-as <调试版包名> ps` 在 `stop()` 前后各看一次,确认 `sleep 600` 进程已消失、别的进程不受影响。
4. 在本机跑通模板的 `./gradlew buildPlugin`,确认 zip 结构正确(`manifest.json`、`code.jar`、`assets/`——`plugin-assets/` 是源码目录名,打包时映射为包内的 `assets/`)。
5. `libs/plugin-api.jar` 不入库(`.gitignore`);`AGENTS.md` 里写明构建步骤。

6. 依赖打包规则(主 agent 定;替代上一轮的「实现依赖一律禁止」):插件可以正常使用第三方库——`implementation` 声明的依赖及其传递依赖随插件打包。做法:把 `releaseRuntimeClasspath` 里每个依赖的 `.class` 解出来(`.jar` 直接用;`.aar` 先解出其中的 `classes.jar`),和本模块的 class 一起喂给 d8(排除本模块的 `R` 类);**排除**与宿主保留清单(设计 §9.2,按逐个子包,不是 `androidx` / `kotlin` 整包)前缀匹配的类——这些由宿主在运行时提供,打进插件包反而会和宿主里的那份冲突。dex 多于一个时按 `classes.dex`、`classes2.dex`… 放进 `code.jar`。
7. 校验随之调整:校验 3「保留清单里的类不得出现在 dex 的类定义里」现在真正有意义;校验 5「引用了但没定义的类型」的「宿主已提供」集合 = `android.jar` 里的全部类(直接从 `android.jar` 的类条目生成,不要猜包名——它还含 `org.json`、`org.xml`、`org.w3c.dom`、`org.xmlpull`、`org.apache` 等平台类)+ 保留清单的子包前缀;**删掉**「runtime classpath 非空即失败」这条检查,README 改成说明「宿主已提供的库(见保留清单)用 compileOnly;其他库正常写成 implementation,会随插件打包」。
8. 冒烟插件的通道检查:先把两路通道读空(`tryReceive()` 循环到返回 closed 或 failure 为止),再判断 `isClosedForReceive`;并记录读到的行数与第一行内容(`process_out_lines`、`process_err_lines`、`process_err_first`)——用来在真机上判断宿主在 `stop()` 之后是否关闭了通道。
9. 构建验证(命令与输出写进报告,验证完把临时代码去掉):①临时加一个缓存里有的第三方 jar 作为 `implementation` 并用到它 → 构建成功、dex 里出现该库的类;②把 `androidx.compose.runtime:runtime` 之类宿主已提供的库临时写成 `implementation` → 构建成功,且 dex 里没有这些库的类定义;③代码里用到 `org.json.JSONObject` → 构建成功,不再误报;④`compileOnly(files("libs/demo-lib.jar"))` 并引用其中一个 dex 里没有的类 → 校验 5 失败并列出类型名(做一个只含一个类的小 jar 即可)。
**验收:**
- `:modules:plugin-api:exportSdk` 生成的 jar 存在。
- 模板的 `./gradlew buildPlugin` 成功;zip 结构正确;`code.jar` 里没有 `kotlin/`、`kotlinx/coroutines/`、`androidx/compose/`、`com/jmwl/gostudio/pluginapi/`、`androidx/compose/material/icons/` 开头的类。
- 四项校验各做过一次「故意出错 → 构建失败并给出提示」,把命令与输出写进报告。
- `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` 仍通过(本任务不改 App 代码)。

- 第三方依赖随插件打包、宿主库不重复打包、`org.json` 不误报、未定义引用会报错:四项构建验证的命令与输出已写进报告,模板里没有留下验证用的临时代码。

---

### Task 5: 界面容器与导航

**目标**:实现 `plugin_ui_navigator`——底部弹层、整页、全屏界面、悬浮窗四种容器的承载与打开,网页预览,打开文件并定位。(侧边栏页签与输出区页签两种容器由 Task 6 接线;插件列表、详情等管理界面由 Task 15 做。)

**Files:**
- Create: `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/main_plugin_navigator.kt`、`plugin_view_host.kt`、`plugin_view_transfers.kt`、`builtin_web_view.kt`、`plugin_floating_host.kt`、`editor_file_opener.kt`
- Create: `app/src/main/kotlin/com/jmwl/gostudio/activity/plugin_screen_activity.kt`、`app/src/main/kotlin/com/jmwl/gostudio/ui/screens/main/plugin_page_screen.kt`
- Modify: `app/src/main/kotlin/com/jmwl/gostudio/ui/screens/main/main_navigation.kt`(只加 `plugin_page/{token}` 路由与导航器的绑定 / 解绑,别的页面由 Task 15 再改)、`app/src/main/AndroidManifest.xml`、`app/src/main/kotlin/com/jmwl/gostudio/activity/editor_activity.kt`(只加「按 extra 打开文件并定位」这一处,以及给 `editor_file_opener` 登记回调;别的不要动——Task 6 还会大改这个文件)
- Test: `app/src/test/kotlin/com/jmwl/gostudio/plugins/host/plugin_view_transfers_test.kt`、`editor_file_opener_test.kt`

**Interfaces:**
- Consumes:Task 3 的 `plugin_ui_navigator`、`plugin_ui_navigator_holder`、`plugin_dialog_overlay`;Task 4 的 `plugin_host`(运行时的 `registry` / `resolve_view` / `states`)。
- Produces(包 `com.jmwl.gostudio.plugins.host`):
  ```kotlin
  object main_plugin_navigator : plugin_ui_navigator {
      fun bind(nav_controller: NavController, scope: CoroutineScope)
      fun unbind()
  }
  @Composable fun plugin_view_host(owner: String, view_id: String, scope: UiScope, on_unavailable: () -> Unit)
  object plugin_view_transfers {
      fun put(value: Any?): String
      fun take(token: String): Any?
      fun await_result(token: String): CompletableDeferred<Any?>
      fun complete_result(token: String, result: Any?)
  }
  object editor_file_opener {
      fun register(handler: (file: String, symbol: String?) -> Unit)
      fun unregister()
      fun open(project: ProjectHandle?, file: String, symbol: String?)
  }
  fun locate_symbol(text: String, symbol: String): Int
  fun line_column_of(text: String, offset: Int): Pair<Int, Int>
  ```

**实现要求:**
1. 界面依据 UX §7、设计 §3.4、§7.5。开工先加载 `ui-conventions` 技能。
2. 容器:`sheet` 用 `ModalBottomSheet`(标题 + 可滚动内容);`page` 用主界面导航的新路由 `plugin_page/{token}`(共享轴转场,层级 2);`screen` 用新 Activity `plugin_screen_activity`(内容是 `plugin_view_host`,带返回按钮和标题;清单属性见设计 §7.5:继承 `AppCompatActivity`,`exported=false`、`windowSoftInputMode=adjustResize`、主题 `@style/Theme.GoStudio.MaterialSharedAxis`、`configChanges="orientation|screenSize|keyboardHidden"`);所有容器(弹层、整页、全屏、悬浮窗)都把插件内容包在宿主根主题里(设计 §7.5),让 `MaterialTheme.colorScheme` 在插件界面里可用。
3. `plugin_view_host`:先显示加载态,`resolve_view` 成功后渲染;插件没有登记这个视图时显示一行「该插件没有提供此界面」并调用 `on_unavailable`;组合期间抛出的异常不用接(交给崩溃归属)。视图从注册表里消失时(插件被停用或出错),所在容器自动关闭:弹层关闭、整页返回、全屏界面结束。
4. 参数与返回值经 `plugin_view_transfers` 传递(路由和 Intent 只带 token)。`open_screen` 在 Activity 关闭时拿到 `UiScope.close(result)` 的值。
   `open_sheet` 显示在当前前台 Activity 上(复用 Task 3 的叠加层机制 `plugin_dialog_overlay`),不依赖主界面的导航控制器,所以在编辑器里也能用。
   `open_page` 用的是主界面的导航控制器。调用时如果前台是编辑器或别的全屏界面(编辑器是独立 Activity,盖在主界面上面),要先把主界面带回前台(Intent 到 `main_activity`,`FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_SINGLE_TOP`),等导航控制器绑定后推入插件页面;用一个「待打开的页面」队列实现,`bind` 时把队列里的页面依次推入。
5. 网页预览:登记一个内置视图 `builtin/web`(`screen` 容器,`AndroidView` 承载 WebView;JavaScript 开启、支持缩放;标题栏带地址与刷新、返回),`open_web` 打开它。
6. 悬浮窗:新建通用的 `plugin_floating_host.kt` 实现 `show_floating`——用 `WindowManager` 显示一个包在宿主根主题里的 `ComposeView`(内容是 `plugin_view_host`,带可拖动的标题栏和关闭按钮);没有悬浮窗权限时用前台 Activity 引导授权(参照 `runtime/floating_window_manager.kt` 里 `request_permission()` 的做法),拿不到就返回已关闭的句柄。现有的 `floating_window_manager.kt` 是「App 界面」专用的(按 XML 布局加载、按 JSON 协议通信),它会被整个迁进那个插件,不要复用它。
7. 打开文件 `open_file(file, symbol)`:编辑器是用 `Intent` 的 `project_name`、`project_path` 两个 extra 启动的(`main_activity.open_editor`),定位文件的现成函数是 `editor_activity` 里私有的 `open_file_at(file_path, line, column)`。做法:前台已经是编辑器 → 调用编辑器登记在 `editor_file_opener` 里的回调打开并定位;否则 → 启动编辑器并带上新的两个 extra `open_file_path`、`open_file_symbol`,编辑器加载完后处理它们(参照 `pending_auto_tidy` 的「先记下、界面就绪后再执行」写法)。项目路径取 `editor_project_holder.current`;没有项目时只提示「没有打开的项目」。
8. `locate_symbol(text, symbol)` 是纯函数,返回 `symbol` 在文本里第一个被当作声明名的位置的字符偏移,找不到返回 -1:依次尝试 `fun <symbol>`、`func <symbol>`、`class <symbol>`、`def <symbol>`、`<symbol> =` / `<symbol>:` 后面跟函数、`<symbol>(` 的函数定义形式;都不中就找第一处把 `symbol` 当完整单词出现的位置;再没有返回 -1。`line_column_of` 把偏移换算成从 0 开始的(行, 列)。
9. `main_plugin_navigator` 在 `main_navigation` 进入时 `bind`、离开时 `unbind`;`plugin_ui_navigator_holder.navigator` 在 `main_navigation` 里赋值为 `main_plugin_navigator`(Task 4 不负责这一项)。`editor_file_opener.register` / `unregister` 在 `editor_activity` 创建 / 销毁时调用。

**验收:**
- `plugin_view_transfers`:存取一次后清空;结果等待能被完成;未知 token 取不到值。
- `editor_file_opener_test`:`locate_symbol` 对 `fun foo(`、`func foo(`、`class Foo`、`def foo(`、`val foo = {`、`fun foo(`(没有,只有注释里出现)等各种文本的定位结果;完整单词匹配(`foo` 不匹配 `foobar`);找不到返回 -1;`line_column_of` 对多行文本(含空行、中文)的换算。
- `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` 通过。
- 人工走查(不截图,对照 UX §7 与设计 §7.5,自查后写进报告):弹层、整页、全屏三种容器在主界面与编辑器里各能打开并正确关闭;全屏界面里返回键可用;弹层内容过长可滚动;网页预览能打开一个本地地址;没有悬浮窗权限时的引导。

---

### Task 15: 插件管理界面(列表、详情、日志、市场详情、开发者入口)

> 执行顺序:紧接 Task 5 之后、Task 6 之前。

**目标**:重做插件列表页、详情页、日志页,新增市场详情页与开发者入口;从市场安装后直接启用、立即可用。

**Files:**
- Create: `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/plugin_card_model.kt`
- Create: `app/src/main/kotlin/com/jmwl/gostudio/ui/screens/main/plugin_detail_screen.kt`、`plugin_log_screen.kt`、`plugin_market_detail_screen.kt`、`ui/dialogs/main/plugin_more_menu.kt`、`ui/components/plugin_settings_fields.kt`
- Modify: `ui/screens/main/plugins_screen.kt`、`plugin_market_screen.kt`、`ui/screens/main/main_navigation.kt`(新增路由 `plugin_detail/{id}`、`plugin_log/{id}`、`plugin_market_detail/{id}`,层级见 UX §2)、`plugins/plugin_marketplace.kt`
- Test: `app/src/test/kotlin/com/jmwl/gostudio/plugins/host/plugin_card_model_test.kt`

**Interfaces:**
- Consumes:Task 4 的 `plugin_host`(`status_of(id)`、`reload_all()`、`runtime.states` / `runtime.registry`)、`plugin_manager` 新增方法(`set_source`、`source_of`、`broken_of`、`set_enabled`(重新启用时内部自动清除出错记录)、`uninstall`、`install`、`install_from_directory`、`plugin_install_source`);Task 3 的 `plugin_output_channels`、`plugin_settings_service`、`plugin_dialog_overlay`;Task 5 的 `main_plugin_navigator` 与 `plugin_view_transfers`(插件的自定义设置页经 `open_page` 打开);运行时的 `registry` / `states`。
- Produces(包 `com.jmwl.gostudio.plugins.host`):
  ```kotlin
  data class plugin_card_model(
      val id: String, val name: String, val version: String, val author: String, val description: String,
      val source: plugin_install_source, val enabled: Boolean, val broken: plugin_broken_record?,
      val incompatible: Boolean, val contributions: Map<String, Int>
  )
  object plugin_card_models { fun all(): List<plugin_card_model> }
  ```
  另:`@Composable fun plugin_settings_fields(plugin_id: String, defs: List<configuration_def>, settings: Settings, on_changed: () -> Unit = {})`(包 `com.jmwl.gostudio.ui.components`)——布尔 → 开关;字符串 → 输入框;数字 → 数字输入;单选 → chips,超过 6 项用底部弹层;改动即时保存。Task 9 在别处复用它。

**实现要求:**
1. 界面依据 UX §2–§5、§8、§10、§11 与设计稿 `docs/design/plugins/plugin-list.html`、`plugin-detail.html`。开工先加载 `ui-conventions` 技能。
2. 插件列表页(UX §3):六种状态卡片(已启用、已停用、出错已停用、版本不兼容、内置、本地导入);顶栏只留「浏览市场」和一个溢出按钮;溢出菜单是底部弹层,含从 ZIP 导入、从文件夹导入(开发模式)、查看插件日志(先选插件)、重新加载全部插件(调用 `plugin_host.reload_all()`);空状态是图标 + 「暂无插件」+「浏览插件市场」按钮。停用的卡片不置灰。出错的卡片显示「运行出错,已自动停用」和「重新启用」(`clear_broken` + `set_enabled(true)`)。
3. 详情页(UX §4,路由 `plugin_detail/{id}`):头部、描述、**固定显示的权限声明卡**(清单的 `permissions` 非空时列出对应能力,否则显示通用声明)、按类型分组的功能清单(命令、界面、工具、项目模板、项目类型、语言、工具链、设置项、AI 技能——来自运行时注册表与 `plugin_instance` 的 skills / tools)、设置区(用 `plugin_settings_fields` 渲染该插件 `scope = plugin` 的声明式设置项,读写用 `plugin_settings_service`;有 `settingsPages` 时显示「插件设置 >」入口,经 `open_page` 打开)、出错详情(原因、时间、查看日志)、底部操作(启用或停用、卸载;内置插件没有卸载)。
4. 日志页(UX §10,路由 `plugin_log/{id}`):等宽只读,最新在上,数据来自两处——该插件的输出通道(`plugin_output_channels`,错误行用错误色),以及宿主日志文件里标签为 `plugin/<id>` 的行(文件在 `<cacheDir>/logs/log_yyyy-MM-dd_HH.txt`,是现有 `logger_manager` 的写法;只读最近两个小时段的文件,不要扫描全部日志)。
5. 市场(UX §5):`plugin_marketplace.install` 里调用 `plugin_manager.install(context, stream, plugin_install_source.MARKET)`(传了 MARKET 才会「装完即启用」;Task 4 已加这个参数,默认是 LOCAL);解析索引条目新增的可选字段 `kind`(`"code"` | `"data"`,缺省 `data`)与 `api`;新增市场详情页(路由 `plugin_market_detail/{id}`,复用详情页的只读形态 + 安装按钮);安装成功后启用并提示「已安装 xx,已启用」;`api` 高于 `PluginApi.LEVEL` 或 `min_app_version` 过高时安装按钮禁用并写「需要更新 App」;下载与安装经 `install_progress_dialog`。
6. `plugin_card_models.all()` 汇总 `plugin_manager.all()`、`source_of`、`broken_of` 与运行时状态(`INCOMPATIBLE` → 不兼容);`contributions` 是各类贡献的数量(键用中文名:命令、界面、工具、项目模板、语言、工具链、设置项、AI 技能)。状态判定写成纯函数以便单测。
7. 本地导入成功后的提示:「已安装 xx(默认停用),在详情里确认后启用」。

**验收:**
- `plugin_card_model`:六种状态(启用、停用、出错、不兼容、内置、本地导入)的判定;贡献数量统计正确。
- `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` 通过。
- 人工走查(不截图,对照设计稿与 UX 文档,自查后写进报告):列表页六种状态的卡片、溢出菜单、空状态;详情页的权限声明、功能清单、设置区、出错详情;日志页;市场详情页的安装 / 禁用两种状态。

---

### Task 6: 编辑器扩展接线

**目标**:编辑器的菜单、工具栏、文件树长按菜单、运行按钮旁的动作列表改为从注册表渲染;接上侧边栏页签与输出区页签两种容器;工具弹窗通用化;输出通道显示;发布编辑器事件。

**Files:**
- Create: `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/builtin_editor_commands.kt`、`editor_action_dispatcher.kt`、`editor_plugin_events.kt`
- Create: `app/src/main/kotlin/com/jmwl/gostudio/ui/screens/editor/editor_plugin_menus.kt`、`editor_plugin_views.kt`
- Modify: `ui/screens/editor/editor_chrome.kt`、`editor_screen.kt`、`editor_sidebar.kt`、`editor_output_panel.kt`、`activity/editor_activity.kt`、`ui/dialogs/editor/editor_tool_dialog.kt`、`modules/project-file-tree/src/main/kotlin/com/jmwl/gostudio/ui/dialogs/editor/editor_file_tree_dialogs.kt`(及调用它的地方)、`plugins/plugin_manager.kt`(工具弹窗状态文件)
- 代码位置(开工时核对行号):`editor_chrome.kt` 的 `editor_top_bar`(约 278 行起)——工具栏图标按钮约 342–367 行、「更多」菜单项约 400–454 行、`plugin_tool_icon` 在 264 行(只有 5 个图标的白名单);`editor_output_panel.kt` 的页签枚举 `editor_output_tab`(约 54 行,`Output`「构建输出」与 `Log`「IDE 日志」)与 `editor_output_panel_state`(约 75 行);侧边栏选中状态 `selected_tool` 只在 `editor_screen.kt`(约 173、250、256 行)里,改成字符串键后 `editor_sidebar_tool` 枚举可以删掉;工具列表与工具弹窗的调用在 `editor_screen.kt`(约 198–201、633 行)。
- `modules/project-file-tree` 是独立模块,**不得依赖** `plugin-runtime` 或 `app`:`editor_file_tree_action_sheet` 的「追加动作」参数用该模块自己声明的小数据类(标题、图标、点击回调),由 app 层从注册表填入。
- Test: `app/src/test/kotlin/com/jmwl/gostudio/plugins/host/editor_action_dispatcher_test.kt`、`ui/dialogs/editor/tool_dialog_state_test.kt`

**Interfaces:**
- Consumes:Task 5 的 `plugin_view_host`、`main_plugin_navigator`;Task 3 的 `editor_task_store`、`plugin_output_channels`、`plugin_event_bus`、`host_icon_registry`、`editor_project_holder`;运行时的 `registry` / `invoke` / `invoke_tool`。
- Produces(包 `com.jmwl.gostudio.plugins.host`):
  ```kotlin
  object editor_action_dispatcher {
      fun attach(host: suspend (String, CommandArgs) -> Unit)
      fun detach()
      suspend fun run(key: String, args: CommandArgs)
  }
  object builtin_editor_commands { fun register() }
  object editor_plugin_events {
      fun project_opened(project: ProjectHandle)
      fun project_closed(project: ProjectHandle)
      fun file_saved(project: ProjectHandle, file: String)
      fun files_changed(project: ProjectHandle, files: List<String>)
      fun file_opened(project: ProjectHandle, file: String)
      fun file_closed(project: ProjectHandle, file: String)
  }
  suspend fun run_menu_command(def: command_def, args: CommandArgs)
  fun tool_dialog_state_file(plugin_id: String, tool_id: String): File
  ```

**实现要求:**
1. 内置命令(UX §8、设计 §11):把「更多」菜单里现有的每一项(构建、测试、tidy、打包、生成控件声明、项目配置等,以代码现状为准)和工具栏上依赖条件的按钮登记为 `builtin` 命令 + 菜单,处理函数统一转发到 `editor_action_dispatcher`;`editor_activity` 在创建时 `attach` 自己的实现、销毁时 `detach`。`builtin_editor_commands.register()` 在 `plugin_host.init` 里调用。原有针对 App 界面的菜单项这一步先保持原样(Task 12 删除)。
2. 菜单渲染统一走一个函数:入参 `location` 与 `menu_context`,出参是待显示的命令列表;点击执行 `run_menu_command`。菜单项、工具栏按钮、工具的图标一律用 Task 3 的 `host_icon_registry.icon(name)`,解析不到用默认图标;删掉 `editor_chrome.kt` 里只有 5 个图标的 `plugin_tool_icon`。四个位置都接上:`editor.more`、`editor.toolbar`、`fileTree.context`、`project.actions`。宿主项在前、插件项在后,不加角标。`fileTree.context` 需要给 `editor_file_tree_action_sheet` 增加「追加动作」参数,由 app 层从注册表填入。
3. 侧边栏页签:把 `editor_sidebar_tool` 枚举驱动的页签改成「内置页签 + 注册表里容器为 `editor.panel` 的视图」(每插件最多 2 个,超出按 `page` 处理),追加在「终端」之后;选中状态用字符串键;内容用 `plugin_view_host`,`UiScope.project` 是当前项目。
4. 输出区:容器为 `editor.output` 的视图作为新页签追加在最后(每插件最多 2 个)。日志面板里合并显示插件输出通道的行,每行带「插件名 / 通道名」前缀;插件被停用后这些行保留到面板清空。
5. 运行按钮:当前项目有活动任务时显示停止,点击执行 `editor_task_store.stop_all_of_project`;现有 Go 构建的停止行为不变。
6. 工具弹窗:标题用工具名;输入框占位文字「输入内容…」;按钮「运行」;按 `tool_def.fields` 渲染选项并把取值(字符串,开关转 `true` / `false`)传给处理函数;结果显示与复制不变;错误显示原因。工具列表 = 数据包工具(现状)+ 注册表工具,都排在「更多」菜单。
7. 工具弹窗的上次输入与选项改存到独立文件 `plugin_manager` 插件目录下的 `tool-state/<插件id>__<工具id>.json`,不再写 `config.json`;首次读取时兼容 `config.json` 里的旧值。这是修复「工具弹窗覆盖掉插件存储」的缺陷,数据包工具同样受益。
8. 事件(UX 无关,设计 §7.4):在 `editor_activity` 对应位置调用 `editor_plugin_events`,内部经 `plugin_event_bus.publish` 发出;`files.changed` 用现有文件监听的防抖结果。编辑器打开项目时把 Task 3 新增的转交点 `editor_project_holder.current` 设为当前项目(`ProjectHandle(root, name, kind)`),关闭时清空;`project.opened` / `project.closed` 就在这两处发布。
9. 编辑器里的菜单上下文:`project_kind` 来自当前项目的类型(Task 7 之前先传项目配置里的 `template`),`file` 是当前文件或被长按的文件。

10. 内置贡献登记改成「合并」(任务 5 的实现者发现的问题):`extension_registry.add_builtin(owner, build)` 现在是把该 owner 的整桶贡献替换掉——任务 5 已经用 `add_builtin("builtin")` 登记了网页预览视图,本任务、Task 7、Task 8、Task 9 还会各自登记内置命令、模板、语言、工具链,后登记的会把先登记的冲掉。请把 `modules/plugin-runtime` 的 `add_builtin` 改成:同一个 owner 再登记时**合并**进已有的桶(同一种类里 id 相同的覆盖,其余追加),`remove_builtin(owner)` 行为不变;补用例(两次登记不同种类的贡献都在;同种类同 id 后者覆盖;`remove_builtin` 后再登记是干净的)。这是本任务对运行时模块允许的改动。
**验收:**
- `editor_action_dispatcher`:attach 后 run 能到达宿主;detach 后 run 不抛异常。
- 工具状态文件:读写互不干扰;旧 `config.json` 的值能读出一次且不再写回 `config.json`。
- 编译通过;现有全部单元测试通过。

---

### Task 7: 项目模板与项目类型

**目标**:新建项目弹窗与创建流程改为注册表驱动;项目类型决定运行按钮与动作列表;内置模板与默认 `go` 类型以 `builtin` 登记。

**Files:**
- Create: `app/src/main/kotlin/com/jmwl/gostudio/project/project_template_engine.kt`、`project_kind_resolver.kt`
- Create: `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/builtin_project_contributions.kt`
- Modify: `project/project_manager.kt`、`ui/dialogs/main/new_project_dialog.kt`、`ui/screens/main/main_navigation.kt` 与 `main_activity.kt`(创建项目的调用链)、`ui/screens/editor/editor_chrome.kt`、`activity/editor_activity.kt`、`ui/screens/main/main_screen.kt`
- Test: `app/src/test/kotlin/com/jmwl/gostudio/project/project_template_engine_test.kt`、`project_kind_resolver_test.kt`

**Interfaces:**
- Consumes:运行时的 `registry.project_templates` / `project_kinds` / `invoke`;Task 2 的 `guest_process_runner`;Task 6 的 `run_menu_command`。
- Produces(包 `com.jmwl.gostudio.project`):
  ```kotlin
  data class template_render_result(val created_files: Int, val after_create_ok: Boolean, val message: String? = null)
  object project_template_engine {
      fun render_values(project_name: String, def: project_template_def, field_values: Map<String, String>): Map<String, String>
      suspend fun create(project_dir: File, def: project_template_def, values: Map<String, String>,
                         factory: (suspend (File, Map<String, String>) -> Unit)?, log: (String) -> Unit): template_render_result
      fun validate_fields(def: project_template_def, values: Map<String, String>): Map<String, String>
  }
  object project_kind_resolver { fun resolve(project_dir: File, config_template: String?): project_kind_def }
  ```
  包 `com.jmwl.gostudio.plugins.host`:`object builtin_project_contributions { fun register() }`。

**实现要求:**
1. 拷目录:整目录拷贝到项目根;文件名和 1MB 以内的 UTF-8 文本文件内容里替换占位符 `{{projectName}}` 与各字段 id 的 `{{<id>}}`;二进制文件原样拷贝。`def.config` 的每个键值(值先做占位符替换)按点路径写进项目配置,与 `template` 一起落盘。
2. `after_create` 命令在项目根依次执行(环境含全部已安装工具链);任一失败则 `after_create_ok = false` 并带原因,项目保留。
3. 字段校验:`required` 非空、`pattern` 匹配、`select` 的值在选项内;返回「字段 id → 原因」。
4. 内置贡献:hello、cli、database、gin、gorm 五个模板用现有生成函数登记(生成内容逐字不变,含 `go.mod`);`http`、`http-request`、`webapi` 这三个代码里有、弹窗里没有的模板同样登记但标为不显示(给 `project_template_def` 的内置登记加一个 `hidden` 参数,不出现在弹窗、仍能被 `projectKinds.template` 引用);默认类型 `go`(无动作)。
5. `project_manager.create_project`:不再按 `template_id` 分支,改为查注册表 → 内置 factory 或目录模板 → 写项目配置(`template` = 模板 id,`app` 段为空)。App 界面模板这一步先保持现状(Task 11、Task 12 迁移):在注册表里临时登记一个指向现有生成函数的内置模板,保证弹窗与创建流程统一走注册表。这个临时模板照旧写项目的 `app` 段(`app.app_name`、`app.package_name`,默认值规则与现有 `create_project` 相同),行为不变;弹窗里它的两个字段(应用名称、包名)改用声明式字段表达。
6. 新建项目弹窗(UX §8、设计稿 `new-project-dialog.html`):模板网格全部来自注册表(隐藏的除外),插件模板排在内置之后;第二步按 `fields` 渲染(文本、单选 chips、开关;单选超过 6 项用底部弹层选择);校验不通过不能创建;选了插件模板时在「已选择模板」下方显示一行「由插件 xx 提供」。
7. 项目类型判定按设计 §3.4 的顺序。
8. 运行按钮与动作列表(设计 §7.1、UX 相关部分):类型有 `run` 则点击执行该命令,否则保持现状;类型既不是 `go`、又没有声明 `run` 时,不显示运行按钮和构建按钮;类型声明了其他动作或 `project.actions` 有菜单项时,在运行按钮旁显示下拉入口(顺序:run 之外的动作在前、菜单贡献在后),每一项执行对应命令。
9. 项目列表的图标按项目类型的 `icon` 解析;解析不到用默认图标。
10. 编辑器里菜单上下文的 `project_kind` 改为取 `project_kind_resolver` 判定出的类型 id(Task 6 里临时传的 `template` 换掉)。
11. 没有 `go.mod` 的项目也要能被识别和打开(否则纯前端这类项目类型做不成):`project_manager` 里「列出项目」「校验项目(`require_gostudio_project_info`)」「保存项目配置」三处,以及最近项目的过滤,改成目录下有 `go.mod` **或**有 `.gostudio/.gostudio-project.json` 即可;没有 `go.mod` 的项目 `go_version` 记为空串;`migrate_legacy_project_config` 只对有 `go.mod` 的目录做。导入与克隆流程保持不变(它们仍要求有 `go.mod`)。

**验收:**
- `project_template_engine_test`:占位符出现在文件名与内容里都会被替换;二进制文件不被改动;`after_create` 失败时结果带原因。
- `project_kind_resolver_test`:`template` 命中优先于标记文件;只有标记文件全部存在才命中;都不命中返回 `go`。
- 五个内置模板创建出的项目文件与改造前逐字一致(用现有生成函数的输出直接比对)。
- 没有 `go.mod`、只有 `.gostudio/.gostudio-project.json` 的目录:能被识别为项目、能读出配置、能出现在最近项目里;有 `go.mod` 的项目行为不变。
- 编译通过;现有全部单元测试通过。

---

### Task 8: 语言支持

**目标**:语法高亮、注释符、语言服务改为由注册表驱动;Go 语言以 `builtin` 登记;插件可以带语法文件与语言服务。

**Files:**
- Create: `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/language_registry_host.kt`、`builtin_language_contributions.kt`
- Create: `app/src/main/kotlin/com/jmwl/gostudio/lsp/guest_lsp_project.kt`(通用语言服务的装配与连接)、`language_lsp_manager.kt`(按语言分派,每个项目一个实例)
- Modify: `gostudio_application.kt`(`get_language_scope_name`、`init_textmate`)、`activity/editor_activity.kt`(`apply_textmate_language` 与语言服务装配)、`editor_path_helpers.kt`(`is_go_file` 的各处使用)、`modules/editor-core` 的注释符辅助
- Test: `app/src/test/kotlin/com/jmwl/gostudio/plugins/host/language_registry_host_test.kt`、`app/src/test/kotlin/com/jmwl/gostudio/lsp/language_lsp_manager_test.kt`

**Interfaces:**
- Consumes:运行时的 `registry.languages`(含 `language_def`、`lsp_spec`)。
- Produces(包 `com.jmwl.gostudio.plugins.host`):
  ```kotlin
  object language_registry_host {
      fun install_all()
      fun language_for(file_name: String): language_def?
      fun scope_name_for(file_name: String): String?
      fun line_comment_for(file_name: String): String?
      fun block_comment_for(file_name: String): List<String>?
  }
  object builtin_language_contributions { fun register() }
  ```
  语言服务的装配全部在 app 层,`language_def` 与 `modules/plugin-runtime` 都不用改(`lsp_spec` 已经带上 `extensions`、`command_provider`、`initialization_options`、`requires_toolchain`)。另产出(包 `com.jmwl.gostudio.lsp`):
  ```kotlin
  interface lsp_project_handle {
      suspend fun connect(file: File, editor: CodeEditor): Boolean
      fun close_file(file: File)
      fun dispose()
  }
  object language_lsp_manager {
      fun register_builtin_factory(language_id: String, factory: (project_dir: File) -> lsp_project_handle)
      suspend fun connect(file: File, editor: CodeEditor): Boolean
      fun close_file(file: File)
      fun dispose_project(project_dir: File)
  }
  ```
  `language_lsp_manager` 按「语言 id + 项目目录」各持有一个实例:内置语言用登记的工厂(Go 用它接现有的 `gopls_lsp_project`),其他语言用通用装配 `guest_lsp_project`。

**实现要求:**
1. 语言匹配(设计 §7.2):先 `file_names` 精确匹配,再 `extensions` 小写匹配;都不命中返回 null,编辑器按纯文本处理(不再默认当成 Go)。
2. 语法文件:向 TextMate 的 `FileProviderRegistry` 登记一个按插件目录解析文件的 `FileResolver`;语言登记时加载 `grammar`(可带 `configuration`);语言被撤下时其 scope 不再返回(已打开的文件在重开后变为纯文本)。
3. 注释符:切换行注释、块注释按 `line_comment_for` / `block_comment_for` 取;没有的语言不提供切换。
4. 通用装配 `guest_lsp_project(project_dir, language_id, lsp_spec, disabled_features)`:仿照现有的 `modules/gopls-lsp/.../gopls_lsp_project.kt`(每个项目一个 `LspProject`,每个打开的文件一个 `LspEditor`,`wrapperLanguage` 保留 TextMate 高亮,语言服务只管补全 / 诊断 / 跳转 / 格式化这些语义能力)。连接提供者用 `sora-editor-lsp` 现有的 `CustomLanguageServerDefinition` 与 `StreamConnectionProvider`:按 `lsp_spec.command_provider()` 用 `proot_process_runner.start` 在容器内起进程(环境含全部已安装工具链),停止用 Task 2 的会话停止函数(`stop_guest_session`);`lsp_spec.extensions` 里每个扩展名一个定义;`initialization_options` 原样作为初始化参数。`requires_toolchain` 未安装时不启动(`connect` 返回 false)。`disabled_features` 由现有编辑器设置算出(与 gopls 现在的算法相同),所以「补全 / 悬浮 / 格式化」等开关对所有语言服务一样生效。
5. Go 的登记:语法文件用现有 `textmate` 资产;注释符 `//` 与 `/* */`;语言服务通过 `language_lsp_manager.register_builtin_factory("go") { project_dir -> … }` 接现有的 `gopls_lsp_project`(错误面板、悬浮翻译、跳转定义保持原样);清单里的 `lsp` 字段对内置语言可以不填。
6. 编辑器接线:`editor_activity` 里原来直接持有 `gopls_project` 的地方,统一改为调用 `language_lsp_manager.connect(file, editor)` / `close_file(file)` / `dispose_project(project_dir)`;Go 专属的悬浮翻译、跳转定义、错误面板数据保持原样,以「这个文件的语言 id 是 go」为条件。
7. 清理特判:决定「这个文件有没有语言支持 / 要不要启动语言服务 / 格式化」的地方改为问 `language_registry_host`;`is_go_file` 只保留给确实只有 Go 才适用的逻辑(例如 go.mod 触发的模块刷新)。
8. `language_registry_host.install_all()` 在 `plugin_host.init` 里调用,并订阅 `registry.languages` 的变化。

**验收:**
- `language_registry_host_test`:`file_names` 优先于 `extensions`;扩展名大小写不敏感;未登记的扩展名返回 null;撤下语言后不再命中。
- `language_lsp_manager`:按文件找到语言并分派到对应工厂(Go → 内置工厂,其他 → 通用装配);同一种语言在同一个项目里只建一个实例;文件关闭后对应编辑器被移除;项目关闭后实例被释放;没有语言服务的语言返回 false。工厂与装配都可注入,用假的验证。
- 编译通过;现有全部单元测试通过。

---
### Task 9: 工具链界面与声明式设置

**目标**:工具页的工具链卡片全部来自注册表并支持安装 / 更新 / 卸载;内置工具链以 `builtin` 登记;声明式设置在插件详情、设置页、编辑器设置、项目配置里渲染。

**Files:**
- Create: `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/builtin_toolchain_contributions.kt`、`toolchain_status_store.kt`(`ui/components/plugin_settings_fields.kt` 由 Task 15 创建,本任务复用)
- Modify: `ui/screens/main/main_tools_screen.kt`、`main_navigation.kt` 与 `main_navigation_state.kt`、`main_activity.kt`(安装任务的触发方式)、`ui/screens/main/main_settings_screen.kt`、`ui/screens/editor/editor_settings_screen.kt` 及 `editor_settings_options.kt`、编辑器的项目配置弹窗、`plugins/host/plugin_toolchains_service.kt`(Task 3 创建)
- Test: `app/src/test/kotlin/com/jmwl/gostudio/plugins/host/toolchain_status_store_test.kt`

**Interfaces:**
- Consumes:运行时的 `registry.toolchains`、`registry.configurations`、`registry.settings_pages`;Task 2 的 `toolchain_installer`;Task 3 的 `plugin_toolchains_service`。
- Produces(包 `com.jmwl.gostudio.plugins.host`):
  ```kotlin
  object builtin_toolchain_contributions { fun register() }
  object toolchain_status_store {
      val states: StateFlow<List<toolchain_state>>
      suspend fun install(id: String, on_log: (String) -> Unit, on_progress: (Int) -> Unit): Boolean
      suspend fun uninstall(id: String, on_log: (String) -> Unit): Boolean
      fun refresh()
  }
  data class toolchain_state(val id: String, val status: ToolchainStatus, val installed_version: String?)
  @Composable fun plugin_settings_fields(plugin_id: String, defs: List<configuration_def>, settings: Settings, on_changed: () -> Unit = {})
  ```

**实现要求:**
1. 内置工具链登记(UX §9、设计 §7.3):go(`core`)、gopls(`languageServer`)、git(`core`)、gcc 与 garble(`development`),安装与卸载函数调用现有 `toolchain_install_tasks.kt` 里的函数;版本取现有探测逻辑。
2. 状态:`toolchain_status_store.refresh()` 对注册表里每个工具链调用 `detect`;`install` / `uninstall` 期间状态为 `INSTALLING`,结束后刷新;安装或卸载结束后还要调用 `plugin_toolchains_state.refresh()`(Task 3 的对象级共享状态),让插件看到的工具链状态跟着更新。
3. 工具页:三个分组保持现有形态,卡片全部来自注册表(按 `category` 分组);每张卡的状态徽章带版本;按钮逻辑按 UX §9(未安装 → 安装;已安装且有更新 → 更新 + 卸载;已安装无更新 → 卸载);冷启动、状态还没刷新完成时不显示「未安装」和「安装」按钮,刷新完成后按真实状态显示;安装走现有进度弹窗与可最小化的后台任务;卸载前居中确认,文案说明依赖它的插件会无法运行。现有的「自定义安装」入口保持不变。
4. 缺工具链时的引导(UX §9):`ensureInstalled` 发现未安装时,先用底部弹层说明「需要 xx」并提供「安装」,用户同意后走进度界面,安装完成返回 true;取消返回 false。
5. 声明式设置的渲染组件 `plugin_settings_fields`(Task 15 已创建):布尔 → 开关;字符串 → 输入框;数字 → 数字输入;单选 → chips(超过 6 项用底部弹层)。改动即时保存。发现它不够用时可以改它,但详情页(Task 15)的用法不能坏。
6. 两处新落点(插件详情页里 `scope = plugin` 的设置 Task 15 已做):「编辑器设置」页新增「插件」分组,列出已启用插件里 `scope = editor` 的设置项;编辑器的「项目配置」弹窗新增「插件」分组,列出当前项目类型所属插件里 `scope = project` 的设置项(经 `settings.forProject`)。
7. 「设置」首页:存在带设置或设置页的已启用插件时显示「插件」分组,每个插件一张入口卡,点进插件详情页(`settings.main` 的菜单贡献按 Task 9 第 9 条显示在同一分组)。
8. `builtin_toolchain_contributions.register()` 在 `plugin_host.init` 里调用。
9. 另外两个菜单位位接上渲染(复用 Task 6 的菜单渲染函数,没有上下文):`tools.page` 的命令显示为工具页「插件」分组里的卡片(存在时才显示分组标题);`settings.main` 的命令显示为「设置」首页「插件」分组里的卡片。点击执行对应命令。

**验收:**
- `toolchain_status_store_test`:探测结果与状态映射;安装中状态;失败后回到未安装。
- 编译通过;现有全部单元测试通过。

---

### Task 10: 正式版保护

**目标**:正式版打包保留插件依赖的库;发版时自动检查。

**Files:**
- Modify: `app/proguard-rules.pro`、`.github/workflows/release.yml`
- Create: `scripts/check_plugin_abi.sh`、`scripts/check_plugin_abi_test.sh`(用构造的映射文件自测)
- Modify: `README.md`(「插件系统」一节改写)

**Interfaces:**
- Consumes:设计 §9.2 的保留清单。
- Produces:`scripts/check_plugin_abi.sh <mapping.txt> [<apk>]`,退出码 0 表示通过。第二个参数可选,给了就对 APK 里的 dex 做类存在性检查(用 Android SDK build-tools 里的 `dexdump`;找不到工具就跳过这部分并打印提示)。

**实现要求:**
1. 保留规则(原样写入,放在文件末尾,上方用一行 `# ===== 插件 ABI:以下包不得改名、裁剪、内联改签名(改这里必须同步 docs/plugins/compatibility.md)=====` 标出):
   ```
   -keep class com.jmwl.gostudio.pluginapi.** { *; }
   -keep class kotlin.** { *; }
   -keep class kotlinx.coroutines.** { *; }
   -keep class !androidx.compose.material.icons.**,androidx.compose.** { *; }
   -keep class com.google.android.material.** { *; }
   -keep class androidx.appcompat.** { *; }
   -keep class androidx.core.** { *; }
   -keep class androidx.activity.** { *; }
   -keep class androidx.lifecycle.** { *; }
   -keep class androidx.drawerlayout.** { *; }
   ```
2. 检查脚本:遍历映射文件里「原名 → 新名」的每一行,原名以保留清单任一包名开头的,新名必须与原名完全相同,且不能是 `R8$$REMOVED$$` 开头;保留类块下的成员行(方法 / 字段)不得改名,带行号的方法行按 caller range 分组、只要求组内最后一帧(外层帧)保持原名;发现违例逐条打印并以 1 退出。APK 检查:解出全部 `classes*.dex`,确认以下类存在且没有混淆后的同名包类:`Lcom/jmwl/gostudio/pluginapi/GostudioPlugin;`、`Lkotlin/jvm/internal/Intrinsics;`、`Landroidx/compose/runtime/Composer;`、`Lcom/google/android/material/button/MaterialButton;`、`Landroidx/appcompat/app/AppCompatActivity;`、`Landroidx/drawerlayout/widget/DrawerLayout;`。
3. 发版工作流:`assembleRelease` 之后增加一步运行 `bash scripts/check_plugin_abi.sh app/build/outputs/mapping/release/mapping.txt app/build/outputs/apk/release/*.apk`。
4. README:说明插件分「数据包插件」和「Kotlin 插件」;Kotlin 插件会在 App 内运行代码、拥有 App 的全部权限;开发文档入口指向 `docs/plugins/`。

**验收:**
- `scripts/check_plugin_abi_test.sh`:用 master 现有映射文件(改名过的)跑脚本必须失败;用本分支构建出的映射文件必须通过。
- 本分支 `./gradlew :app:assembleRelease` 成功;脚本对新映射文件与 APK 通过。
- 记录 release 包体积并写进报告。

---

### Task 11: 「App 界面」插件——迁移代码并产出插件包

**目标**:把 App 界面的全部实现迁到独立模块 `plugins/app-ui`,改成只用插件公开接口,产出可安装的插件 zip。本任务结束时 App 里的旧实现还在、照常可用。

**Files:**
- Create: `plugins/app-ui/build.gradle.kts`、`plugins/app-ui/plugin/manifest.json`、`plugins/app-ui/src/main/kotlin/com/gostudio/appui/**`、`plugins/app-ui/src/test/kotlin/com/gostudio/appui/**`
- Create(用 `git mv` 迁移):`plugins/app-ui/plugin-assets/template/**`(原 `app/src/main/assets/templates/app-ui/**`)、`plugins/app-ui/plugin-assets/apkpack/**`(原 `app/src/main/assets/apkpack/**`)
- Modify: `settings.gradle.kts`(include `:plugins:app-ui`)、`gradle/libs.versions.toml`(缺的别名)
- Test: 迁移过来的 JVM 单测(布局解析等)+ 新增的清单校验测试

**Interfaces:**
- Consumes:`modules/plugin-api` 的全部公开类型(compileOnly)。
- Produces:Gradle 任务 `:plugins:app-ui:buildPluginZip` → `plugins/app-ui/build/plugin-dist/com.gostudio.appui-<版本>.zip`,内含 `manifest.json`、`code.jar`(多 dex)、`assets/`。清单内容按设计 §12.2。

**实现要求:**
1. 模块只 `compileOnly(project(":modules:plugin-api"))`、compose BOM 下的 runtime / ui / foundation / material3、`kotlinx-coroutines-core`、`com.google.android.material:material`、`androidx.appcompat`、`androidx.core`;其余依赖自己 `implementation` 后打进 dex。**不得依赖 `:app`。**
2. 迁移范围(设计 §12.3):`runtime/` 包里除 `build_exporter.kt`(通用导出,留在宿主,`ui.saveToDownloads` 复用)以外的全部文件——包括 `floating_window_manager.kt`,它是「App 界面」专用的悬浮窗(按 XML 布局加载),跟着 `runtime_layout_loader` 一起迁;以及 `designer/` 包的全部文件。文件名与类名保持,包名改为 `com.gostudio.appui.*`。
   现有逻辑在 `activity/editor_activity.kt` 里的位置(开工时核对行号):`open_layout_designer` 约 1241 行、设计器结果处理约 194–207 行、`generate_widget_bindings` 约 1252 行起、`pack_app_ui_project` 约 1538 行起、`upgrade_app_ui_runtime_sdk_if_needed` 约 1743 行起、`build_and_run_app_ui_project` 约 1813 行起、运行分支约 1501 行;模板与 SDK 目录拷贝在 `project/project_manager.kt`(`create_go_project`、`create_app_ui_runtime`、`go_app_ui_template`、`app_ui_layout_template`、`app_ui_float_layout_template`、`go_mod_content` 里 app-ui 的分支)。
3. 适配插件接口,逐项对照:
   - 进程:`runtime_bridge` 改用 `processes.start(stdin = true)`,从两个行通道读、往 `stdin` 写;停止用 `ProcessHandle.stop()`。
   - 构建:Go 构建用 `tasks.start`,输出进输出面板,停止按钮可中断。
   - 运行界面:`runtime_host_activity` 改写为 `runtime` 视图里的界面控制器,在 `screen` 容器里运行;窗口标志、权限申请、Activity 结果、返回键、`startActivity`、关闭,全部经 `UiScope.activity`、`UiScope.close` 完成。
   - 设计器:`designer` 视图;原 `setResult` 改为 `UiScope.close(result)`;`design` 命令接住结果后调用 `ui.openFile(入口文件, symbol = 事件函数名)`,保持「跳到事件函数」的行为。
   - 悬浮窗:`floating_window_manager` 随插件迁入,行为保持不变(它依赖 `runtime_layout_loader`,并按 JSON 协议响应 Go 侧的 `set_text` / `move` / `close`);它需要一个 Activity,用 `UiScope.activity`(运行界面)或前台 Activity。
   - 打包与导出:APK 打包、二进制 Manifest 编辑、so 构建支持迁入插件;壳模板、NDK sysroot、默认签名材料从 `plugin.dir` 下的 `assets/apkpack/` 读;生成的 APK 先写到 `plugin.dataDir`,再按用户选择调用 `ui.installApk` 或 `ui.saveToDownloads` / `ui.share`。
   - 项目配置的 `app` 段:建项目时由模板的 `config` 字段写入(`app.app_name`、`app.package_name`,默认值规则与现状一致);打包时经 `workspace.config(project)` 读取。
   - 工具链:so 构建需要的 zig 与 NDK sysroot 在清单的 `toolchains` 里声明(sysroot 用 `asset` 方式安装,`target: "/home/gostudio/.ndk-sysroot"`;zig 用 `apk` 配方;装之前用 `toolchains.ensureInstalled`)。zig 全局缓存放插件数据目录下的 `.cache/zig`,容器内路径经 `processes.guestPath` 取。不再自己调 `sandbox_dns`(宿主起进程前统一刷新)。
   - 图标与主题(全局约束 + 设计 §7.5、§12.4):设计器里的 `Icons.Default.*` 全部换成 `ui.icon(名字)`;`app_theme_provider.colors` 全部换成 `MaterialTheme.colorScheme` 的对应角色。插件的 dex 里不得出现对图标库的引用。
   - SDK 自动升级:订阅 `project.opened`,比对插件自带模板里的 `sdk_version.txt` 与项目里的副本,逻辑保持。
   - 项目模板:现有模板字符串与 SDK 目录改成 `plugin-assets/template/` 下的文件 + 占位符,字段 `appName`、`packageName`;生成内容与现在等价。
4. 入口类 `com.gostudio.appui.app_ui_plugin`:`onLoad` 里登记全部命令、视图与事件订阅。
5. `buildPluginZip`:release 编译 → 用 Android SDK build-tools 的 `d8`(`--min-api 26 --release`)把 classes.jar 打成 `code.jar`(全部 `classes*.dex`)→ 与清单、`plugin-assets/` 一起压成 zip。构建时校验:清单能被 `modules/plugin-runtime` 的解析器接受(校验代码放在 `plugins/app-ui/buildSrc` 或直接在任务里用 `org.json` 实现);入口类在 dex 里;dex 里没有 `Lkotlin/`、`Lkotlinx/coroutines/`、`Landroidx/compose/`、`Lcom/jmwl/gostudio/pluginapi/` 开头的类。
6. 不改 App 模块里的任何现有实现(那是 Task 12 的事)。

**验收:**
- `./gradlew :plugins:app-ui:buildPluginZip` 成功,产出的 zip 结构正确。
- `unzip -l` 能看到 `manifest.json`、`code.jar`、`assets/`;`code.jar` 内只有 `classes*.dex`。
- 把清单交给运行时的解析与校验,返回空错误列表。
- 模块单元测试通过;`:app:compileDebugKotlin` 通过;App 行为没有变化。

---

### Task 12: 「App 界面」插件——接入宿主并移除旧实现

**目标**:插件 zip 在构建期生成并打进 APK,首次启动自动释放并启用;App 里的旧实现全部删除。

**Files:**
- Create: `plugins/app-ui/build_and_bundle.gradle.kts` 里与 App 资产合并的接线(可写在 `plugins/app-ui/build.gradle.kts` 与 `app/build.gradle.kts`)
- Modify: `app/build.gradle.kts`(资产目录加上生成的 `plugins-code/`,`merge*Assets` 依赖 `:plugins:app-ui:buildPluginZip`)、`app/src/main/AndroidManifest.xml`、`activity/editor_activity.kt`、`ui/screens/editor/editor_chrome.kt`、`project/project_manager.kt`、`ui/dialogs/main/new_project_dialog.kt`、`ui/screens/main/main_screen.kt`、`plugins/host/builtin_editor_commands.kt`、`builtin_project_contributions.kt`、`.gitignore`
- Delete: `app/src/main/kotlin/com/jmwl/gostudio/runtime/` 里已迁走的文件、`designer/` 包、`app/src/main/assets/apkpack/`、`app/src/main/assets/templates/app-ui/`
- Test: `app/src/test/kotlin/com/jmwl/gostudio/plugins/host/builtin_code_plugins_test.kt`(扩展用例)

**Interfaces:**
- Consumes:Task 11 的插件 zip 与 Gradle 任务;Task 4 的 `builtin_code_plugins.release`。
- Produces:APK 的 `assets/plugins-code/com.gostudio.appui.zip`(构建期生成,不入库)。

**实现要求:**
1. 资产接线:`:plugins:app-ui:buildPluginZip` 把 zip 输出到 `plugins/app-ui/build/plugin-dist/`;App 的 `android.sourceSets.main.assets` 增加这个生成目录的映射(目标路径 `plugins-code/`),并让资产合并任务依赖它。`plugins/app-ui/build/` 已被忽略,不提交二进制。`.zip` 加进 `androidResources.noCompress`(插件 zip 里已经是压缩内容,不必再压)。
2. 删除 App 里的旧实现:清单里的 `runtime_host_activity` 与 `layout_designer_activity`;`editor_activity` 里 App 界面的运行、打包、设计器启动、SDK 升级、生成控件声明(import 49–50 行;约 154、194–207、410、984–985、1240–1246、1252 起、1501–1502、1538 起、1743 起、1813 起——开工时逐一核对),以及为它们服务的字段与状态;`project_manager` 里 App 界面的模板字符串与建项目分支;`new_project_dialog` 的 App 界面专属表单;`main_screen` 的 App 界面图标特判;Task 6、Task 7 里为过渡保留的 App 界面内置命令与内置模板登记。
3. 确认全仓没有残留对已删类的引用;`shell` 模块保持不变(壳模板 APK 的来源)。
4. 内置代码插件首次释放:版本取自插件清单;旧版本 App 升级上来时,原来由 App 直接提供的 App 界面功能,在新版本里由这个插件提供,用户不需要任何操作。
5. 释放用例:首次释放、同版本不重复、版本升高覆盖且数据目录保留、zip 损坏时跳过并记日志。

**验收:**
- `./gradlew :app:assembleDebug` 成功;`unzip -l app/build/outputs/apk/debug/app-debug.apk | grep plugins-code` 能看到插件 zip。
- 全部单元测试通过。
- `git grep -n "app-ui" -- app/src/main` 的结果里只剩项目配置模型(`project_app_config`、`template` 取值)这类必须保留的数据层引用,列进报告。

---

### Task 13: 官方示例插件与开发者文档

**目标**:官方示例覆盖全部插槽;文档齐全;真机验收清单成文。(开发模板与打包任务已提前在 Task 16 完成。)

**Files:**
- Create: `examples/plugins-kotlin/demo-everything/**`(基于 Task 16 的模板)
- Create: `docs/plugins/README.md`、`manifest.md`、`extension-points.md`、`services.md`、`threading-and-errors.md`、`compatibility.md`、`publishing.md`、`icons.md`、`acceptance.md`
- Modify: `README.md`(插件一节的任务 10 已改,这里补链接)

**Interfaces:**
- Consumes:Task 16 的模板与 `buildPlugin` 任务;`modules/plugin-api`(公开接口如有新增,重新 `exportSdk`)。
- Produces:示例插件包 `examples/plugins-kotlin/demo-everything/dist/<id>-<版本>.zip`(不入库)。

**实现要求:**
1. 官方示例 `com.gostudio.demo.everything` 覆盖:命令与全部六个菜单位置;五种视图容器;带选项的工具;带字段与 `afterCreate` 的项目模板;带动作的项目类型;一门语言(自带一个简单的语法文件);一个工具链(用 `script` 配方在容器内装一个示例命令);三种作用域的设置项;设置页;输出通道;事件订阅;键值存储。
2. 文档用大白话,面向没接触过本项目的开发者:快速开始(环境、模板、构建、导入 App 验证)、清单字段参考(逐字段:类型、是否必填、含义、示例)、每个扩展区域怎么写(附示例代码)、服务参考、线程与出错规则、兼容性(接口等级、保留清单、宿主升级后插件要重编)、发布流程。必须写清这几条容易踩的规则:第三方库正常写成 `implementation` 会随插件包分发,宿主已提供的库(保留清单)要写 `compileOnly`;弹层和悬浮窗的内容超出时由插件自己加滚动;插件代码不得引用图标库,图标用 `ui.icon(名字)`;同一插件的处理函数严格串行,不要在一个处理函数里等待同一插件的另一个处理函数;悬浮窗不获取键盘焦点。`icons.md` 列出宿主图标集的全部名字,并给出「把图标写成代码」的做法。`acceptance.md` 是这次改动的真机验收清单(给项目作者用),必须覆盖下面每一项,每项写明操作步骤与预期现象:
   - 基本流程:市场安装 → 自动启用 → 立即可用(不重启);停用 → 入口立即消失、它的后台进程停止;再启用 → 恢复;卸载 → 安装目录与数据目录都删除;本地导入默认停用。
   - 出错:故意让插件加载失败(示例插件带一个开关)→ 只停用该插件、提示一次、详情页显示原因、可一键重新启用;命令执行中抛错 → 只提示、不停用;面板里抛出未捕获异常 → 崩溃页显示「可能由插件「X」引起」,重启后该插件已停用、App 正常。
   - 进程:取消一次 Go 构建,插件的进程和 gopls 都不受影响(`adb shell ps` 前后对比);停止插件任务后没有残留进程;输出超过 256 行的命令带超时执行不会被误判超时;执行期间输出持续进入输出面板。
   - 「App 界面」:新建项目(应用名称、包名两个字段)→ 生成的文件与改造前一致;在宿主内运行;可视化设计器拖拽、跳到事件函数;打包 APK 并安装、导出;改造前的旧项目打开后 SDK 自动升级;悬浮窗。
   - 工具链:工具页里安装、卸载一个插件声明的工具链;安装后它的 PATH 与环境变量对构建和插件进程都生效;项目运行缺工具链时的引导安装。
   - 语言:插件带的语言高亮生效;Go 的高亮、补全、诊断面板、格式化与改造前一致;打开未登记类型的文件按纯文本处理。
   - 设置:`plugin` / `editor` / `project` 三种作用域的设置项在各自界面出现、改动即保存、重启后仍在。
   - 菜单与界面:六个菜单位置、五种界面容器各出现一处且可操作;编辑器原有的菜单、工具栏、文件树长按菜单、运行按钮行为不变;新建项目弹窗里内置模板排在前面、插件模板排在后面。
   - 正式版:用 release 包重复上面「基本流程」与「App 界面」两项(验证正式版的代码保留没有破坏插件)。
3. 在本机跑通 `demo-everything` 的 `./gradlew buildPlugin`,并确认产出的 zip 能通过运行时的清单校验。
4. 公开接口自 Task 16 之后如有新增(后面的任务可能给服务加了成员),刷新模板里的 `libs/plugin-api.jar` 并确认模板仍能构建。

**验收:**
- 示例的 `./gradlew buildPlugin` 成功;zip 结构正确、校验通过。
- 公开接口自 Task 16 之后如有新增,模板里的 `libs/plugin-api.jar` 已刷新,模板仍能构建。
- 文档文件齐全,链接有效。

---

### Task 14: 测试补全与整体审查

**目标**:补齐关键用例;对整个分支做代码审查与界面走查;修掉发现的问题;出最终构建结果。

**Files:**
- Modify/Test: 按审查结论修改;新增或补充 `app/src/test/**`、`modules/*/src/test/**`

**Interfaces:**
- Consumes:前 13 个任务的全部产出。
- Produces:测试补全提交、修复提交、`docs/plugins/acceptance.md` 的最终版。

**实现要求:**
1. 测试补全,至少覆盖:清单解析的边界(空清单、类型错误、数组里有非法项)、`when` 条件组合、懒激活的并发、停用后贡献撤下与界面数据流变化、存储与设置的持久化、项目文件逃逸、模板占位符、项目类型判定、崩溃归属的 lambda 与 cause 链、内置代码插件释放、工具状态文件、卡片状态判定。
2. 整体代码审查(对照设计文档与 `AGENTS.md` 的硬规则)与界面走查(对照 `docs/design/plugins/` 与 UX 文档;不截图,读组合函数核对)。
3. 修复:一次派发修完审查结论里的严重和重要问题,再做一次定向复查。
4. 最终验证并写进报告:`./gradlew :app:testDebugUnitTest`、`:modules:plugin-api:testDebugUnitTest`、`:modules:plugin-runtime:testDebugUnitTest` 全绿;`:app:assembleDebug`、`:app:assembleRelease` 成功;`bash scripts/check_plugin_abi.sh app/build/outputs/mapping/release/mapping.txt app/build/outputs/apk/release/app-release-unsigned.apk` 通过;release 包体积。

**验收:**
- 上述命令全部通过,结果与数字写进报告。
- 审查结论逐条有处理结果(已修 / 遗留并说明原因)。

---
