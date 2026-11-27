package appsdk

import "encoding/json"

// ShowBottomSheet 用项目内 XML 布局显示底部弹窗，如 app.ShowBottomSheet("sheet.xml")。
// 弹层内控件与页面控件共用同一控件表，可直接用 id 操作；
// 关闭（手势下滑或 DismissBottomSheet）触发 OnBottomSheetDismiss 回调。
func (a *App) ShowBottomSheet(layout string) error {
	return a.call(message{Op: "system", Action: "bottom_sheet_show", Layout: layout})
}

// DismissBottomSheet 关闭底部弹窗；关闭时（含手势滑关）会触发 OnBottomSheetDismiss。
func (a *App) DismissBottomSheet() error {
	return a.call(message{Op: "system", Action: "bottom_sheet_dismiss"})
}

// OnBottomSheetDismiss 注册底部弹窗关闭回调（手势滑关与显式关闭都会触发）。
func (a *App) OnBottomSheetDismiss(fn func()) {
	a.On("", "bottom_sheet_dismissed", func(Event) { fn() })
}

// ShowDialog 用项目内 XML 布局显示居中自定义弹窗，如 app.ShowDialog("info.xml")。
// 与文字弹窗 Dialog(title, content, buttons) 相互独立，不冲突。
// 弹层内控件可直接用 id 操作；关闭触发 OnDialogDismiss 回调。
func (a *App) ShowDialog(layout string) error {
	return a.call(message{Op: "system", Action: "dialog_show", Layout: layout})
}

// DismissDialog 关闭自定义布局弹窗；关闭时（含返回键/点外围取消）会触发 OnDialogDismiss。
func (a *App) DismissDialog() error {
	return a.call(message{Op: "system", Action: "dialog_dismiss"})
}

// OnDialogDismiss 注册自定义弹窗关闭回调。
func (a *App) OnDialogDismiss(fn func()) {
	a.On("", "dialog_dismissed", func(Event) { fn() })
}

// drawer_gravity 取可变参 gravity 的值，缺省 "start"。
func drawer_gravity(gravity []string) string {
	if len(gravity) > 0 && gravity[0] != "" {
		return gravity[0]
	}
	return "start"
}

// OpenDrawer 打开当前页面的侧滑抽屉；gravity 为 "start"（缺省）或 "end"。
// 当前页面没有 DrawerLayout 时返回错误。
func (a *App) OpenDrawer(gravity ...string) error {
	return a.call(message{Op: "system", Action: "drawer_open", Gravity: drawer_gravity(gravity)})
}

// CloseDrawer 关闭当前页面的侧滑抽屉；gravity 为 "start"（缺省）或 "end"。
func (a *App) CloseDrawer(gravity ...string) error {
	return a.call(message{Op: "system", Action: "drawer_close", Gravity: drawer_gravity(gravity)})
}

// IsDrawerOpen 查询侧滑抽屉开合状态；gravity 为 "start"（缺省）或 "end"。
func (a *App) IsDrawerOpen(gravity ...string) (bool, error) {
	reply, err := a.callResult(message{
		Op: "system", Action: "drawer_state", Gravity: drawer_gravity(gravity),
	})
	if err != nil {
		return false, err
	}
	var result struct {
		Open bool `json:"open"`
	}
	if err := json.Unmarshal([]byte(reply.Text), &result); err != nil {
		return false, err
	}
	return result.Open, nil
}

// OnDrawerOpened 注册抽屉打开回调，参数为 "start" 或 "end"。
func (a *App) OnDrawerOpened(fn func(gravity string)) {
	a.On("", "drawer_opened", func(e Event) { fn(e.Text) })
}

// OnDrawerClosed 注册抽屉关闭回调，参数为 "start" 或 "end"。
func (a *App) OnDrawerClosed(fn func(gravity string)) {
	a.On("", "drawer_closed", func(e Event) { fn(e.Text) })
}
