// Package appsdk 是 GoStudio「App 运行」模式下的 UI / 生命周期 / 系统桥接 SDK。
//
// 布局由 GoStudio 宿主根据 layout.xml 渲染成原生界面；Go 程序负责业务逻辑。
// 传输层按构建标签分两种：默认（预览进程模式）为独立进程，双方通过
// stdin/stdout 交换 JSON 行协议；加 -tags so 构建为 c-shared .so，
// 由壳 System.loadLibrary 进程内经 JNI 直调（见 bridge_proc.go / bridge_so.go）。
package appsdk

import (
	"encoding/json"
	"errors"
	"sync"
	"time"
)

const callTimeout = 30 * time.Second

type message struct {
	Op       string          `json:"op"`
	Seq      int64           `json:"seq,omitempty"`
	Vid      string          `json:"vid,omitempty"`
	Event    string          `json:"event,omitempty"`
	Action   string          `json:"action,omitempty"`
	Text     string          `json:"text,omitempty"`
	Title    string          `json:"title,omitempty"`
	X        int             `json:"x"`
	Y        int             `json:"y"`
	Number   float64         `json:"number,omitempty"`
	Boolean  bool            `json:"boolean,omitempty"`
	Color    string          `json:"color,omitempty"`
	Mode     string          `json:"mode,omitempty"`
	Enabled  bool            `json:"enabled,omitempty"`
	Duration int             `json:"duration,omitempty"`
	Layout   string          `json:"layout,omitempty"`
	Gravity  string          `json:"gravity,omitempty"`
	Mime     string          `json:"mime,omitempty"`
	Path     string          `json:"path,omitempty"`
	Value    json.RawMessage `json:"value,omitempty"`
	Ok       bool            `json:"ok,omitempty"`
}

// Event 是宿主转发给 Go 的事件。
type Event struct {
	ID      string
	Name    string
	Text    string
	Number  float64
	Boolean bool
}

// App 是与宿主界面通信的运行时句柄。
type App struct {
	writeMu   sync.Mutex
	seqMu     sync.Mutex
	callMu    sync.Mutex
	seq       int64
	pending   map[int64]chan message
	handlerMu sync.Mutex
	handlers  map[string]map[string]func(Event)
	done      chan struct{}
	doneOnce  sync.Once
}

// current 是进程内当前的 App 单例：so 模式下 JNI 导出函数
// （bridgeEvent）通过它把宿主消息送回 Start() 创建的实例。
var (
	currentMu sync.Mutex
	current   *App
)

func setCurrentApp(app *App) {
	currentMu.Lock()
	current = app
	currentMu.Unlock()
}

func getCurrentApp() *App {
	currentMu.Lock()
	app := current
	currentMu.Unlock()
	return app
}

// Start 初始化桥接并启动传输层：proc 模式起 stdin 读循环，
// so 模式为空操作（宿主消息经 JNI bridgeEvent 进入）。
func Start() *App {
	app := &App{
		pending:  make(map[int64]chan message),
		handlers: make(map[string]map[string]func(Event)),
		done:     make(chan struct{}),
	}
	setCurrentApp(app)
	app.startTransport()
	return app
}

// On 注册任意事件。
func (a *App) On(id, event string, fn func(Event)) {
	a.handlerMu.Lock()
	if a.handlers[id] == nil {
		a.handlers[id] = make(map[string]func(Event))
	}
	a.handlers[id][event] = fn
	a.handlerMu.Unlock()
}

// Run 阻塞处理宿主事件，直到界面被关闭（进程模式下宿主退出、
// 标准输入结束同样结束）。进入前先走 beforeRun 钩子：so 模式在
// 这里重放启动早期到达的事件（见 bridge_so.go 的时序说明）。
func (a *App) Run() {
	a.beforeRun()
	<-a.done
}

// closeDone 幂等关闭 done：close 消息与 proc 读循环退出两条路径共用，
// 避免双重 close。
func (a *App) closeDone() {
	a.doneOnce.Do(func() { close(a.done) })
}

// handleIncoming 分派一条来自宿主的消息：ack 回填 pending，event 派发
// 回调，close 关闭 done 并通知读取方停止。proc 模式由 readLoop 调用，
// so 模式由 bridgeEvent 调用。返回 true 表示收到 close。
func (a *App) handleIncoming(msg message) bool {
	switch msg.Op {
	case "ack":
		a.dispatchAck(msg)
	case "event":
		a.dispatchEvent(msg.Vid, msg.Event, Event{
			ID: msg.Vid, Name: msg.Event, Text: msg.Text,
			Number: msg.Number, Boolean: msg.Boolean,
		})
	case "close":
		a.closeDone()
		return true
	}
	return false
}

func (a *App) dispatchAck(msg message) {
	a.callMu.Lock()
	ch := a.pending[msg.Seq]
	delete(a.pending, msg.Seq)
	a.callMu.Unlock()
	if ch != nil {
		ch <- msg
	}
}

func (a *App) dispatchEvent(id, event string, e Event) {
	a.handlerMu.Lock()
	fn := a.handlers[id][event]
	a.handlerMu.Unlock()
	if fn == nil {
		return
	}
	go func() {
		defer func() {
			if r := recover(); r != nil {
				a.Log("panic: ", r)
			}
		}()
		fn(e)
	}()
}

func (a *App) call(msg message) error {
	_, err := a.callResult(msg)
	return err
}

func (a *App) callResult(msg message) (message, error) {
	a.seqMu.Lock()
	a.seq++
	msg.Seq = a.seq
	a.seqMu.Unlock()

	ch := make(chan message, 1)
	a.callMu.Lock()
	a.pending[msg.Seq] = ch
	a.callMu.Unlock()

	if err := a.send(msg); err != nil {
		a.callMu.Lock()
		delete(a.pending, msg.Seq)
		a.callMu.Unlock()
		return message{}, err
	}
	select {
	case reply := <-ch:
		if !reply.Ok {
			detail := msg.Op
			if msg.Action != "" {
				detail += ":" + msg.Action
			}
			return reply, errors.New("宿主操作失败: " + detail)
		}
		return reply, nil
	case <-time.After(callTimeout):
		a.callMu.Lock()
		delete(a.pending, msg.Seq)
		a.callMu.Unlock()
		return message{}, errors.New("宿主响应超时: " + msg.Op)
	}
}
