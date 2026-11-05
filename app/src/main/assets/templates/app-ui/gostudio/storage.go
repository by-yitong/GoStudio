package appsdk

import "encoding/json"

// FilesDir 返回应用数据目录绝对路径。
// Go 侧相对路径（读写文件、图片、音频等）都以该目录为基准：
// 预览模式是项目目录，打包后是应用私有数据目录，两端语义一致。
func (a *App) FilesDir() (string, error) {
	reply, err := a.callResult(message{Op: "system", Action: "files_dir"})
	if err != nil {
		return "", err
	}
	var result struct {
		Path string `json:"path"`
	}
	if err := json.Unmarshal([]byte(reply.Text), &result); err != nil {
		return "", err
	}
	return result.Path, nil
}

// CacheDir 返回缓存目录绝对路径；系统可能在磁盘紧张时清理该目录内容。
func (a *App) CacheDir() (string, error) {
	reply, err := a.callResult(message{Op: "system", Action: "cache_dir"})
	if err != nil {
		return "", err
	}
	var result struct {
		Path string `json:"path"`
	}
	if err := json.Unmarshal([]byte(reply.Text), &result); err != nil {
		return "", err
	}
	return result.Path, nil
}

// PickFile 拉起系统文件选择器；mime 为可选过滤，如 "image/*"（缺省任意文件）。
// 选择结果经 OnPickFile 回调：path 为拷贝到应用数据目录 picked/ 后的真实文件路径，
// 用户取消时 path 为空串。
func (a *App) PickFile(mime ...string) error {
	msg := message{Op: "system", Action: "pick_file"}
	if len(mime) > 0 && mime[0] != "" {
		msg.Mime = mime[0]
	}
	return a.call(msg)
}

// OnPickFile 注册文件选择结果回调；path 为空串表示用户取消选择。
func (a *App) OnPickFile(fn func(path string)) {
	a.On("", "file_picked", func(e Event) { fn(e.Text) })
}

// SaveToGallery 把本地图片文件存入系统相册（Pictures/GoStudio）；
// path 可为应用数据目录内的相对路径或绝对路径。
// 文件不存在或不是有效图片时返回错误。
func (a *App) SaveToGallery(path string) error {
	return a.call(message{Op: "system", Action: "save_to_gallery", Path: path})
}
