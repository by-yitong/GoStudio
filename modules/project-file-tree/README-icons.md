# 文件图标

`src/main/res/drawable/ic_file_type_*.xml`、`ic_file_type_light_*.xml`、`ic_folder*.xml` 来自
[vscode-icons](https://github.com/vscode-icons/vscode-icons)（MIT，许可见同目录的 `LICENSE-vscode-icons.txt`），
由它的 SVG 转成 Android 矢量图（圆弧和二次曲线转成三次曲线，变换烘进路径数据，渐变转成矢量图的渐变填充）。
新增或更新图标时用仓库根目录 `scripts/vscode-icons-to-vector.py <svg 目录> <输出目录>` 重新转换，不要手改；文件名和原仓库的名字一一对应（`file_type_go.svg` → `ic_file_type_go.xml`）。

哪个文件显示哪个图标在 `editor_file_icons.kt`：`file_icon_key` / `folder_icon_key` 按文件名、扩展名、文件夹名挑图标，
浅色主题下偏黄的几个类型换成 `file_type_light_*` 变体。新增一个图标要同时加到这里和 `file_icon_res`。
