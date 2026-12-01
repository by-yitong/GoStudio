package appsdk

// HasPermission 查询一项运行时权限是否已经授予。只有「项目配置 → 权限」里勾选过的权限
// 才查得到、申请得了;没勾选的权限打包时不会写进安装包,申请也不会有反应。
func (a *App) HasPermission(name string) (bool, error) {
	reply, err := a.callResult(message{Op: "system", Action: "permission_check", Text: name})
	if err != nil {
		return false, err
	}
	return reply.Text == "true", nil
}

// RequestPermission 弹出系统授权框申请一项运行时权限,结果经 OnPermissionResult 回调;
// 已经授权时直接回调 true。
func (a *App) RequestPermission(name string) error {
	return a.call(message{Op: "system", Action: "permission_request", Text: name})
}

// OnPermissionResult 注册授权结果回调:name 是权限全名,granted 表示是否授予。
func (a *App) OnPermissionResult(fn func(name string, granted bool)) {
	a.On("", "permission_result", func(e Event) { fn(e.Text, e.Boolean) })
}
