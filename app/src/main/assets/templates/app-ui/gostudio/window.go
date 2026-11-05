package appsdk

// SetTitle 设置当前页面标题栏标题。
func (a *App) SetTitle(title string) error {
	return a.call(message{Op: "system", Action: "set_title", Title: title})
}

// SetStatusBarColor 设置状态栏颜色；color 传 "transparent" 表示沉浸透明。
func (a *App) SetStatusBarColor(color string) error {
	return a.call(message{Op: "system", Action: "status_bar_color", Color: color})
}

// SetNavigationBarColor 设置底部导航栏颜色；color 传 "transparent" 表示沉浸透明。
func (a *App) SetNavigationBarColor(color string) error {
	return a.call(message{Op: "system", Action: "nav_bar_color", Color: color})
}

// SetFullscreen 设置沉浸全屏；启用后隐藏状态栏与导航栏。
func (a *App) SetFullscreen(enabled bool) error {
	return a.call(message{Op: "system", Action: "fullscreen", Enabled: enabled})
}

// KeepScreenOn 设置屏幕常亮；适合阅读、播放等场景。
func (a *App) KeepScreenOn(enabled bool) error {
	return a.call(message{Op: "system", Action: "keep_screen_on", Enabled: enabled})
}

// SetOrientation 设置屏幕方向；orientation 为 "portrait"（竖屏）、"landscape"（横屏）或 "auto"（跟随系统）。
func (a *App) SetOrientation(orientation string) error {
	return a.call(message{Op: "system", Action: "orientation", Mode: orientation})
}

// HideKeyboard 收起输入法键盘。
func (a *App) HideKeyboard() error {
	return a.call(message{Op: "system", Action: "hide_keyboard"})
}

// OnBackPressed 注册返回键回调。注册后壳端不再执行默认返回行为（页面栈回退），
// 由回调自行决定（如调用 a.Back() 返回上页或 a.Quit() 退出）。
func (a *App) OnBackPressed(fn func()) {
	a.call(message{Op: "system", Action: "back_pressed_subscribe"})
	a.On("", "back_pressed", func(Event) { fn() })
}
