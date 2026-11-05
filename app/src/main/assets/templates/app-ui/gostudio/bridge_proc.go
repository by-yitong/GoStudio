//go:build !so

package appsdk

import (
	"bufio"
	"encoding/json"
	"os"
)

// startTransport 启动 stdin 读循环（proc 模式传输层）。
func (a *App) startTransport() { go a.readLoop() }

// beforeRun proc 模式无事可做：进程启动耗时天然保证宿主生命周期
// 事件在用户注册完 handler 之后才从管道读到。
func (a *App) beforeRun() {}

func (a *App) readLoop() {
	defer a.closeDone()
	scanner := bufio.NewScanner(os.Stdin)
	scanner.Buffer(make([]byte, 0, 64*1024), 1024*1024)
	for scanner.Scan() {
		var msg message
		if err := json.Unmarshal(scanner.Bytes(), &msg); err != nil {
			continue
		}
		if a.handleIncoming(msg) {
			return
		}
	}
}

func (a *App) send(msg message) error {
	a.writeMu.Lock()
	defer a.writeMu.Unlock()
	data, err := json.Marshal(msg)
	if err != nil {
		return err
	}
	data = append(data, '\n')
	_, err = os.Stdout.Write(data)
	return err
}
