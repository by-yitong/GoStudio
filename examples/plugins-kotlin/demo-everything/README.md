# GoStudio 官方示例插件:demo-everything

一个插件覆盖**全部插槽**,是「怎么把 manifest.json 与代码写全」的对照样本,也是真机验收(`docs/plugins/acceptance.md`)的道具:第 2、3 项的出错与进程验收依赖它自带的钩子。

工程结构、构建命令、打包校验与依赖规则与 [template/](../template/) 完全一致,先读模板 README;本篇只讲这个示例本身。

```bash
GRADLE_USER_HOME=… ./gradlew :modules:plugin-api:exportSdk   # 在 GoStudio 仓库根,生成 libs/plugin-api.jar
./gradlew buildPlugin                                        # 本目录,产物 dist/com.gostudio.demo.everything-<版本>.zip
```

## 插槽对照表(清单字段 → 实现)

| 插槽 | 清单位置 | 实现(源码 `src/main/kotlin/com/gostudio/demo/everything/`) |
|---|---|---|
| 命令 + 六个菜单位置 | `commands`、`menus`(editor.more / editor.toolbar / fileTree.context / project.actions / tools.page / settings.main 各至少一项;四个支持 `when` 的位置各示范一处) | `demo_everything_plugin.kt` 的 `register_commands` |
| 五种视图容器 | `views`:`hello-sheet`(sheet)、`main-page`(page)、`fullscreen-page`(screen)、`demo-panel`(editor.panel)、`demo-output`(editor.output) | `demo_views.kt` 的五个同名视图函数;`events`、`settings-view` 两个 page 供命令与设置页打开 |
| 带选项的工具 | `tools[0]`(`echo-options`:text 带 pattern、select 8 项、boolean) | `register_tools` |
| 项目模板 | `projectTemplates[0]`(`demo-app`:`directory` 指向 `assets/demo-template`,两个 text 字段,`config` 把 `app.app_name` 写进项目配置(`demo.author` 是插件专属键的写法示范,当前宿主暂不落盘),`afterCreate` 在项目根执行 `echo after-create-ok > after-create.txt`) | 模板目录 `plugin-assets/demo-template/`;文件名与文本内容含 `{{projectName}}`、`{{author}}`、`{{greeting}}`,`assets/logo-{{projectName}}.png` 验证二进制文件原样拷贝 |
| 项目类型 | `projectKinds[0]`(`demo-everything`,`template` 指向上面的模板,`markers` 为 `demo.config.json`,`actions` 声明 run 与 preview) | `run` 用 `processes.start` + `tasks.start` 起心跳任务(运行按钮变停止);`preview` 往项目根写 `preview.html` |
| 语言 | `languages[0]`(`.demo` / `Demofile`,TextMate 语法 `assets/demo-language/demo.tmLanguage.json`,`lineComment` 与 `blockComment` 都声明,无语言服务) | 语法文件 `plugin-assets/demo-language/demo.tmLanguage.json`;模板项目里自带 `main.demo` 试色 |
| 工具链 | `toolchains[0]`(`demo-kit`:`script` 配方在容器内装 `/home/gostudio/.demo-kit/bin/demo-kit`,`path` 注入 PATH,`detect` 用绝对路径命令探测版本,`uninstall` 用 `delete`) | 无代码,纯清单 |
| 三种作用域设置 | `configuration`:`failNextLoad`(plugin)、`editorGreeting`(editor)、`projectToken`(project) | `settings-view` 视图展示三项当前值(editor / project 两项用 `settings.changes` 与 `settings.forProject` 读取) |
| 设置页 | `settingsPages[0]` → 视图 `settings-view` | `demo_views.kt` 的 `SettingsPageView` |
| 输出通道 | — | `output.channel("demo" / "events" / "long-output" / "processes")`,散布在命令与事件处理里 |
| 事件订阅 | `activationEvents`(七种事件全声明,懒激活靠它) | `subscribe_events` / `record_event`:事件追加进键值存储,`events` 视图展示 |
| 键值存储 | — | 事件日志、事件计数、`demo.counter`;`events` / `settings-view` 视图展示 |

## 真机验收钩子

acceptance.md 第 2、3 项用到的钩子,全部是命令(在编辑器「更多」菜单,名称都以「演示:」开头)+ 菜单项:

| 命令 | 验收什么 |
|---|---|
| 演示:下次加载时故意失败(以及 plugin 作用域设置项「下次加载时故意失败」) | 打开后停用再启用:onLoad 抛异常 → 只停用本插件、提示一次、详情页显示原因;标志读一次即清,「重新启用」后正常加载 |
| 演示:命令里抛错 | 只提示「插件出错」、不停用;再执行一次仍会尝试 |
| 示例面板视图里的「在面板里抛出未捕获异常」按钮 | 崩溃页显示「可能由插件引起」,重启后本插件已停用、App 正常 |
| 演示:超长输出 400 行 | `seq 1 400` 带 60 秒超时:不被误判超时,全部行写入输出通道 long-output |
| 演示:持续输出 30 秒 | `tasks.start` 每 0.5 秒一行,执行期间持续进入输出面板,可中途停止 |
| 演示:启动 / 停止后台进程、列出我的进程 | `processes.start` 起一个 `sleep 600` 并保留句柄;停止后用「列出我的进程」(读容器 `/proc`)对比确认无残留 |

## 想在真机里走全流程

1. `./gradlew buildPlugin` 打出 zip。
2. App「插件」页 → 溢出菜单 →「从 ZIP 导入」→ 详情页手动启用(本地导入默认停用)。
3. 用本插件的「示例 Demo 项目」模板新建项目 → 项目被识别为「示例项目」类型(有运行按钮与预览动作)。
4. 编辑器里打开项目里的 `main.demo` 看高亮与注释;`tools.page`、`settings.main`、五个视图容器逐个走查。
