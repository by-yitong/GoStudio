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

## 宿主图标集全部名字(共 154 个)

| 名字 | 含义 | 名字 | 含义 |
|---|---|---|---|
| `AccessTime` | 时间(时钟) | `Input` | 输入(进入箭头) |
| `AccountTree` | 结构树 | `InsertDriveFile` | 文件 |
| `Add` | 添加(加号) | `Key` | 密钥 |
| `AddBox` | 带框加号 | `KeyboardArrowDown` | 下箭头 |
| `AddCircle` | 圆圈加号 | `KeyboardArrowLeft` | 左箭头 |
| `Adjust` | 亮度调节(圆点) | `KeyboardArrowRight` | 右箭头 |
| `Apps` | 应用列表(九宫格) | `KeyboardArrowUp` | 上箭头 |
| `ArrowBack` | 返回箭头 | `Label` | 标签 |
| `ArrowDownward` | 下箭头(粗) | `Layers` | 图层 |
| `ArrowDropDown` | 下拉三角 | `LinearScale` | 线性滑杆 |
| `ArrowDropDownCircle` | 带圈的下拉三角 | `Link` | 链接 |
| `ArrowForward` | 前进箭头 | `List` | 列表 |
| `ArrowUpward` | 上箭头(粗) | `Lock` | 锁 |
| `Article` | 文章(文档) | `Menu` | 菜单(三横线) |
| `AspectRatio` | 宽高比 | `ModelTraining` | 模型训练(芯片) |
| `AutoAwesome` | 自动优化(闪光) | `MoreHoriz` | 横三点(更多) |
| `Bolt` | 闪电(快速) | `MoreVert` | 竖三点(更多) |
| `Bookmarks` | 书签(多个) | `Movie` | 视频 |
| `BugReport` | 调试(虫子) | `Notes` | 文本行(便签) |
| `Build` | 构建(扳手) | `OpenInNew` | 新窗口打开 |
| `CalendarToday` | 日历 | `Palette` | 调色板 |
| `CallSplit` | 分叉(分支) | `Pause` | 暂停 |
| `Cancel` | 取消(圈叉) | `PauseCircle` | 圆圈暂停 |
| `Check` | 对勾 | `PlayArrow` | 运行(播放) |
| `CheckBox` | 复选框 | `PlayCircle` | 圆圈播放 |
| `CheckCircle` | 完成圆勾 | `Psychology` | AI(大脑) |
| `ChevronLeft` | 左尖括号 | `Public` | 公网(地球) |
| `ChevronRight` | 右尖括号 | `PushPin` | 图钉 |
| `Clear` | 清除(×) | `RadioButtonChecked` | 单选(选中) |
| `Close` | 关闭(×) | `RecordVoiceOver` | 语音播报 |
| `Cloud` | 云 | `Redo` | 重做 |
| `CloudDownload` | 云下载 | `Refresh` | 刷新 |
| `Code` | 代码 | `Remove` | 去掉(减号) |
| `Compress` | 压缩 | `RemoveRedEye` | 预览(眼睛) |
| `ContentCopy` | 复制 | `Rocket` | 火箭(发布) |
| `ContentCut` | 剪切 | `Save` | 保存 |
| `ContentPaste` | 粘贴 | `Schedule` | 时钟 |
| `Create` | 编辑(铅笔) | `School` | 学习(学士帽) |
| `CreditCard` | 卡片 | `Search` | 搜索 |
| `Crop` | 裁剪 | `Security` | 安全(盾牌) |
| `Crop169` | 16:9 裁剪 | `SelectAll` | 全选 |
| `CropDin` | 圆角框(裁剪) | `Send` | 发送 |
| `CropSquare` | 方框(裁剪) | `Settings` | 设置(齿轮) |
| `DarkMode` | 深色模式(月亮) | `Share` | 分享 |
| `Dashboard` | 看板 | `ShortText` | 短文本 |
| `DataObject` | 数据对象(JSON) | `SmartToy` | 机器人 |
| `DataUsage` | 流量用量(环) | `Smartphone` | 手机(移动设备) |
| `DateRange` | 日期 | `Sort` | 排序 |
| `Delete` | 删除(垃圾桶) | `SpaceBar` | 空格(间距) |
| `Done` | 完成 | `Star` | 星标 |
| `DonutLarge` | 圆环(进度) | `StarHalf` | 半星 |
| `Download` | 下载 | `Stop` | 停止(方块) |
| `DragHandle` | 拖动手柄 | `Storage` | 存储(数据库) |
| `Edit` | 编辑 | `SwapHoriz` | 左右交换 |
| `Email` | 邮件 | `SwapVert` | 上下交换 |
| `ErrorOutline` | 错误提示 | `Sync` | 同步 |
| `Event` | 日历事件(日期) | `TableChart` | 表格(数据表) |
| `ExpandLess` | 收起 | `TableRows` | 表格行 |
| `ExpandMore` | 展开 | `Terminal` | 终端 |
| `Exposure` | 曝光(加减) | `TextFields` | 文本输入 |
| `Extension` | 扩展(拼图) | `Timer` | 计时器 |
| `FileCopy` | 复制文件 | `ToggleOn` | 开关(打开) |
| `Flag` | 旗帜 | `TouchApp` | 点按 |
| `FlipToFront` | 翻到前面(图层) | `Translate` | 翻译 |
| `Folder` | 文件夹 | `Tune` | 调节(滑块) |
| `FolderOpen` | 打开的文件夹 | `Undo` | 撤销 |
| `Fullscreen` | 全屏 | `UnfoldMore` | 展开更多(上下箭头) |
| `FullscreenExit` | 退出全屏 | `Upload` | 上传 |
| `GridView` | 网格视图 | `VerticalSplit` | 左右分栏 |
| `History` | 历史 | `ViewAgenda` | 日程列表(卡片行) |
| `Home` | 主页 | `ViewList` | 视图列表 |
| `HorizontalRule` | 横线 | `ViewStream` | 横条视图(列表) |
| `HourglassEmpty` | 沙漏(等待) | `Visibility` | 显示(眼睛) |
| `Hub` | 中心枢纽(连接) | `VisibilityOff` | 隐藏(闭眼) |
| `Image` | 图片 | `Warning` | 警告 |
| `ImageSearch` | 图片搜索(放大镜) | `Waves` | 波形(音频) |
| `Info` | 信息(i) | `Widgets` | 小部件 |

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
