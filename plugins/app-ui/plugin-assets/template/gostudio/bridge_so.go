//go:build so

package appsdk

/*
#include <jni.h>
#include <stdlib.h>
#include <string.h>

// 壳通过 System.loadLibrary 加载本 .so 后经 JNI 双向直调：
// bridgeInit 缓存桥对象与 onCall 方法，send 同步走 onCall 往返拿 ack，
// bridgeEvent 把宿主事件 / close 消息送回 Go。
static JavaVM* g_vm = NULL;
static jobject g_bridge = NULL;
static jmethodID g_on_call = NULL;

static void store_vm(JavaVM* vm) { g_vm = vm; }

static int cache_bridge(JNIEnv* env, jobject bridge) {
	if (!env || !bridge) return 0;
	g_bridge = (*env)->NewGlobalRef(env, bridge);
	if (!g_bridge) return 0;
	jclass cls = (*env)->GetObjectClass(env, g_bridge);
	if (!cls) { g_bridge = NULL; return 0; }
	g_on_call = (*env)->GetMethodID(env, cls, "onCall", "(Ljava/lang/String;)Ljava/lang/String;");
	(*env)->DeleteLocalRef(env, cls);
	return g_on_call != NULL ? 1 : 0;
}

// call_kotlin 在同一次 cgo 调用内完成 attach → onCall → detach：
// JNIEnv 仅在其所属线程有效，拆成两次 cgo 调用可能被 Go 调度器
// 迁移到其他线程导致 JNI 崩溃，故合并并在结束时清理挂起的异常。
static char* call_kotlin(const char* json) {
	JNIEnv* env = NULL;
	int attached = 0;
	jstring jstr = NULL;
	jobject result = NULL;
	const char* chars = NULL;
	char* copy = NULL;
	if (!g_vm || !g_bridge || !g_on_call || !json) return NULL;
	if ((*g_vm)->GetEnv(g_vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
		JavaVMAttachArgs args;
		args.version = JNI_VERSION_1_6;
		args.name = NULL;
		args.group = NULL;
		if ((*g_vm)->AttachCurrentThread(g_vm, (JNIEnv**)&env, &args) != JNI_OK) return NULL;
		attached = 1;
	}
	jstr = (*env)->NewStringUTF(env, json);
	if (jstr) {
		result = (*env)->CallObjectMethod(env, g_bridge, g_on_call, jstr);
		(*env)->DeleteLocalRef(env, jstr);
	}
	if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
	if (result) {
		chars = (*env)->GetStringUTFChars(env, (jstring)result, NULL);
		if (chars) {
			size_t len = strlen(chars);
			copy = (char*)malloc(len + 1);
			if (copy) memcpy(copy, chars, len + 1);
			(*env)->ReleaseStringUTFChars(env, (jstring)result, chars);
		}
		(*env)->DeleteLocalRef(env, result);
	}
	if (attached) (*g_vm)->DetachCurrentThread(g_vm);
	return copy;
}

static char* jstring_copy(JNIEnv* env, jstring s) {
	if (!s) return NULL;
	const char* chars = (*env)->GetStringUTFChars(env, s, NULL);
	if (!chars) return NULL;
	size_t len = strlen(chars);
	char* copy = (char*)malloc(len + 1);
	if (copy) memcpy(copy, chars, len + 1);
	(*env)->ReleaseStringUTFChars(env, s, chars);
	return copy;
}
*/
import "C"

import (
	"bufio"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"runtime/debug"
	"sync"
	"unsafe"
)

// startTransport 在 so 模式下为空操作：没有 stdin 读循环，
// 宿主消息经 bridgeEvent 进入，App 单例已在 Start() 里登记。
func (a *App) startTransport() {}

//go:linkname callMain main.main
func callMain()

//export JNI_OnLoad
func JNI_OnLoad(vm *C.JavaVM, reserved unsafe.Pointer) C.jint {
	C.store_vm(vm)
	return C.JNI_VERSION_1_6
}

// —— 打包壳包 com.jmwl.gostudio.shell（Kotlin 类 so_bridge）——

//export Java_com_jmwl_gostudio_shell_so_1bridge_bridgeInit
func Java_com_jmwl_gostudio_shell_so_1bridge_bridgeInit(env *C.JNIEnv, thiz C.jobject, bridge C.jobject, dns C.jstring, certDir C.jstring) C.jint {
	return bridgeInitImpl(env, bridge, dns, certDir)
}

//export Java_com_jmwl_gostudio_shell_so_1bridge_bridgeStart
func Java_com_jmwl_gostudio_shell_so_1bridge_bridgeStart(env *C.JNIEnv, thiz C.jobject) C.jint {
	return bridgeStartImpl()
}

//export Java_com_jmwl_gostudio_shell_so_1bridge_bridgeEvent
func Java_com_jmwl_gostudio_shell_so_1bridge_bridgeEvent(env *C.JNIEnv, thiz C.jobject, json C.jstring) {
	bridgeEventImpl(env, json)
}

// —— 预览包 com.jmwl.gostudio.runtime（Kotlin 类 so_bridge，
// 本分支预览不接入，符号先备好防止后续接入时缺导出）——

//export Java_com_jmwl_gostudio_runtime_so_1bridge_bridgeInit
func Java_com_jmwl_gostudio_runtime_so_1bridge_bridgeInit(env *C.JNIEnv, thiz C.jobject, bridge C.jobject, dns C.jstring, certDir C.jstring) C.jint {
	return bridgeInitImpl(env, bridge, dns, certDir)
}

//export Java_com_jmwl_gostudio_runtime_so_1bridge_bridgeStart
func Java_com_jmwl_gostudio_runtime_so_1bridge_bridgeStart(env *C.JNIEnv, thiz C.jobject) C.jint {
	return bridgeStartImpl()
}

//export Java_com_jmwl_gostudio_runtime_so_1bridge_bridgeEvent
func Java_com_jmwl_gostudio_runtime_so_1bridge_bridgeEvent(env *C.JNIEnv, thiz C.jobject, json C.jstring) {
	bridgeEventImpl(env, json)
}

// bridgeInitImpl 缓存桥对象，并落地壳传入的 DNS / 证书目录配置。
func bridgeInitImpl(env *C.JNIEnv, bridge C.jobject, dns, certDir C.jstring) C.jint {
	if C.cache_bridge(env, bridge) != 1 {
		return 0
	}
	if cfg := jstringToGo(env, dns); cfg != "" {
		os.Setenv("GOSTUDIO_DNS", cfg)
		applyDNSConfig(cfg)
	}
	if dir := jstringToGo(env, certDir); dir != "" {
		os.Setenv("SSL_CERT_DIR", dir)
	}
	return 1
}

var startOnce sync.Once

// bridgeStartImpl 启动用户 main：先接管 stdout/stderr，再在独立
// goroutine（带 recover，防止 panic 杀掉整个 App 进程）里调 main.main。
func bridgeStartImpl() C.jint {
	startOnce.Do(func() {
		redirectStdio()
		go func() {
			defer func() {
				if r := recover(); r != nil {
					fmt.Fprintf(os.Stderr, "appsdk: panic in main: %v\n%s", r, debug.Stack())
				}
			}()
			callMain()
		}()
	})
	return 1
}

// bridgeEventImpl 接收宿主事件 / close 消息，走与 readLoop 相同的
// handleIncoming 分派路径。
//
// 时序：so 模式下 Kotlin 在 bridgeStart 返回后立刻经 JNI 发 create/start
// 生命周期事件，而用户 main 里的 appsdk.Start()/On 注册可能还没执行
// （proc 模式靠进程启动耗时天然规避）。因此 Run() 进入前（beforeRun）
// 事件先入队缓存，Run() 时用户 handler 已注册完再重放。
func bridgeEventImpl(env *C.JNIEnv, js C.jstring) {
	data := jstringToGo(env, js)
	if data == "" {
		return
	}
	var msg message
	if err := json.Unmarshal([]byte(data), &msg); err != nil {
		return
	}
	eventQueueMu.Lock()
	if !runEntered {
		if len(eventQueue) < eventQueueCap {
			eventQueue = append(eventQueue, msg)
		}
		eventQueueMu.Unlock()
		return
	}
	eventQueueMu.Unlock()
	if app := getCurrentApp(); app != nil {
		app.handleIncoming(msg)
	}
}

const eventQueueCap = 256

var (
	eventQueueMu sync.Mutex
	eventQueue   []message
	runEntered   bool
)

// beforeRun so 模式在 Run() 入口重放启动早期入队的宿主事件。
func (a *App) beforeRun() {
	eventQueueMu.Lock()
	queued := eventQueue
	eventQueue = nil
	runEntered = true
	eventQueueMu.Unlock()
	for _, msg := range queued {
		a.handleIncoming(msg)
	}
}

// send 的 so 模式实现：json.Marshal 后同步调 Kotlin onCall 拿回 ack
// JSON，解析并 dispatchAck 回填 pending；调用失败 / 空返回 / 解析失败
// 一律按 ok=false 的 ack 处理，调用方立即收到失败而不是等超时。
func (a *App) send(msg message) error {
	a.writeMu.Lock()
	defer a.writeMu.Unlock()
	data, err := json.Marshal(msg)
	if err != nil {
		return err
	}
	ack := message{Seq: msg.Seq}
	if reply, err := callKotlin(string(data)); err == nil && reply != "" {
		var parsed message
		if json.Unmarshal([]byte(reply), &parsed) == nil {
			ack = parsed
			if ack.Seq == 0 {
				ack.Seq = msg.Seq
			}
		}
	}
	a.dispatchAck(ack)
	return nil
}

// callKotlin 同步调用宿主 onCall，返回宿主给的 JSON 字符串。
func callKotlin(payload string) (string, error) {
	cstr := C.CString(payload)
	defer C.free(unsafe.Pointer(cstr))
	res := C.call_kotlin(cstr)
	if res == nil {
		return "", errors.New("宿主 onCall 调用失败")
	}
	defer C.free(unsafe.Pointer(res))
	return C.GoString(res), nil
}

// jstringToGo 把 C.jstring 转成 Go 字符串；空判断放在 C 侧
// （C.jstring 不能直接与 nil 比较）。
func jstringToGo(env *C.JNIEnv, s C.jstring) string {
	cs := C.jstring_copy(env, s)
	if cs == nil {
		return ""
	}
	defer C.free(unsafe.Pointer(cs))
	return C.GoString(cs)
}

// logApp 专用于转发 stdout/stderr，与用户 App 实例分开，
// 避免日志转发和业务调用共用 pending。
var logApp *App

// redirectStdio 把 os.Stdout / os.Stderr 替换为管道写端，读端按行组成
// {"op":"log"} 消息发往宿主，用户代码里的 fmt.Println 仍能进壳运行日志。
func redirectStdio() {
	logApp = &App{
		pending:  make(map[int64]chan message),
		handlers: make(map[string]map[string]func(Event)),
		done:     make(chan struct{}),
	}
	if r, w, err := os.Pipe(); err == nil {
		os.Stdout = w
		go forwardLogs(r)
	}
	if r, w, err := os.Pipe(); err == nil {
		os.Stderr = w
		go forwardLogs(r)
	}
}

func forwardLogs(r *os.File) {
	scanner := bufio.NewScanner(r)
	scanner.Buffer(make([]byte, 0, 64*1024), 1024*1024)
	for scanner.Scan() {
		if logApp != nil {
			logApp.send(message{Op: "log", Text: scanner.Text()})
		}
	}
}
