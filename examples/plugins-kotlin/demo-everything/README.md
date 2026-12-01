# GoStudio 官方示例插件:demo-everything

一个插件覆盖**全部插槽**,是「怎么把 manifest.json 与代码写全」的对照样本,也是真机验收(`docs/plugins/acceptance.md`)的道具:第 2、3、5 项的出错、进程与工具链验收依赖它自带的钩子。

工程结构、构建命令、打包校验与依赖规则与 [template/](../template/) 一致,先读模板 README。两处差别:本工程多一条 `compileOnly(libs.androidx.material3)`(compose material3 也是宿主自带的库);插件代码用下划线命名风格(插件代码命名无强制约定,与模板的驼峰风格都可用)。本篇只讲这个示例本身。

```bash
# 1. 在 GoStudio 仓库根目录(生成 examples/plugins-kotlin/template/libs/plugin-api.jar,不入库)
./gradlew :modules:plugin-api:exportSdk
# 2. 在本目录(demo-everything)。libs/plugin-api.jar 缺失、或模板那份比本工程的更新(大小或修改时间不同)时,
#    会自动从 ../template/libs/ 复制过来,保证接口更新后示例跟着刷新;
#    local.properties 缺失时会按上级目录的 local.properties 自动生成(或设置 ANDROID_HOME)
./gradlew buildPlugin
```

产物:`dist/com.gostudio.demo.everything-<版本>.zip`。

## 插槽对照表(清单字段 → 实现)

| 插槽 | 清单位置 | 实现(源码 `src/main/kotlin/com/gostudio/demo/everything/`) |
|---|---|---|
| 命令 + 六个菜单位置 | `commands`、`menus`(editor.more / editor.toolbar / fileTree.context / project.actions / tools.page / settings.main 各至少一项;四个支持 `when` 的位置各示范一处) | `demo_everything_plugin.kt` 的 `register_commands` |
| 五种视图容器 | `views`:`hello-sheet`(sheet)、`main-page`(page)、`fullscreen-page`(screen)、`demo-panel`(editor.panel)、`demo-output`(editor.output) | `demo_views.kt` 的同名视图函数;`events`、`settings-view` 两个 page 供命令与设置页打开。sheet / page / screen 三种容器不会自动出现在任何界面:编辑器侧边与输出区页签自动陈列,其余用「演示:打开主页(page)」「演示:打开弹层(sheet)」「演示:全屏页」三个命令打开 |
| 带选项的工具 | `tools[0]`(`echo-options`:text 带 pattern、select 8 项、boolean;`showIn` 写了 `toolbar` 和 `more`,编辑工具栏与「更多」菜单各有一个入口——不写时只在「更多」菜单) | `register_tools` |
| 项目模板 | `projectTemplates[0]`(`demo-app`:`directory` 指向 `assets/demo-template`,三个 text 字段——`authorSlug` 用 `auto: "{{slug:author}}"` 跟着 `author` 自动填、用户改过就不再变;`config` 把 `app.app_name`、`demo.author`、`demo.author_slug` 写进项目配置(`demo.*` 是插件专属键的写法示范,会写到配置的 `demo` 段),`afterCreate` 在项目根执行 `echo after-create-ok > after-create.txt`) | 模板目录 `plugin-assets/demo-template/`;文件名与文本内容含 `{{projectName}}`、`{{author}}`、`{{greeting}}`、`{{authorSlug}}`,`assets/logo-{{projectName}}.png` 验证二进制文件原样拷贝 |
| 项目类型 | `projectKinds[0]`(`demo-everything`,`template` 指向上面的模板,`markers` 为 `demo.config.json`,`actions` 声明 run 与 preview) | `run` 用 `processes.start` + `tasks.start` 起心跳任务(运行按钮变停止);`preview` 往项目根写 `preview.html` |
| 语言 | `languages[0]`(`.demo` / `Demofile`,TextMate 语法 `assets/demo-language/demo.tmLanguage.json`,`lineComment` 与 `blockComment` 都声明,无语言服务) | 语法文件 `plugin-assets/demo-language/demo.tmLanguage.json`;模板项目里自带 `main.demo` 试色 |
| 工具链 | `toolchains[0]`(`demo-kit`:`script` 配方在容器内装 `/home/gostudio/.demo-kit/bin/demo-kit`,`path` 注入 PATH,`env` 注入 `DEMO_KIT_HOME`,`detect` 用绝对路径命令探测版本,`uninstall` 用 `delete`) | 「演示:工具链版本」命令:先 `toolchains.ensureInstalled("demo-kit")`,再在容器内执行 `demo-kit --version` 并打印 `$DEMO_KIT_HOME`,验证安装后 PATH 与环境变量对插件进程生效 |
| 三种作用域设置 | `configuration`:`failNextLoad`(plugin)、`editorGreeting`(editor)、`projectToken`(project) | `settings-view` 视图展示三项当前值(editor / project 两项用 `settings.changes` 与 `settings.forProject` 读取) |
| 设置页 | `settingsPages[0]` → 视图 `settings-view` | `demo_views.kt` 的 `SettingsPageView` |
| 输出通道 | — | `output.channel("demo" / "events" / "long-output" / "processes")`,散布在命令与事件处理里 |
| 事件订阅 | `activationEvents`(七种事件全声明,懒激活靠它) | `subscribe_events` / `record_event`:事件追加进键值存储,`events` 视图展示 |
| 键值存储 | — | 事件日志、事件计数、`demo.counter`;`events` / `settings-view` 视图展示 |
| 教程 | `tutorials[0]`(`demo-basics`,一课 `tour`,文件 `plugin-assets/tutorials/demo-basics/01-tour.md`) | 不用写代码:学习插件自动把它显示在首页「学习」页的「示例」分组里 |

## 真机验收钩子

acceptance.md 第 2、3、5 项用到的钩子,全部是命令(在编辑器「更多」菜单,名称都以「演示:」开头)+ 菜单项:

| 命令 | 验收什么 |
|---|---|
| 演示:下次加载时故意失败(以及 plugin 作用域设置项「下次加载时故意失败」) | 打开后停用再启用:onLoad 抛异常 → 只停用本插件、提示一次、详情页显示原因;标志读一次即清,「重新启用」后正常加载 |
| 演示:命令里抛错 | 只提示「插件出错」、不停用;再执行一次仍会尝试 |
| 示例面板视图里的「在面板里抛出未捕获异常」按钮 | 崩溃页显示「可能由插件引起」,重启后本插件已停用、App 正常 |
| 演示:超长输出 400 行 | `seq 1 400` 带 60 秒超时:不被误判超时,全部行写入输出通道 long-output |
| 演示:持续输出 30 秒 | `tasks.start` 每 0.5 秒一行,执行期间持续进入输出面板;打开项目时可点停止提前结束(任务挂在当前项目上),没有项目时没有停止入口、等它自己结束 |
| 演示:启动 / 停止后台进程、列出我的进程 | `processes.start` 起一个 `sleep 600` 并保留句柄;停止后用「列出我的进程」(读容器 `/proc`)对比确认无残留 |
| 演示:打开主页(page)/ 演示:打开弹层(sheet) | acceptance 8.2:page 与 sheet 两个容器的入口 |
| 演示:工具链版本 | acceptance 5.2–5.4:安装后执行,输出通道 demo 显示版本与 `DEMO_KIT_HOME`(PATH 与环境变量生效);卸载后执行,先弹「需要 demo-kit」引导安装,取消则提示不可用,安装则装完自动继续 |

## 想在真机里走全流程

1. `./gradlew buildPlugin` 打出 zip。
2. App「插件」页 → 溢出菜单 →「从 ZIP 导入」→ 详情页手动启用(本地导入默认停用)。
3. 用本插件的「示例 Demo 项目」模板新建项目 → 项目被识别为「示例项目」类型(有运行按钮与预览动作)。
4. 编辑器里打开项目里的 `main.demo` 看高亮与注释;`tools.page`、`settings.main`、五个视图容器逐个走查(前两种容器用上面的演示命令打开)。
