# 兼容性:接口等级、宿主自带的库、依赖怎么写

这篇回答三个问题:哪些库宿主已经带了(你的依赖该怎么写才不冲突);宿主升级之后你的插件要不要改;「接口等级」是什么意思。

## 结论先行

1. **宿主自带的库写 `compileOnly`**,你自己的第三方库写 `implementation`(会随插件包分发)。写反了不用等真机——构建时(`./gradlew buildPlugin`)就会报错拦下。
2. 插件接口**只加不改**:老插件在新版宿主上继续能用;用到新能力才需要在清单里把 `api` 调大。
3. 宿主大版本升级(换了 Kotlin / Compose 版本)后,**重新用新模板编译一次**插件再发布,平时不用动。

## 依赖怎么写

### 宿主保留清单(这些库必须 `compileOnly`)

(下表里 okhttp3 / okio / gson 三行比较特殊:写 `compileOnly` 或 `implementation` 都可以——写 `implementation` 时类会随包带上,但父优先类加载仍会先用宿主那份,两份同名类不会混用出错。)

下面这些**构件**(以 Maven 坐标计,不是整组包名)宿主 App 里已经有一份,并且**正式版的代码混淆会原样保留它们**(不改名、不裁剪)。你的插件按原始类名引用它们就行,不需要也不允许打进插件包:

| 库 | Maven 坐标 | 用途 |
|---|---|---|
| 插件接口 | `libs/plugin-api.jar` | `GostudioPlugin`、`PluginContext` 等全部公开接口 |
| Kotlin 标准库 | `org.jetbrains.kotlin:kotlin-stdlib*` | Kotlin 语言运行时 |
| 协程 | `org.jetbrains.kotlinx:kotlinx-coroutines-core`、`kotlinx-coroutines-android` | 挂起函数、Flow、Channel |
| Compose | `androidx.compose.runtime`、`androidx.compose.ui`(含 ui-graphics / ui-text 等)、`androidx.compose.foundation`、`androidx.compose.animation`、`androidx.compose.material3`、`androidx.compose.material:material-ripple` | 界面 |
| Material 组件 | `com.google.android.material:material` | 原生 Material 控件 |
| AndroidX 基础库 | `androidx.appcompat`、`androidx.core`(core / core-ktx)、`androidx.activity`、`androidx.lifecycle`(runtime / viewmodel / livedata 等常用几个)、`androidx.drawerlayout`、`androidx.cardview` | Activity、生命周期等 |
| APK 签名库 | `com.android.tools.build:apksig` | 打 APK 用 |
| HTTP 客户端 | `com.squareup.okhttp3:okhttp`、`com.squareup.okio:okio` | 网络请求(okhttp 的运行依赖就是 okio) |
| JSON 解析 | `com.google.code.gson:gson` | Gson 反射解析(带 TypeToken 泛型的用法两边都可用) |
| 界面工具包 | `compileOnly(project(":modules:ui-kit"))` | 包 `com.jmwl.gostudio.ui.theme.*`(`app_theme_provider.colors` 色板、`motion` 动效参数)与 `com.jmwl.gostudio.ui.components.*`(`sub_page_top_bar` 顶栏、`entrance_slide_up` / `entrance_pop` 入场动效、`page_motion` 子页面推入 / 返回转场、`highlight_code` 代码着色、`gostudio_code_editor` 代码编辑器、`app_text_field` 文本输入框),界面风格与宿主一致。文本输入框统一用 `app_text_field`:没有边框的填充样式,颜色取自 App 主题,不要自己给输入框配边框 |

同一家还有宿主**没有**带的构件,别写 `compileOnly`,写 `implementation` 随包分发:比如 `org.jetbrains.kotlin:kotlin-reflect`、`org.jetbrains.kotlinx:kotlinx-coroutines-guava / rx2 / rx3 / play-services`、compose 的 `material3-adaptive` 与 `material3-windowsizeclass`。`androidx.navigation` 宿主也不保留,但它带的资源文件不随插件包分发,实际用起来容易缺资源,不建议在插件里用。

例外提醒:**图标库 `androidx.compose.material.icons` 不在上面这份清单里**,插件代码不得引用它(见 [icons.md](icons.md)),也不能靠写 `implementation` 解决——打包校验发现引用了 `androidx.compose.material.icons/` 会直接拒绝;用了图标库的第三方 Compose 库同样在插件里用不了。Compose 其他部分(runtime / ui / foundation / material3 等)都在清单里,正常用。

模板工程已经把这些全配成 `compileOnly`(Compose 版本用 Compose BOM 钉死),你一般不用动。

界面工具包里最常用的是代码编辑器组件,用法:

```kotlin
gostudio_code_editor(Modifier.fillMaxSize(), initialText = "package main", onReady = { editor ->
    // editor 是 sora-editor 的 CodeEditor,可继续调它的 API
})
```

`editor` 是 sora-editor 的 `CodeEditor`(要用它还得写 `compileOnly(project(":modules:sora-editor"))`);创建编辑器的工厂由宿主提供,已带 Go 语法高亮,并应用用户在「编辑器设置」里选的配色与行为设置,你不用(也不应该)自己 new `CodeEditor` 再调一遍这些设置。

### 你自己的第三方库写 `implementation`

`implementation` 声明的依赖及其传递依赖会随插件包一起打进 `code.jar`。比如 `kotlin-reflect`、`kotlinx-serialization` 宿主没有带,写 `implementation` 即可。OkHttp、OkIO、Gson 在上面的保留清单里:写 `compileOnly` 最干净;写 `implementation` 也允许,运行时父优先类加载保证用的仍是宿主那份。

打包时的行为,几点要知道:

- **依赖只支持 Maven 坐标**:`files(...)` / `project(...)` 形式的依赖不会随包,构建会警告。
- **按「具体的库」排除宿主自带的**,不是按包名:宿主没带的库(如 `kotlin-reflect`)会完整随包,即使它里面有 `kotlin/reflect/…` 这样的类名。
- **只打包类**。依赖里的资源文件、`META-INF/services` 声明、原生库(`.so`)、内嵌 jar 不随包,构建日志会逐个依赖提示。依赖靠这些才能工作的(如 JDBC 驱动、带 native 的库),在插件里用不了。
- **不同依赖带同名类时构建直接失败**,并列出冲突,提示你去掉多余的依赖。
- 自己的代码不要写进上表的包名里(比如自建 `kotlin.xxx` 包),构建会拦;依赖里的类不做这个检查——父优先的类加载用不到它们,宿主自带的依赖打包时本来也会被排除。

### 类加载顺序

插件的类加载器是标准的**父优先**:先查宿主,查不到再查插件包里的类。所以宿主提供的库永远只有一份;就算依赖里混进了宿主也有的类,也只是用不到的冗余,不会冲突——宿主自带的依赖在打包时就会被排除,保持包干净。

## 接口等级(api level)

- 宿主在代码里声明它当前提供的插件接口等级:`PluginApi.LEVEL`(当前是 4)。
- 你的清单写 `"api": N`:宿主等级 ≥ N 才能启用,否则插件列表显示「需要更新 App 后使用」,市场里安装按钮也会禁用。
- 宿主每新增一类插槽或服务就把等级 +1,**只加不改**:已有函数签名、数据类字段不会变(新成员带默认实现,新字段带默认值)。所以面向等级 1 写的插件,在任何 ≥1 的新宿主上都能跑。

等级 4 新增的能力(用到才需要把清单 `api` 写成 4):

- 工具(`tools[]`)新增 `showIn`:选择工具的入口放在编辑工具栏、「更多」菜单,还是两处都有。不写 `showIn` 的插件不用改 `api`:入口仍在「更多」菜单。

等级 3 新增的能力(用到才需要把清单 `api` 写成 3):

- 清单新增 `tutorials`(插件自带教程,显示在学习页);服务新增 `context.tutorials`(读取所有已启用插件声明的教程)。

等级 2 新增的能力(用到才需要把清单 `api` 写成 2):

- 清单新增三节:`assistant`(AI 助手入口)、`homeTabs`(首页标签)、`homeCards`(首页卡片);视图容器新增 `editor.side`(编辑器侧边面板);权限取值新增 `secrets` / `editor` / `diagnostics`。
- 服务新增:`context.editor`(编辑器现场快照与错误诊断)、`context.secrets`(加密键值存储)、`context.peers`(查看其他已启用的插件)、`ui.openSide`(打开编辑器侧边面板)。
- 宿主保留清单新增界面工具包 `com.jmwl.gostudio.ui.theme.*` / `com.jmwl.gostudio.ui.components.*`(见上表)。

升级建议:

- 只用老能力 → `api` 保持小数字,覆盖的用户最广。
- 用了新能力 → `api` 写你实际需要的最低等级。
- 写大了不需要的高等级,等于把旧版 App 的用户挡在门外。

## 宿主升级后要做什么

| 宿主动了什么 | 你要做什么 |
|---|---|
| 新增插槽、新增服务(接口等级 +1) | 什么都不用做,老插件照常跑;想用新能力才升级 |
| 修改文档、修 bug | 什么都不用做 |
| 升级 Kotlin / 协程 / Compose / AGP 等版本 | 用新版模板(`examples/plugins-kotlin/template/`,版本与宿主同步更新)重新 `./gradlew buildPlugin`,把新 zip 发一版。不重编通常也能跑,但重编能保证字节码与宿主运行时匹配 |
| 接口等级变化(只加不改) | 想用新能力时,把清单 `api` 改成新等级,重编、发版 |

模板锁定的版本必须与宿主一致(模板自带 `gradle/libs.versions.toml`):Kotlin 2.3.10、AGP 8.13.0、Compose BOM 2025.10.01、kotlinx-coroutines 1.10.2、compileSdk 36、minSdk 26、JVM 17。宿主升级这些版本后,模板会同步更新——重新下载模板即可拿到新版本号。

## 本地数据与升级、卸载

- 插件升级 = 覆盖安装目录,**数据目录不动**,启用状态保留。
- 内置插件(随 App 发布)第一次释放时默认启用;之后随 App 升级拿到新版本时,**保持你当前的启用 / 停用状态**——你手动停用过的内置插件,升级后仍是停用的,不会被重新打开。
- 插件卸载 = 安装目录与数据目录都删除,它在内存里的设置缓存也一并失效;重新安装同一个插件后读到的是清单默认值。要持久保存的数据放 `storage` / `settings` / `workspace.projectFile`,不要写在安装目录里。
- 停用、卸载、升级都立即生效,没有「请重启」。
