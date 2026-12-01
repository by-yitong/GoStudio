# manifest.json 字段参考

这篇是插件清单 `manifest.json` 的逐字段参考:每个字段叫什么、什么类型、必不必填、是什么意思。看完你就能写出一份合法的清单;各插槽的写法细节(带完整代码示例)在 [extension-points.md](extension-points.md)。

规则总纲:

- 清单是一个 JSON 对象,放在插件包根目录(打包时在模板工程的 `plugin/manifest.json`)。
- **没列出的键一律忽略**(向前兼容),写错了不会报错也不会生效。
- 顶层目录名必须等于 `id`。
- **`id` 类内唯一**:`commands` / `views` / `tools` / `projectTemplates` / `projectKinds` / `languages` / `toolchains` / `settingsPages` 各自内部的 `id` 不得重复(设置项按 `key` 查重);不同类型之间不要求(命令与视图同 id 没问题,项目类型和模板同 id 也可以)。内置的「App 界面」插件把两者分开叫 `app-ui-project`(项目类型)与 `app-ui`(模板),只是便于看清清单。
- 标「代码」的字段只有代码插件(声明了 `entry`)才有意义。

## 一个完整例子

```jsonc
{
  "id": "com.example.demo",            // 必填。点分小写,与目录名一致
  "name": "示例插件",                   // 必填
  "version": "1.0.0",                  // 必填。语义化版本
  "description": "一句话描述",
  "author": "作者",
  "category": "plugin",                // builtin = 内置(随 App 发布);其余一律按第三方处理
  "min_app_version": 0,                // 可选:要求的最小宿主版本号(versionCode)
  "api": 1,                            // 代码必填。需要的插件接口等级
  "entry": "com.example.demo.Plugin",  // 代码必填。实现 GostudioPlugin 的类全名
  "loadAtStartup": false,              // 代码可选。true = App 启动就激活
  "activationEvents": ["project.opened"],  // 代码可选。这些事件第一次发生时激活
  "permissions": ["processes", "files", "ui"],  // 可选,仅用于详情页展示
  "commands": [ { "id": "build", "title": "构建", "icon": "Build" } ],
  "menus": [ { "location": "editor.more", "command": "build" } ],
  "views": [ { "id": "dashboard", "title": "看板", "icon": "Dashboard", "container": "page" } ],
  "tools": [],
  "projectTemplates": [],
  "projectKinds": [],
  "languages": [],
  "toolchains": [],
  "configuration": [],
  "settingsPages": []
}
```

## 顶层字段

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 插件唯一标识:点分小写(至少两段,每段可用小写字母 / 数字 / 下划线 / 连字符,如 `com.example.demo`),不能叫 `builtin`(宿主内置贡献的保留名),必须与包内顶层目录名一致 |
| `name` | 字符串 | 是 | 显示名 |
| `version` | 字符串 | 是 | 语义化版本,必须是 `x.y.z` 三段数字(如 `1.2.0`) |
| `description` | 字符串 | 否 | 一句话描述,显示在列表和详情页 |
| `author` | 字符串 | 否 | 作者名 |
| `category` | 字符串 | 否 | `builtin` 表示随 App 发布的内置插件。实际是否按内置对待(默认启用、不可卸载)由**安装来源**决定(随 App 发布的才算内置),这个值本身只用于展示;其他值或不写都按第三方处理 |
| `min_app_version` | 数字 | 否 | 要求的最小宿主 versionCode,宿主太旧时显示「需要更新 App」 |
| `api` | 数字 | **代码必填** | 需要的插件接口等级。当前宿主等级是 4(见 [compatibility.md](compatibility.md));写了比宿主大的数字会无法启用。用到 `assistant` / `homeTabs` / `homeCards` / `editor.side` / `editor` / `secrets` / `peers` / `ui.openSide` 时必须写 `"api": 2`。用到 `tutorials` 要写成 3;给工具写 `showIn` 要写成 4 |
| `entry` | 字符串 | **代码必填** | 入口类全名,这个类必须实现 `com.jmwl.gostudio.pluginapi.GostudioPlugin`。不写 `entry` 就是声明式插件(只提供 `skills/` 等声明式内容,不执行代码);旧版 `tools/<x>/tool.json` 声明式小工具已随宿主内置引擎移除,用过它的插件需要改写成代码插件、用 `tools` 扩展点在代码里实现 |
| `loadAtStartup` | 布尔 | 否 | 代码插件默认懒加载(第一次用到才激活);写 `true` 表示 App 启动就激活 |
| `activationEvents` | 字符串数组 | 否 | 声明关心哪些事件;这些事件第一次发生时,宿主会先激活插件再派发(见 [extension-points.md](extension-points.md) 的事件一节) |
| `permissions` | 字符串数组 | 否 | **只用于详情页展示,不做权限拦截**。取值:`processes`(执行命令)、`network`(访问网络)、`files`(读写文件)、`clipboard`(剪贴板)、`ui`(显示界面)、`floatingWindow`(悬浮窗)、`installApk`(安装应用)、`secrets`(加密保存密钥)、`editor`(读取编辑器状态)、`diagnostics`(读取错误诊断)。不写时详情页按「拥有全部权限」的固定文案展示 |

## commands(命令)

命令是「一个可以被执行的动作」。菜单项、项目动作、工具栏按钮,底层都是命令——先在 `commands` 里声明,再用 `menus` 把它挂到位置上。命令的 `id` 在插件内唯一;全局唯一键是 `<插件id>/<命令id>`。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 本插件内唯一 |
| `title` | 字符串 | 是 | 菜单里显示的文字 |
| `icon` | 字符串 | 否 | 图标名,从宿主图标集解析(见 [icons.md](icons.md)),解析不到用默认图标 |

命令的实现在代码里登记:`onLoad` 里调 `context.commands.register(id) { … }`。**清单里声明了的命令必须在代码里登记实现**,否则第一次用到时按插件加载失败处理;反过来,登记了清单里没有的命令 id 也是错误(`onLoad` 直接失败)。

## menus(菜单挂载)

把命令挂到界面的某个位置。`command` 必须指向本插件 `commands` 里已有的 `id`,装包时会校验。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `location` | 字符串 | 是 | 挂在哪,取值见下表 |
| `command` | 字符串 | 是 | 本插件 `commands` 里的 `id` |
| `when` | 对象 | 否 | 显示条件,全部满足才显示;省略表示总是显示 |

六个 `location`:

| location | 出现在哪 | `when` 可用条件 |
|---|---|---|
| `editor.more` | 编辑器「更多」菜单 | projectKind、fileExtensions、fileNames |
| `editor.toolbar` | 编辑器顶部工具栏(图标按钮) | 同上 |
| `fileTree.context` | 文件树长按菜单(`file` = 被长按的文件) | 同上 |
| `project.actions` | 编辑器右上角「更多」菜单最前面的项目动作区(和项目类型声明的动作放在一起) | projectKind |
| `tools.page` | 「工具」页的卡片 | 无 |
| `settings.main` | 「设置」页的卡片 | 无 |

`when` 只支持这三种条件:

- `"projectKind": "<类型id>"` — 当前项目类型等于它才显示;没有打开项目时不显示。
- `"fileExtensions": [".go", ".md"]` — 当前文件扩展名(带点,不分大小写)命中其一才显示;没有当前文件时不显示。
- `"fileNames": ["Makefile"]` — 当前文件名完全相等才显示。

**注意:`when` 只能表达「项目类型 / 文件扩展名 / 文件名」这三种静态条件**,表达不了「构建中」「有任务在跑」这类运行状态。不要试图用 `when` 做动态显隐。

## views(视图)

视图是插件自己画的界面。清单里声明它出现在哪个位置(容器),代码里登记它画什么。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 本插件内唯一 |
| `title` | 字符串 | 否 | 标题,省略等于空字符串 `""`。`screen` 容器打开全屏时宿主读这个值:**空字符串就不显示顶栏,宿主也不给系统栏留位置**(全屏沉浸,返回靠系统返回手势 / 按键与视图里的返回处理,状态栏和导航栏的留白要视图自己加),非空则显示带标题与返回箭头的顶栏并由宿主留好系统栏的位置;其他容器不受影响。视图运行中调 `scope.setTitle` 只改标题文字,不会让打开时已隐藏的顶栏重新出现 |
| `icon` | 字符串 | 否 | 图标名(见 [icons.md](icons.md)) |
| `container` | 字符串 | 否 | 容器,省略默认 `sheet`。取值:`sheet`(底部弹层)、`page`(主界面整页,切换深色模式 / 旋转屏幕时保留、不会被关闭)、`screen`(全屏独立界面,打开时按 `title` 决定有没有顶栏)、`editor.panel`(编辑器左侧抽屉的新页签)、`editor.output`(编辑器底部日志弹窗的新页签)、`editor.side`(编辑器内从右侧滑入的面板,由 `ui.openSide` 打开) |

限制与细节:

- `editor.panel` / `editor.output` **每个插件最多 2 个**,超出的自动按 `page` 处理。
- 清单里声明的视图必须在代码里登记实现;代码里也可以登记清单里没声明的视图 id,供本插件自己用 `ui.openPage` 等打开。
- 用哪个容器出现,由清单 `container` 决定;用命令打开时(`ui.openSheet` / `openPage` / `openScreen` / `openSide`)由调用的方法决定。

## assistant(AI 助手入口)

把本插件登记为宿主的 AI 助手:编辑器工具栏的 AI 按钮、选中文本弹条、错误面板等 AI 入口交给它。可选对象,写法与宿主行为见 [extension-points.md](extension-points.md) 的「AI 助手」一节。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `name` | 字符串 | 否 | 助手显示名,默认用插件 `name`,最长 20 个字 |
| `open` | 字符串 | 是 | 打开助手面板的命令 |
| `explain` | 字符串 | 否 | 解释选中代码的命令 |
| `fix` | 字符串 | 否 | 修复当前文件诊断的命令 |
| `settings` | 字符串 | 否 | 打开助手设置的命令 |

四个命令都必须是本插件 `commands` 里已声明的命令;可选的不提供就删掉字段,不能写空白。

## homeTabs(首页标签)

在首页底部加一个标签页。可选数组,**每个插件最多 1 个**。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 本插件内唯一 |
| `title` | 字符串 | 是 | 标签文字,1–6 个字 |
| `icon` | 字符串 | 是 | 宿主图标集里的名字(见 [icons.md](icons.md)) |
| `view` | 字符串 | 是 | 本插件 `views` 里 `container` 为 `page` 的视图 id |

标签内容直接渲染该视图,细节见 [extension-points.md](extension-points.md) 的「首页标签」一节。

## homeCards(首页卡片)

在首页「项目」标签加快捷卡片。可选数组,**每个插件最多 3 个**。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 本插件内唯一 |
| `title` | 字符串 | 是 | 卡片标题,1–12 个字 |
| `description` | 字符串 | 是 | 一句话描述,最长 40 个字 |
| `icon` | 字符串 | 是 | 宿主图标集里的名字(见 [icons.md](icons.md)) |
| `command` | 字符串 | 是 | 本插件 `commands` 里已声明的命令 id |

卡片位置与点击行为见 [extension-points.md](extension-points.md) 的「首页卡片」一节。

## tutorials(教程)

给自己的功能写教程,统一显示在首页的「学习」页里。可选数组,**每个插件最多 5 个**,需要 `"api": 3`。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 本插件内唯一,小写字母、数字、短横线 |
| `title` | 字符串 | 是 | 教程名,最多 20 个字 |
| `summary` | 字符串 | 否 | 一句话简介;不写时显示「插件名 · N 课」 |
| `category` | 字符串 | 否 | 在学习页里归到哪个分组(如 `App 界面`);不写就用插件名 |
| `lessons` | 数组 | 是 | 至少一课 |

每一课:

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 教程内唯一,小写字母、数字、短横线 |
| `title` | 字符串 | 是 | 课名 |
| `file` | 字符串 | 是 | Markdown 文件,相对于插件包的 `assets/` 目录,必须以 `.md` 结尾,不能是绝对路径或含 `..` |

```jsonc
"tutorials": [
  {
    "id": "designer-basics",
    "title": "可视化设计器入门",
    "summary": "拖组件、改属性、接事件",
    "category": "App 界面",
    "lessons": [
      { "id": "open", "title": "打开设计器", "file": "tutorials/designer-basics/01-open.md" }
    ]
  }
]
```

课程文件是 Markdown 的一个子集:`#` `##` `###` 标题各开一节,段落里支持 `**粗体**` 和 `` `行内代码` ``,`- ` 开头的是列表项,```` ``` ```` 围起来的是代码块,`> ` 开头的是提示框。写法细节和在学习页里的样子见 [extension-points.md](extension-points.md) 的「教程」一节。

## tools(工具)

工具是「输入一段内容 + 可选参数 → 返回一段结果」的处理,用户在编辑器里点开一个工具弹窗来用。入口默认在编辑器右上角「更多」菜单的尾部;想放到编辑工具栏(撤销、重做那一行),或者两处都放,用 `showIn`。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 本插件内唯一 |
| `name` | 字符串 | 是 | 显示名 |
| `icon` | 字符串 | 否 | 图标名(只有「更多」菜单里的入口带图标,工具栏上的入口是纯文字) |
| `description` | 字符串 | 否 | 描述 |
| `showIn` | 字符串数组 | 否 | 入口放在哪:`toolbar`(编辑工具栏,撤销、重做那一行)/ `more`(编辑器「更多」菜单)。不写等于 `["more"]`;两个都写就两处都有。写了就需要 `"api": 4` |
| `fields` | 数组 | 否 | 参数表单,结构见下面「表单字段」 |
| `timeoutMs` | 数字 | 否 | 处理超时,默认 60000(1 分钟),超时按失败显示。写了就必须大于 0 |

工具的实现:`context.tools.register(id) { input, options -> … }`。表单字段的值经 `options` 传进来(键 = 字段 `id`,值是字符串;开关是 `"true"` / `"false"`)。

```jsonc
"tools": [
  { "id": "word-count", "name": "字数统计", "description": "统计字符数", "showIn": ["toolbar"], "timeoutMs": 30000 }
]
```

## 表单字段(tools 与 projectTemplates 通用)

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 字段名,值按这个键传给代码 |
| `title` | 字符串 | 是 | 显示的标签 |
| `type` | 字符串 | 否 | `text`(文本框,默认)、`select`(单选)、`boolean`(开关)、`image`(选图片,只能用在 `projectTemplates` 里,见下面「图片字段」) |
| `default` | — | 否 | 默认值 |
| `placeholder` | 字符串 | 否 | 输入框占位文字(图片字段显示为说明文字) |
| `required` | 布尔 | 否 | `text` 类型:为 true 且留空时不能提交 |
| `pattern` | 字符串 | 否 | `text` 类型:正则,输入不匹配则不能提交。必须是合法正则:非法正则**安装时直接拒绝**;万一进了宿主,按「没有 pattern」处理(不再拦输入) |
| `auto` | 字符串 | 否 | `text` 类型:没改过之前,这个字段跟着别的字段自动填。值是模板串,`{{<字段id>}}` 换成那个字段当前的值,`{{slug:<字段id>}}` 换成它的小写英文数字串(见下面「自动填写」)。用户手动改过这个字段后就不再自动变;来源字段还空着时它也先空着(显示占位文字)。写法必须是完整的 `{{…}}`,引用的字段必须在同一个模板的 `fields` 里,否则**安装时直接拒绝** |
| `options` | 数组 | `select` 必填 | 每项 `{ "value": "…", "label": "…" }`,取 `value`,界面显示 `label`;`label` 可省略,缺省用 `value` |

**自动填写**(`auto`):`slug` 只保留英文字母、数字和下划线并转小写(`Todo List` → `todolist`,`my_site` 保持 `my_site`);数字或下划线开头时前面补 `app`(`2 Player` → `app2player`);一个英文字母数字都没有时用 `app` 加 5 位稳定短摘要(`我的应用` → `appec299`,同样的名字永远得到同样的结果,不同的名字基本不重复)。典型用法:包名字段写 `"auto": "com.gs.{{slug:appName}}"`,用户只填应用名称,包名自动跟着变,想改再改。

## projectTemplates(项目模板)

出现在「新建项目」弹窗的模板网格里(内置模板排前面,插件模板排后面)。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 本插件内唯一 |
| `title` | 字符串 | 是 | 模板名 |
| `icon` | 字符串 | 否 | 图标名 |
| `description` | 字符串 | 否 | 一句话描述 |
| `fields` | 数组 | 否 | 创建时让用户填的表单,结构同上面「表单字段」 |
| `directory` | 字符串 | 否 | 模板文件目录,插件目录下的相对路径。创建项目时整个目录拷贝到新项目根 |
| `projectNameField` | 字符串 | 否 | 用哪个 `text` 字段的值当项目名(项目文件夹名、项目列表里显示的名字)。写了它,弹窗就不再单独问「项目名称」,项目名按文件夹名校验(可以用中文、空格,不能含 `/ \ : * ? " < > |`,最长 64 个字);不写时项目名照旧必须是字母、数字、下划线。注意这种模板的 `{{projectName}}` 可能是中文:需要英文标识符的地方(如 `go.mod` 的 `module`)别用它,写个固定名字 |
| `config` | 对象 | 否 | 创建项目时写进项目配置的键值;键是点路径(如 `app.app_name`),值支持占位符。任意点路径都会写进项目配置(`app.*` 对应配置里的 `app` 段;`app.app_name` / `app.package_name` 留空时回退项目名 / `com.gs.<项目名的英文数字串>`;`demo.framework` 这类自造前缀写到独立的段);之后用户在 IDE 里保存项目配置,不会丢掉插件写进去的键 |
| `afterCreate` | 字符串数组 | 否 | 项目创建后,在项目根目录依次执行的容器内 shell 命令(环境包含已安装的全部工具链),每条命令最多 10 分钟。创建与执行期间主界面右下角显示「正在创建 <项目名>」浮标。失败分两种:**模板文件生成失败** → 删除半成品目录、不写项目配置、不进入项目,提示失败原因;**afterCreate 命令失败或超时** → 项目保留、项目配置照常写入、照常进入项目,只提示是哪条命令失败了(可以进项目后手动重跑) |

**占位符**:模板目录里的文件名和 UTF-8 文本内容会被替换——`{{projectName}}` 换成项目名,`{{<字段id>}}` 换成用户填的值。目录拷贝的几个细节:符号链接(文件或目录)不拷贝;字段值里含 `..` 时直接拒绝创建;二进制与非 UTF-8 文件原样拷贝、不重新编码。

**图片字段**(`type = "image"`,只支持 `projectTemplates`):弹窗里显示一张缩略图和「更换」按钮,点开系统相册选图。`default` 必填,是模板目录里一张图片的相对路径(如 `icon.png`),它同时是这张图在**新项目里**的路径:不选图,项目里就是模板自带的这张;选了图,宿主把选中的图按比例缩放、居中裁成正方形、压成 192×192 的 PNG,覆盖写到这个路径。字段本身的值就是这个相对路径,方便在 `config` 里引用(如 `"app.icon_path": "{{icon}}"`)。

注意:`config` 写进项目配置的值没有设置界面;要让用户以后能改,做成 `configuration` 里 `scope = "project"` 的设置项。

## projectKinds(项目类型)

告诉宿主「这类项目长什么样、能做什么动作」。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 类型 id,菜单 `when.projectKind` 与它比较 |
| `title` | 字符串 | 是 | 显示名 |
| `template` | 字符串 | 否 | 关联的模板 id(本插件或任何插件声明的模板)。装包时校验必须存在 |
| `icon` | 字符串 | 否 | 项目列表里的图标 |
| `markers` | 字符串数组 | 否 | 特征文件名(如 `demo.config.json`) |
| `actions` | 对象 | 否 | 动作 → 命令 id。键只能是 `run` / `build` / `preview` / `pack` / `design`,值是本插件 `commands` 里的 `id`;未声明的动作不出现 |

动作出现在哪:`run` 绑到编辑器顶栏的运行按钮;其余动作(`build` / `preview` / `pack` / `design`)放在编辑器右上角「更多」菜单的最前面,和 `project.actions` 位置的菜单项排成一组,同一命令只出现一次。

项目类型的判定顺序:① 项目配置里的 `template` 等于某类型的 `template`;② 项目根目录同时存在某类型的全部 `markers`;③ 都不命中则为内置类型 `go`。

另外,项目不一定有 `go.mod`:目录下有 `go.mod` **或** `.gostudio/.gostudio-project.json` 之一,就算 GoStudio 项目。内置的「构建 / 测试 / tidy」菜单项按**当前项目根有没有 `go.mod`** 出现(有就出现,不管项目类型 id 是什么;比如「App 界面」项目类型是 `app-ui-project`,但有 `go.mod`,三条照样出现),构建 / 测试 / tidy 进行中时这三条都不出现。

## languages(语言)

给编辑器加一门语言的高亮、注释符和语言服务。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 语言 id |
| `name` | 字符串 | 是 | 显示名 |
| `extensions` | 字符串数组 | 否 | 文件扩展名(带点,如 `".demo"`) |
| `fileNames` | 字符串数组 | 否 | 特定文件名(如 `"Demofile"`) |
| `grammar` | 字符串 | 否 | TextMate 语法文件,插件目录下的相对路径(如 `"assets/demo.tmLanguage.json"`) |
| `configuration` | 字符串 | 否 | 语言配置文件(缩进、折叠等),相对路径 |
| `lineComment` | 字符串 | 否 | 行注释符(如 `"//"`)。有它编辑器才出现「切换行注释」 |
| `blockComment` | 字符串数组 | 否 | 块注释符,两项:`["/*", "*/"]` |
| `lsp` | 对象 | 否 | 语言服务(Language Server,提供补全、跳转、诊断等),见下 |

`lsp` 对象:

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `command` | 字符串数组 | 是 | 启动命令(argv 数组),在容器内执行,走标准输入输出 |
| `extensions` | 字符串数组 | 否 | 这个语言服务接管的扩展名;省略取外层 `extensions`。写了多个扩展名时,每个扩展名各自一条语言服务连接(互不共享,一个扩展名下的文件出问题不会影响另一个) |
| `initializationOptions` | — | 否 | 传给语言服务的初始化参数(JSON 值) |
| `requiresToolchain` | 字符串 | 否 | 依赖的工具链 id;未安装时该语言服务不启动 |

文件的打开顺序:先按 `fileNames` 精确匹配,再按 `extensions`(小写)匹配;都不命中按纯文本处理(**不会**默认当成 Go)。

## toolchains(工具链)

声明一个可安装的环境(如 Node.js),宿主会把它并入工具页,装好后把它的 PATH 与环境变量注入构建、终端、语言服务和插件进程。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | **全局**唯一(见下面注意) |
| `name` | 字符串 | 是 | 显示名 |
| `category` | 字符串 | 否 | 分组:`core`(核心组件)、`languageServer`(语言服务器)、`development`(开发工具)。省略默认 `development` |
| `description` | 字符串 | 否 | 描述 |
| `version` | 字符串 | 否 | 声明的版本号(探测不到实际版本时显示它) |
| `path` | 字符串数组 | 否 | 追加到容器内 PATH 的目录 |
| `env` | 对象 | 否 | 合并进命令环境的变量(值必须是字符串) |
| `requires` | 字符串数组 | 否 | 前置工具链 id,安装前自动先装 |
| `detect` | 对象 | 否 | 「已安装」的判定,两种写法二选一,见下 |
| `install` | 对象 | 否 | 安装配方,三种之一,见下 |
| `uninstall` | 对象 | 否 | 卸载配方,三种之一;不声明则只能安装不能卸载 |

**`id` 是全局的**:不同插件声明同一个 `id` 表示**同一套**工具链(例如两个插件都需要 `node`,只写一份就行,用户不会装两份)。配方不一致时,以先登记的为准并记日志。

`detect` 两种写法:

```jsonc
{ "file": "/usr/local/node/bin/node" }          // 文件存在即已安装,版本取 version 字段
{ "command": ["node", "--version"], "outputPattern": "v([0-9.]+)" }  // 在容器内执行(最多 10 秒),第一个捕获组作为版本
```

边界行为:写了 `detect`,就必须 `file`、`command` 恰好给一个——同时写或两个都没写都会在安装时被拒。`outputPattern` 的第一个捕获组作为已安装版本,没有捕获组时取整个匹配;正则编译失败或匹配不到时按「探测不到」处理。

`install` / `uninstall` 配方(`type` 决定):

```jsonc
// archive:下载并解开一个压缩包(stripComponents 去掉几层目录,省略时默认 0)
{ "type": "archive", "url": "https://…", "mirrors": ["https://镜像…"],
  "sha256": "校验和", "stripComponents": 1, "target": "/usr/local/node" }
// archive 也可用插件自带文件:不写 url,写 "asset": "assets/node.tar.gz"(插件目录相对路径)

// apk:经容器内包管理器安装
{ "type": "apk", "packages": ["zig"] }

// script:在容器内执行一段 shell 命令(环境含全部已安装工具链)
{ "type": "script", "command": "apk add zig" }

// delete:卸载专用,删掉 target 目录
{ "type": "delete", "target": "/usr/local/node" }
```

`target` 是**容器内**的绝对路径:以 `/home/gostudio/` 开头的对应宿主的 gostudio 目录,以 `/home/` 开头的对应宿主的 home 目录,其余对应容器根文件系统内的路径。宿主有删除护栏:`target` 不允许是根目录、gostudio 目录、home 目录本身,也不允许是 `projects`、`plugins`、`plugin-data` 这类受保护目录。

注意:`apk` 卸载配方走容器内的包管理器,它可能把不再被其他包依赖的包**连带删除**——多个工具链共用同一个 apk 包时,卸载一个可能把另一个的依赖拆掉。插件作者尽量让工具链各用各的包,或用 `requires` 把依赖关系声明清楚;被连带删掉时用户在工具页重新安装即可恢复。

## configuration(设置项)

声明设置,宿主自动渲染界面,你只管声明。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `key` | 字符串 | 是 | 设置键,代码里用它读写 |
| `title` | 字符串 | 是 | 显示名 |
| `description` | 字符串 | 否 | 说明文字 |
| `type` | 字符串 | 否 | `boolean`、`string`、`number`、`select`。省略默认 `string` |
| `default` | — | 否 | 默认值;用户没改过时代码里读到的就是它 |
| `options` | 数组 | `select` 必填 | `{ "value": "…", "label": "…" }` 数组 |
| `scope` | 字符串 | 否 | 作用域:`plugin`(插件级,显示在插件详情页,默认)、`editor`(显示在「编辑器设置」页的插件分组)、`project`(按项目保存,代码里经 `settings.forProject` 读写) |

## settingsPages(设置页)

在插件详情页显示「插件设置 >」入口,点开跳到你的一个视图。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | 字符串 | 是 | 本插件内唯一 |
| `title` | 字符串 | 是 | 入口文字 |
| `view` | 字符串 | 是 | 本插件 `views` 里已有的视图 id,装包时校验 |

## 安装时会校验什么

任一不满足,拒绝安装并给出原因:

1. 代码插件必须有 `api` 和 `entry`;`code.jar` 存在且至少含一个 `classes*.dex`。
2. `api` 必须是正整数,且不大于宿主的接口等级(否则提示「需要更新 App」)。
3. `id` 不能叫 `builtin`、符合点分小写格式、与目录名一致;`version` 是 `x.y.z` 语义化版本。
4. 同一类贡献里 `id` 不得重复(命令、视图、工具、项目模板、项目类型、语言、工具链、设置页各自查重;设置项按 `key` 查重)。
5. 引用完整:`menus[].command`、`projectKinds[].actions.*` 必须能在本插件 `commands` 里找到;`settingsPages[].view` 必须能在 `views` 里找到;`projectKinds[].template` 非空时,必须在全部已登记模板里能找到。
6. `timeoutMs` 必须大于 0;表单字段的 `pattern` 必须是合法正则、`type` 必须是 `text` / `select` / `boolean`;工具写了 `showIn` 时,取值只能是 `toolbar` / `more`,数组不能为空,并且 `api` 至少是 4。
7. 枚举取值必须合法:视图 `container`、菜单 `location`、设置 `type` / `scope`、工具链 `category`;`actions` 里五个动作之外的键。
8. 工具链:写了 `detect` 就必须 `file`、`command` 恰好给一个;`delete` 配方(安装或卸载)必须有 `target`;`apk` 配方的 `packages` 必须是合法包名;`env` 的值必须是字符串。

构建阶段(`./gradlew buildPlugin`)会先校验上面 1–8 条里的大部分内容:必填字段与类型、`id` 格式且不叫 `builtin`、同一类贡献查重、引用关系、`version` 是 `x.y.z`、`timeoutMs` / `api` / `pattern`、枚举取值(包括 `container` / `location` / 字段 `type` 这类字段显式写成空字符串 `""` 的情况)、`detect` 二选一、配方 `type` 与各配方的必填项(`script.command`、`apk.packages`、`delete.target`)、`env` 的值类型、`lsp.command`。

只有这几项留到装进 App 时才判断:① `code.jar` 存在且至少含一个 `classes*.dex`;② `id` 与包内顶层目录名一致;③ `projectKinds[].template` 指向的模板真实存在(模板可能由别的插件提供);④ `api` 是否超过当前宿主等级(取决于用户装的 App 版本);⑤ 工具 `showIn` 的取值、空数组,以及写它时要求的 `api ≥ 4`(构建脚本里的清单校验还不查 `showIn`)。
