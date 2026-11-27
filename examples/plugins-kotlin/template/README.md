# GoStudio 插件开发模板(Kotlin)

一个独立的 Gradle 工程,不依赖 GoStudio 仓库的其他模块。一条命令打出能装进 App 的插件包:

```bash
./gradlew buildPlugin
```

产物在 `dist/<插件id>-<版本>.zip`。构建过程自动做五项校验,不通过会失败并给出中文提示:

1. `plugin/manifest.json` 合法:必填字段齐全,`menus` / `projectKinds[].actions` / `settingsPages` 的引用能在本插件 `commands` / `views` 里找到;有 `entry` 时必须声明大于 0 的整数 `api`。
2. 入口类在 dex 里,且实现了 `com.jmwl.gostudio.pluginapi.GostudioPlugin`。
3. `code.jar` 里没有宿主保留清单里的类(kotlin、kotlinx.coroutines、androidx.compose、androidx.appcompat / core / activity / lifecycle / drawerlayout、com.google.android.material、com.android.apksig、com.jmwl.gostudio.pluginapi)——这些类打进包会与宿主里那份冲突。
4. `code.jar` 里没有引用图标库 `androidx.compose.material.icons`(不在保留清单里,正式版会崩)。要图标:用 `ui.icon("名字")`,或用 `ImageVector.Builder` 把图标写成代码。
5. dex 引用到的每个类型,要么在 dex 里有定义(本模块 + 随包打包的依赖),要么属于宿主运行时(android.jar 里的全部类,含 java/android/org.json 等)或保留清单里的库——引用了谁都不提供的类会在这里拦下,避免真机 `NoClassDefFoundError`。

**依赖规则:**下面这些库宿主已经自带,写成 `compileOnly`(只参与编译,不随包):

- `org.jetbrains.kotlin:kotlin-stdlib*`
- `org.jetbrains.kotlinx:kotlinx-coroutines-*`
- `androidx.compose.*` 全系(模板已用 enforcedPlatform 把 Compose 版本钉死)
- `com.google.android.material:*`
- `androidx.appcompat:*`、`androidx.core:*`、`androidx.activity:*`、`androidx.lifecycle:*`、`androidx.drawerlayout:*`
- `com.android.tools.build:apksig`
- 插件接口 `libs/plugin-api.jar`

其他第三方库正常写 `implementation`,会随插件一起打进 `code.jar`(例如 kotlin-reflect、okhttp、serialization)。注意:**只打包类**——资源文件、`META-INF/services`、原生库(.so)与依赖里的内嵌 jar 不会随包,构建日志会逐个依赖提示;不同依赖带同名类时构建直接失败;自己的代码不要写进上面这些库的包名里(构建会拦)。

## 前置条件

- JDK 17 及以上。
- Android SDK(compileSdk 36),`d8` 与 `dexdump` 来自 `build-tools`。
- SDK 的定位顺序:本目录 `local.properties` 的 `sdk.dir` → 向上级目录找 `local.properties` → 环境变量 `ANDROID_HOME`。
- 依赖的 `libs/plugin-api.jar` 不入库。在 GoStudio 仓库根目录执行一次:

```bash
GRADLE_USER_HOME=/home/admins/projects/GoStudio/.gradle-home ./gradlew :modules:plugin-api:exportSdk
```

它会生成 `libs/plugin-api.jar`(插件公开接口的编译 jar)。单独拿到这个模板目录时,把任意 GoStudio 仓库导出的 `plugin-api.jar` 放进 `libs/` 即可。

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

`buildPlugin` 依次做:release 编译 → 解出本模块的 .class(排除 R 类),再把 `implementation` 依赖的类解出来(`.jar` 直接解;`.aar` 先解出其中的 `classes.jar`),两类一起排除宿主保留清单里的类后交给 `d8 --release --min-api 26` 出 `classes*.dex` → 五项校验 → 把 `classes*.dex` 压成 `code.jar`,连同 `manifest.json`、`plugin-assets/` 压成 `dist/<id>-<版本>.zip`。dex 多于一个时按 `classes.dex`、`classes2.dex`… 排进 `code.jar`。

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

见 `docs/superpowers/specs/2026-11-26-plugin-platform-design.md` 第 13 节:fork gostudio-plugins 仓库,放 zip、在 `index.json` 加条目、发 PR。
