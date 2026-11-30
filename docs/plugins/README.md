# GoStudio 插件开发文档

这篇是插件开发文档的总入口:讲清楚 GoStudio 的插件是什么、能做什么,并带你从零做出第一个能装进 App 的插件。具体怎么写某一块,再看下面分篇的文档。

## 插件是什么

GoStudio 是一个「底座 + 插件」的 App:

- **底座(host)** 就是 App 本体。它只提供两类东西:
  - **插槽(extension area)**:界面上允许插件接入的固定位置,比如编辑器的「更多」菜单、新建项目的模板列表、工具页的卡片。
  - **服务(service)**:插件可以调用的能力,比如跑一个后台命令、弹一个确认框、读写当前项目文件。
- **插件(plugin)** 是一个压缩包,里面有两样东西:
  - `manifest.json`:**声明**你提供了什么(菜单项、模板、语言、工具链……)。底座不用运行你的代码就能把这些显示出来。
  - `code.jar`:你的 Kotlin 代码编译产物,**实现**这些声明(命令点了做什么、界面画什么)。

几个关键词:

- **激活(activate)**:底座加载你的 `code.jar`、创建你的入口类、调用 `onLoad`。这是**懒加载**——用户点到你某个功能时才激活,不是 App 一启动就全部跑起来。
- **内置功能也是插件**:Go 语言支持、内置模板、内置命令,和你的插件走同一套插槽接入。所以界面上插件项排在宿主内置项后面,是正常的。

随 App 发布的内置代码插件有五个,与外装插件同一套机制(停用即消失,数据独立保存):

| 内置插件 | id | 一句话 |
|---|---|---|
| App 界面 | `com.gostudio.appui` | 「App 界面」项目类型、可视化设计器与构建 / 运行 / 打包链路 |
| AI 助手 | `com.gostudio.ai` | 编辑器对话、选中「问 AI」、错误面板「AI 修复」与 AI 设置 |
| Git | `com.gostudio.git` | 查看改动、分支与提交历史,提交 / 拉取 / 推送,克隆仓库 |
| Go 学习 | `com.gostudio.learn` | 首页「学习」标签里的 Go 语言教程与练习;其他插件在清单 `tutorials` 里声明的教程也汇总在这里 |
| JSON → Go 结构体 | `com.gostudio.jsontogo` | 粘贴 JSON,生成带 json tag 的 Go 结构体定义 |

## 一个插件包长什么样

```text
com.example.demo/            目录名必须等于 manifest 里的 id
├── manifest.json            必需
├── code.jar                 代码插件必需(Kotlin 编译出的 dex)
└── assets/                  可选:插件自带的只读文件(模板、语法文件等)
```

用户安装后,这个目录放在 App 的插件目录下;插件自己的持久数据(键值存储、设置)放在另一个独立的数据目录,升级插件不会被覆盖,卸载时一并删除。

## 插件能做什么

| 你想做的 | 用哪个插槽 | 文档 |
|---|---|---|
| 在「更多」菜单、工具栏、文件树长按、更多菜单的项目动作区、工具页、设置页加入口 | 命令 + 菜单 | [extension-points.md](extension-points.md) |
| 弹一个底部面板 / 打开一个整页 / 全屏界面 / 编辑器侧边页签 / 输出区页签 | 视图(六种容器) | [extension-points.md](extension-points.md) |
| 在编辑器里从右侧滑入自己的面板(如 AI 助手对话区) | 视图(`editor.side` + `ui.openSide`) | [extension-points.md](extension-points.md) |
| 注册成宿主的 AI 助手(工具栏 AI 按钮、选中解释、错误修复等入口) | AI 助手(assistant) | [extension-points.md](extension-points.md) |
| 在首页底部加自己的标签页 | 首页标签(homeTabs) | [extension-points.md](extension-points.md) |
| 在首页「项目」标签加快捷卡片 | 首页卡片(homeCards) | [extension-points.md](extension-points.md) |
| 加一个带表单的小工具(如「JSON 转 Go 结构体」) | 工具 | [extension-points.md](extension-points.md) |
| 在「新建项目」里加一个模板(带表单字段、创建后自动执行命令) | 项目模板 | [extension-points.md](extension-points.md) |
| 定义一种新项目类型(自己的运行 / 构建 / 打包动作) | 项目类型 | [extension-points.md](extension-points.md) |
| 支持一门新语言的语法高亮、注释、语言服务(补全 / 诊断) | 语言 | [extension-points.md](extension-points.md) |
| 让用户能装一个新工具链(如 Node.js),并注入 PATH 和环境变量 | 工具链 | [extension-points.md](extension-points.md) |
| 加设置项(插件级 / 编辑器级 / 项目级) | 设置 | [extension-points.md](extension-points.md) |
| 在编辑器输出区有自己的输出页 | 输出通道 | [extension-points.md](extension-points.md) |
| 在项目打开、文件保存等时机执行代码 | 事件 | [extension-points.md](extension-points.md) |
| 显示系统悬浮窗 | 悬浮窗 | [extension-points.md](extension-points.md) |
| 读取编辑器现场(光标、选区)与错误诊断 | editor 服务 | [services.md](services.md) |
| 加密保存 API Key、访问令牌 | secrets 服务 | [services.md](services.md) |
| 界面风格与宿主一致(色板、动效、顶栏、代码高亮、代码编辑器) | 界面工具包(ui-kit) | [compatibility.md](compatibility.md) |

所有可调用的服务(执行命令、界面、存储、剪贴板……)见 [services.md](services.md);`manifest.json` 每个字段见 [manifest.md](manifest.md)。

想看「全部插槽都用上」长什么样,直接读官方示例插件 `examples/plugins-kotlin/demo-everything/`(它的 [README](../../examples/plugins-kotlin/demo-everything/README.md) 有一张「插槽 → 清单字段 → 实现文件」对照表)。

## 快速开始

前置条件:

- JDK 17 及以上。
- Android SDK(compileSdk 36),`d8` 与 `dexdump` 来自 build-tools。
- 告诉构建 SDK 在哪:在仓库根目录建一个 `local.properties`,写一行 `sdk.dir=/你的/Android/Sdk 路径`;不建也行,那就设置环境变量 `ANDROID_HOME`。两者都没有时,Gradle 一开始就会报「找不到 Android SDK」并给出同样的提示。
- 一台能装 GoStudio 的 Android 设备(真机或模拟器)。

### 第 1 步:拿到模板工程

模板在 GoStudio 仓库的 `examples/plugins-kotlin/template/`,是一个独立的 Gradle 工程,不依赖仓库其他模块。把它整个目录复制出来当你的工程起点。模板里自带一个最小示例插件(`com.gostudio.smoke`),先不改任何东西也能打包。

### 第 2 步:生成插件接口 jar

模板依赖 GoStudio 的公开接口(`libs/plugin-api.jar`,不入库)。在 **GoStudio 仓库根目录**执行一次:

```bash
./gradlew :modules:plugin-api:exportSdk
```

它会把接口 jar 生成到模板的 `libs/plugin-api.jar`。只单独拿到模板目录时,把这个 jar 从任意 GoStudio 仓库导出一份放进 `libs/` 即可。

### 第 3 步:改成你自己的插件

1. 改 `plugin/manifest.json`:换 `id`(反向域名,如 `com.yourname.demo`)、`name`、`version`,把 `entry` 改成你的入口类全名。
2. 改 `src/main/kotlin/` 下的代码:入口类实现 `com.jmwl.gostudio.pluginapi.GostudioPlugin`,在 `onLoad` 里登记命令和界面的实现。
3. 依赖规则(详见 [compatibility.md](compatibility.md)):宿主已经提供的库(Kotlin、协程、Compose、Material、appcompat 等)写 `compileOnly`;你自己的第三方库写 `implementation`,会随插件包一起分发。

### 第 4 步:打包

```bash
./gradlew buildPlugin
```

Windows 下用 `gradlew.bat`(或写成 `bash gradlew buildPlugin`)。两份 `gradlew` 入库时就是可执行的;万一遇到 Permission denied,用 `chmod +x gradlew` 补一次或直接 `bash gradlew …`。

产物在 `dist/<插件id>-<版本>.zip`。构建自动做五项校验(清单合法、入口类存在且实现了 `GostudioPlugin`、没把宿主自带的库打进包、没引用图标库、没有引用谁也不提供的类),不通过会给出中文原因。

### 第 5 步:装进 App 验证

1. 打开 App 的「插件」页,右上溢出菜单 →「从 ZIP 导入」,选中刚才的 zip。
2. **本地导入的插件默认是停用的**,看完详情页后手动打开开关启用。
3. 启用即生效,不用重启 App。代码在第一次用到时才加载。

## 三条最容易踩的规则

先亮出来,细节在分篇文档里:

1. **依赖写法**:宿主保留清单里的库必须写 `compileOnly`(打进包会在构建时报错);你自己的第三方库写 `implementation`。见 [compatibility.md](compatibility.md)。
2. **图标**:插件代码**不得**引用图标库 `androidx.compose.material.icons`(调试版能跑、正式版会崩)。要图标:清单里写图标名,代码里用 `ui.icon("名字")`,没有的名字用代码画。全部可用名字见 [icons.md](icons.md)。
3. **串行**:同一个插件的所有处理函数(命令、工具、事件)是严格串行执行的。不要在一个处理函数里等待同一插件的另一个处理函数,会卡到超时。见 [threading-and-errors.md](threading-and-errors.md)。

## 文档目录

| 文档 | 内容 |
|---|---|
| [manifest.md](manifest.md) | `manifest.json` 逐字段参考(类型、必填与否、示例) |
| [extension-points.md](extension-points.md) | 每个扩展区域(菜单、视图、工具、模板、语言、工具链、设置……)怎么写 |
| [services.md](services.md) | 插件可调用的全部服务(执行命令、界面、存储、事件……) |
| [threading-and-errors.md](threading-and-errors.md) | 你的代码在哪个线程跑、超时规则、出错时会发生什么 |
| [compatibility.md](compatibility.md) | 接口等级、宿主自带的库、依赖怎么写、宿主升级后要做什么 |
| [publishing.md](publishing.md) | 本地验证之后,怎么发布到官方插件市场 |
| [icons.md](icons.md) | 宿主图标集的全部名字,以及把图标写成代码的做法 |
| [acceptance.md](acceptance.md) | 真机验收清单(给项目作者用,不是给插件开发者的) |
