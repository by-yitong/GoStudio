# 从界面到代码

界面负责长什么样，Go 代码负责点了之后做什么。把它们连起来的是控件的 `ID` 和**事件**。

## 生成事件处理

1. 给控件起好 `ID`，比如 `btn_login`。
2. 打开属性面板的**事件**页，点「点击事件」。
3. 设计器会保存布局并回到编辑器，跳到对应的代码（没有就生成）。

生成出来的代码长这样，把要做的事写进函数体就行：

```go
on_btn_login_click := func() {
	app.Log("btn_login 被点击")
}
app.Button("btn_login").OnClick(on_btn_login_click)
```

## 在代码里读写控件

```go
name, _ := app.Text("input").GetText()
app.Text("tv").SetText("你好，" + name + "！")
app.View("panel_more").SetVisibility(false)
```

## 常见的事件

- 按钮、文本：点击事件、长按事件。
- 输入框：文本变化。
- 开关、复选框：选中状态变化。
- 列表、下拉框：条目被点选。

> 提示：事件函数名固定是 `on_<控件ID>_<事件>`。改了控件的 ID，记得函数名和注册的那一行也要跟着改。
