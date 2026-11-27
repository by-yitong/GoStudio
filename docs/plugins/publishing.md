# 发布流程:从本地验证到插件市场

这篇讲插件做完之后怎么交给用户:先本地真机验证,再打到正式的 zip 包,最后提交到官方插件市场仓库(gostudio-plugins,走 Pull Request 审核)。

## 第 1 步:本地验证

1. `./gradlew buildPlugin` 打出 `dist/<插件id>-<版本>.zip`(构建自带五项校验,见 [README.md](README.md))。
2. App「插件」页 → 右上溢出菜单 →「从 ZIP 导入」。
3. 本地导入的插件**默认停用**,在详情页确认内容后手动启用。
4. 启用即生效(不用重启)。逐个功能走查;有问题看「插件详情 → 查看日志」,日志里有你 `logger` 写的内容和宿主记录的出错原因。
5. 改完代码重新打包、导入前先卸载旧版(或直接用详情页的「重新加载」,本地导入的插件有这个按钮)。

## 第 2 步:打正式包

确认清单里的 `version` 已升级(语义化版本 `x.y.z`),然后:

```bash
./gradlew buildPlugin
```

产物:`dist/<插件id>-<版本>.zip`。包结构(顶层目录名 = 清单 `id`):

```text
com.example.demo/
├── manifest.json
├── code.jar
└── assets/          # 有 plugin-assets/ 才有
```

发布前自查:

- [ ] `id`、`name`、`version`、`description`、`author` 都填了,`description` 是能让人看懂的一句话
- [ ] `permissions` 如实声明(只用于详情页展示,但用户会看)
- [ ] `api` 是你实际需要的最低接口等级(见 [compatibility.md](compatibility.md))
- [ ] 图标没有引用图标库(构建校验会拦,见 [icons.md](icons.md))
- [ ] 真机上完整走一遍主功能,包括停用 → 再启用、卸载重装

## 第 3 步:提交到插件市场

插件市场就是一个 GitHub 仓库:[gostudio-plugins](https://github.com/by-yitong/gostudio-plugins)。App 从它的 `index.json` 读插件列表,从仓库里的 zip 直链下载。

1. **Fork** gostudio-plugins 仓库到你的账号下。
2. 把 zip 放进仓库的 `dist/` 目录,文件名保持 `<插件id>-<版本>.zip`。
3. 在仓库根的 `index.json` 里,给 `plugins` 数组加一条你的插件。
4. 发 Pull Request,等审核合并。合并后用户就能在 App 的市场里搜到并安装。

`index.json` 条目字段:

| 字段 | 必填 | 说明 |
|---|---|---|
| `id` | 是 | 与插件清单 `id` 一致 |
| `name` | 否(缺省用 `id`) | 显示名 |
| `version` | 是 | 与插件清单 `version` 一致 |
| `description` | 否 | 市场列表里的一句话描述 |
| `author` | 否 | 作者 |
| `min_app_version` | 否 | 要求的最小宿主 versionCode,过低时安装按钮禁用 |
| `kind` | 否 | `"code"`(代码插件)或 `"data"`(数据包,缺省)。代码插件必写 `"code"` |
| `api` | 否 | 代码插件的接口等级;高于用户 App 时安装按钮禁用 |
| `download_url` | 是 | zip 的 raw 直链(指向你放在 `dist/` 里的文件) |
| `sha256` | 否 | zip 的校验和,建议填写,App 下载后校验 |
| `size` | 否 | zip 大小(字节),市场详情里显示 |

条目示例:

```json
{
  "plugins": [
    {
      "id": "com.example.demo",
      "name": "示例插件",
      "version": "1.0.0",
      "description": "一句话描述你的插件",
      "author": "yourname",
      "kind": "code",
      "api": 1,
      "download_url": "https://raw.githubusercontent.com/by-yitong/gostudio-plugins/main/dist/com.example.demo-1.0.0.zip",
      "sha256": "<64 位十六进制>",
      "size": 102400
    }
  ]
}
```

算校验和:`sha256sum dist/com.example.demo-1.0.0.zip`。

## 第 4 步:发新版本

1. 改代码、升清单 `version`、`./gradlew buildPlugin`。
2. 新 zip 放进 `dist/`(旧版本的 zip 可以留着,老用户不会被强更)。
3. 更新 `index.json` 里对应条目的 `version`、`download_url`、`sha256`、`size`。
4. 再发一个 PR。

已安装的用户重新进市场点「更新」即可;更新保留数据目录与启用状态。也可以不更新索引,让用户继续用旧版。

## 安装与兼容性的行为(发行方视角)

- 市场安装的插件**装完自动启用**,立即可用(区别于本地导入的默认停用)。
- 用户 App 的接口等级低于条目 `api`,或版本低于 `min_app_version` 时,市场详情页的安装按钮禁用并说明「需要更新 App」。
- 安装时会再次校验包(清单合法、`api` 不超宿主、引用关系一致),不通过会拒绝安装并给出原因——所以本地 `buildPlugin` 校验通过,市场安装基本不会再被拦。
