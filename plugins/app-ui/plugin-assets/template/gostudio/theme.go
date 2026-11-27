package appsdk

import "encoding/json"

// SetThemeColor 设置 Material 3 主题种子色（"#RRGGBB" 或 "#AARRGGBB"），
// 壳端由种子色生成整套 M3 色板并即时刷新当前页面控件与系统栏颜色。
// 需在每次启动（OnCreate）时重新设置，壳不记忆。
func (a *App) SetThemeColor(color string) error {
	return a.call(message{Op: "system", Action: "theme_set", Color: color})
}

// ThemeColor 读取当前主题种子色；未设置时返回 M3 默认色 "#6750A4"。
func (a *App) ThemeColor() (string, error) {
	reply, err := a.callResult(message{Op: "system", Action: "theme_get"})
	if err != nil {
		return "", err
	}
	var result struct {
		Color string `json:"color"`
	}
	if err := json.Unmarshal([]byte(reply.Text), &result); err != nil {
		return "", err
	}
	return result.Color, nil
}

// SetDarkMode 设置深浅模式；mode 为 "light"、"dark"、"system"（默认，跟随系统）。
func (a *App) SetDarkMode(mode string) error {
	return a.call(message{Op: "system", Action: "dark_mode_set", Mode: mode})
}

// DarkMode 读取当前深浅模式，返回 "light"、"dark" 或 "system"。
func (a *App) DarkMode() (string, error) {
	reply, err := a.callResult(message{Op: "system", Action: "dark_mode_get"})
	if err != nil {
		return "", err
	}
	var result struct {
		Mode string `json:"mode"`
	}
	if err := json.Unmarshal([]byte(reply.Text), &result); err != nil {
		return "", err
	}
	return result.Mode, nil
}
