# GoStudio 插件开发模板(Kotlin)

一个独立的 Gradle 工程,不依赖 GoStudio 仓库的其他模块。一条命令打出能装进 App 的插件包:

```bash
./gradlew buildPlugin        # Linux/macOS;Windows 用 gradlew.bat,或写成 bash gradlew buildPlugin
```

产物在 `dist/<插件id>-<版本>.zip`。构建过程自动做五项校验,不通过会失败并给出中文提示:

1. `plugin/manifest.json` 合法:必填字段齐全;`id` 点分小写、不能叫 `builtin`;`version` 是 `x.y.z`;同一类贡献里 `id` 不得重复;`menus` / `projectKinds[].actions` / `settingsPages` 的引用能在本插件 `commands` / `views` 里找到;`container`、`scope`、`type`、`category`、`location` 这些枚举取值合法(显式写成空字符串也会被拦);`tools` 的 `timeoutMs`、代码插件的 `api` 必须大于 0;表单字段的 `pattern` 必须是合法正则;工具链写了 `detect` 就必须 `file`、`command` 二选一,`env` 的值必须是字符串,安装 / 卸载配方必须有合法的 `type`,`script.command`、`apk.packages`、`delete.target` 不能缺;语言声明了 `lsp` 就必须有非空的 `lsp.command`。这些规则与 App 安装时的一致;只有 `code.jar` 存在性、`id` 与目录名一致、`projectKinds[].template` 指向的模板存在、`api` 不超过宿主等级这四项要到装包时才判断。
2. 入口类在 dex 里,且它自己(或它的父类链上)实现了 `com.jmwl.gostudio.pluginapi.GostudioPlugin`。
3. 你自己的代码没有写进宿主保留包名(kotlin、kotlinx.coroutines、androidx.compose、androidx.appcompat / core / activity / lifecycle / drawerlayout、com.google.android.material、com.android.apksig、com.jmwl.gostudio.pluginapi)——写进去真机会与宿主里那份冲突。依赖里的类不检查:父优先的类加载用不到它们,宿主自带的依赖打包时本来也会被排除。
4. `code.jar` 里没有引用图标库 `androidx.compose.material.icons`(不在保留清单里,正式版会崩)。要图标:用 `ui.icon("名字")`,或用 `ImageVector.Builder` 把图标写成代码。引用来自第三方依赖时,报错会列出是哪个库。
5. dex 引用到的每个类型,要么在 dex 里有定义(本模块 + 随包打包的依赖),要么属于宿主运行时(android.jar 里的全部类,含 java/android/org.json 等)或保留清单里的库——引用了谁都不提供的类会在这里拦下,避免真机 `NoClassDefFoundError`。

**依赖规则:**下面这些构件宿主已经自带,写成 `compileOnly`(只参与编译,不随包):

- `org.jetbrains.kotlin:kotlin-stdlib*`
- `org.jetbrains.kotlinx:kotlinx-coroutines-core`(及 `-android`)
- `androidx.compose` 的 runtime / ui(含 ui-graphics 等)/ foundation / animation / material3 / material-ripple(模板已用 enforcedPlatform 把 Compose 版本钉死)
- `com.google.android.material:material`
- `androidx.appcompat`、`androidx.core`(core / core-ktx)、`androidx.activity`、`androidx.lifecycle`(常用几个)、`androidx.drawerlayout`
- `com.android.tools.build:apksig`
- 插件接口 `libs/plugin-api.jar`

同一家还有宿主**没有**带的构件,比如 `kotlin-reflect`、`kotlinx-coroutines-guava / rx2 / rx3 / play-services`、compose 的 `material3-adaptive` / `material3-windowsizeclass`——这些照常写 `implementation`,会随插件一起打进 `code.jar`。`androidx.navigation` 宿主也不保留,但它带资源文件、资源不随插件包分发,不建议用。

图标库 `androidx.compose.material.icons` 不能靠 `implementation` 解决:插件代码不得引用它(打包校验会拒绝,见上面第 4 条)。

其他第三方库正常写 `implementation`,会随插件一起打进 `code.jar`。注意:**依赖只支持 Maven 坐标**,`files(...)` / `project(...)` 形式的依赖不会随包(构建会警告);**只打包类**——资源文件、`META-INF/services`、原生库(.so)与依赖里的内嵌 jar 不会随包,构建日志会逐个依赖提示;不同依赖带同名类时构建直接失败;自己的代码不要写进上面这些库的包名里(构建会拦)。

插件代码的命名风格没有强制约定(仓库的 PascalCase / 下划线约定只管宿主与内部模块代码);模板自带的冒烟插件用驼峰,官方示例用下划线,都可以。

## 前置条件

- JDK 17 及以上。
- Android SDK(compileSdk 36),`d8` 与 `dexdump` 来自 `build-tools`。
- SDK 的定位顺序:本目录 `local.properties` 的 `sdk.dir` → 向上级目录找 `local.properties`(找到会自动生成本目录的 `local.properties`,只写一行 `sdk.dir`)→ 环境变量 `ANDROID_HOME`。都没有时构建会报错,按提示设置即可。`local.properties` 不入库。

## 生成插件接口 jar

`libs/plugin-api.jar` 不入库。在 GoStudio 仓库根目录执行一次:

```bash
./gradlew :modules:plugin-api:exportSdk
```

它会生成 `examples/plugins-kotlin/template/libs/plugin-api.jar`(插件公开接口的编译 jar)。单独拿到这个模板目录时,把任意 GoStudio 仓库导出的 `plugin-api.jar` 放进 `libs/` 即可;这个 jar 缺失时构建会直接报错提醒。

## 版本对应

模板锁定的版本必须与宿主一致(见 `gradle/libs.versions.toml`):Kotlin 2.3.10、AGP 8.13.0、Compose BOM 2025.10.01、kotlinx-coroutines 1.10.2、compileSdk 36、minSdk 26、JVM 17。宿主升级这些版本后,模板同步更新。

## 目录说明

```
plugin/manifest.json   插件清单(id、entry、commands、views 等)
plugin-assets/         插件资产,打进 zip 的 <id>/assets/
src/main/kotlin/       插件代码(Kotlin,编译后经 d8 变成 code.jar)
libs/                  plugin-api.jar(生成,不入库)
dist/                  产物目录(不入库)
```

## 打包流程

`buildPlugin` 依次做:release 编译 → 解出本模块的 .class(排除 R 类),再把 `implementation` 依赖的类解出来(`.jar` 直接解;`.aar` 先解出其中的 `classes.jar`),两类一起排除宿主自带的构件后交给 `d8 --release --min-api 26` 出 `classes*.dex` → 五项校验 → 把 `classes*.dex` 压成 `code.jar`,连同 `manifest.json`、`plugin-assets/` 压成 `dist/<id>-<版本>.zip`。dex 多于一个时按 `classes.dex`、`classes2.dex`… 排进 `code.jar`。

zip 结构(顶层目录名必须等于清单 `id`):

```
<id>/
├── manifest.json
├── code.jar
└── assets/
```

## 本仓库自带的冒烟插件

`src/main/kotlin/com/gostudio/smoke/` 是一个最小插件(`com.gostudio.smoke`,`loadAtStartup: true`),`onLoad` 往自己的键值存储写一组键,用于真机验证加载链路与进程链路:loaded、app_version、api_level、plugin_dir_exists、assets_dir_exists、run_exit、run_out、process_stop_exit、process_out_lines、process_err_lines、process_err_first、process_channels_closed、smoke_command(执行命令 `smoke` 后)。

## 发布

见 [docs/plugins/publishing.md](../../../docs/plugins/publishing.md):fork gostudio-plugins 仓库,放 zip、在 `index.json` 加条目、发 PR。
