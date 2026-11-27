# 图标:用宿主图标集,或把图标写成代码

这篇解决「插件里想用个图标怎么办」。结论:**插件代码不得引用图标库 `androidx.compose.material.icons`**;要图标,用 `ui.icon("名字")` 取宿主图标集里的图标,宿主没有的就用代码画。

## 为什么不能直接用图标库

图标库**不在宿主正式版的代码保留清单里**(见 [compatibility.md](compatibility.md))。你引用了它,调试版碰巧能跑,正式版会直接崩。因此:

- 打包时(`./gradlew buildPlugin`)会检查 `code.jar`,发现引用图标库就直接构建失败,并提示改法;
- 清单里的图标不受影响——清单里写的是**图标名字符串**,由宿主按名字解析。

## 清单里写图标

`commands[].icon`、`views[].icon`、`tools[].icon`、`projectTemplates[].icon`、`projectKinds[].icon` 都是图标名字符串:

```jsonc
{ "id": "build", "title": "构建", "icon": "Build" }
```

名字从下面的宿主图标集里取;解析不到就显示默认图标(拼图样式),不报错。

## 代码里取图标:ui.icon(名字)

```kotlin
val icon: ImageVector? = context.ui.icon("Add")   // 名字不区分大小写
if (icon != null) {
    Icon(imageVector = icon, contentDescription = null)
}
```

名字不在图标集里时返回 `null`,代码里自己兜底。

## 宿主图标集全部名字(共 87 个)

| 名字 | 含义 | 名字 | 含义 |
|---|---|---|---|
| `AccountTree` | 结构树 | `Add` | 添加(加号) |
| `AddBox` | 带框加号 | `ArrowBack` | 返回箭头 |
| `ArrowDropDown` | 下拉三角 | `ArrowForward` | 前进箭头 |
| `BugReport` | 调试(虫子) | `Build` | 构建(扳手) |
| `Check` | 对勾 | `CheckCircle` | 完成圆勾 |
| `ChevronLeft` | 左尖括号 | `ChevronRight` | 右尖括号 |
| `Clear` | 清除(×) | `Close` | 关闭(×) |
| `Code` | 代码 | `ContentCopy` | 复制 |
| `ContentCut` | 剪切 | `ContentPaste` | 粘贴 |
| `Create` | 编辑(铅笔) | `Dashboard` | 看板 |
| `DataObject` | 数据对象(JSON) | `DateRange` | 日期 |
| `Delete` | 删除(垃圾桶) | `Done` | 完成 |
| `Download` | 下载 | `DragHandle` | 拖动手柄 |
| `Edit` | 编辑 | `Email` | 邮件 |
| `ErrorOutline` | 错误提示 | `ExpandLess` | 收起 |
| `ExpandMore` | 展开 | `Extension` | 扩展(拼图) |
| `FileCopy` | 复制文件 | `Flag` | 旗帜 |
| `Folder` | 文件夹 | `FolderOpen` | 打开的文件夹 |
| `Fullscreen` | 全屏 | `FullscreenExit` | 退出全屏 |
| `History` | 历史 | `Home` | 主页 |
| `Info` | 信息(i) | `KeyboardArrowDown` | 下箭头 |
| `KeyboardArrowLeft` | 左箭头 | `KeyboardArrowRight` | 右箭头 |
| `KeyboardArrowUp` | 上箭头 | `Layers` | 图层 |
| `Link` | 链接 | `List` | 列表 |
| `Lock` | 锁 | `Menu` | 菜单(三横线) |
| `MoreHoriz` | 横三点(更多) | `MoreVert` | 竖三点(更多) |
| `OpenInNew` | 新窗口打开 | `Palette` | 调色板 |
| `Pause` | 暂停 | `PlayArrow` | 运行(播放) |
| `PushPin` | 图钉 | `Redo` | 重做 |
| `Refresh` | 刷新 | `RemoveRedEye` | 预览(眼睛) |
| `Rocket` | 火箭(发布) | `Save` | 保存 |
| `Schedule` | 时钟 | `Search` | 搜索 |
| `SelectAll` | 全选 | `Send` | 发送 |
| `Settings` | 设置(齿轮) | `Share` | 分享 |
| `Smartphone` | 手机(移动设备) | `Sort` | 排序 |
| `Star` | 星标 | `Stop` | 停止(方块) |
| `Storage` | 存储(数据库) | `Sync` | 同步 |
| `TableChart` | 表格(数据表) | `Terminal` | 终端 |
| `TextFields` | 文本输入 | `TouchApp` | 点按 |
| `Translate` | 翻译 | `Tune` | 调节(滑块) |
| `Undo` | 撤销 | `Upload` | 上传 |
| `ViewList` | 视图列表 | `Visibility` | 显示(眼睛) |
| `VisibilityOff` | 隐藏(闭眼) | `Warning` | 警告 |
| `Widgets` | 小部件 |  |  |

全部名字以宿主源码 `app/src/main/kotlin/com/jmwl/gostudio/plugins/host/host_icon_registry.kt` 的 `names` 集合为准;新版本宿主增加了图标会同步更新这里。

## 宿主没有的图标:用代码画

用 Compose 的 `ImageVector.Builder` 把图标写成代码,不依赖图标库:

```kotlin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

val DiamondIcon: ImageVector = ImageVector.Builder(
    name = "Diamond",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(12f, 2f)      // 路径指令对应图标的轮廓
        lineTo(22f, 12f)
        lineTo(12f, 22f)
        lineTo(2f, 12f)
        close()
    }
}.build()
```

要 Material 风格的现成图形:去 Material Symbols 官网(materialsymbols.google.com)搜图标,把它的 SVG 路径数据(path 的 `d` 属性)翻译成上面的 `moveTo` / `lineTo` / `curveTo` 指令序列即可;多色、描边、透明度分别用 `fill`、`stroke`、`fillAlpha` 参数表达。图标随你的插件代码编译打包,不依赖宿主或图标库。

## 自查

发布前确认(`buildPlugin` 会自动查,但自己也过一遍):

- 代码里没有 `androidx.compose.material.icons` 的 import;
- 清单与代码里用的图标名,要么在上面的表里,要么已做好 `null` 兜底。
