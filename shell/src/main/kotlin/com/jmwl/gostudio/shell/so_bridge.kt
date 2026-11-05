package com.jmwl.gostudio.shell

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * Go 侧 so 桥：Go 逻辑编译为 libgobin.so（打包器注入 APK 的 lib/arm64-v8a/），
 * init 里 System.loadLibrary 加载，Kotlin 经 external fun 直调 Go 导出符号；
 * Go 通过 bridgeInit 持有的桥对象同步回调 onCall，ack 以返回值传回。
 * JSON 协议与原 stdin/stdout 行协议完全一致（op/vid/action/text/seq 等字段不变）。
 */
object so_bridge {
    init {
        System.loadLibrary("gobin")
    }

    // ---- Kotlin -> Go（JNI 导出符号由 Go 侧保证） ----

    /** 传入桥对象（即本 object）与运行环境，1=成功 0=失败。 */
    external fun bridgeInit(bridge: Any, dns: String, certDir: String): Int

    /** 拉起 Go 侧 main，1=已拉起 0=早已启动。 */
    external fun bridgeStart(): Int

    /** 事件与关闭通知（{"op":"event",...} / {"op":"close"}）。 */
    external fun bridgeEvent(json: String)

    private val main_handler = Handler(Looper.getMainLooper())
    @Volatile private var bound_handler: shell_activity? = null
    @Volatile private var bound_log: ((String) -> Unit)? = null
    @Volatile private var closed = false

    /** Activity onStart 绑定宿主与日志出口；onCall 在绑定后的引用上执行。 */
    fun bind(handler: shell_activity, on_log: (String) -> Unit) {
        bound_handler = handler
        bound_log = on_log
    }

    /**
     * Go -> Kotlin 同步回调（方法名与签名被 Go 侧 GetMethodID 缓存，不可改动），
     * 返回 ack JSON 字符串。语义与原 standalone_bridge.handle_line 一致：
     * set_text/set_image/log post 主线程后立即 ack；
     * set_property/get_property/invoke/get_text/system 提交主线程同步等结果；
     * quit 先 ack 再退出界面。
     */
    fun onCall(json: String): String {
        val msg = runCatching { JSONObject(json) }.getOrNull()
            // 契约上 Go 侧只发合法 JSON，此处仅兜底防止异常穿透 JNI
            ?: return ack(0, ok = false, text = "invalid json")
        val handler = bound_handler ?: return ack(msg.optLong("seq"), ok = false, text = "bridge not bound")
        return when (msg.optString("op")) {
            "set_text" -> {
                val vid = msg.optString("vid")
                val text = msg.optString("text")
                main_handler.post { handler.on_set_text(vid, text) }
                ack(msg.optLong("seq"))
            }
            "set_image" -> {
                val vid = msg.optString("vid")
                val url = msg.optString("text")
                main_handler.post { handler.on_set_image(vid, url) }
                ack(msg.optLong("seq"))
            }
            "set_property" -> {
                val vid = msg.optString("vid")
                val name = msg.optString("action")
                val task = FutureTask { handler.on_set_property(vid, name, msg) }
                main_handler.post(task)
                val result = runCatching { task.get(5, TimeUnit.SECONDS) }.getOrNull()
                ack(msg.optLong("seq"), ok = result != null, text = result ?: "error")
            }
            "get_property" -> {
                val vid = msg.optString("vid")
                val name = msg.optString("action")
                val task = FutureTask { handler.on_get_property(vid, name) }
                main_handler.post(task)
                val result = runCatching { task.get(5, TimeUnit.SECONDS) }.getOrNull()
                ack(msg.optLong("seq"), ok = result != null, text = result ?: "error")
            }
            "invoke" -> {
                val vid = msg.optString("vid")
                val action = msg.optString("action")
                val task = FutureTask { handler.on_invoke(vid, action, msg) }
                main_handler.post(task)
                val result = runCatching { task.get(5, TimeUnit.SECONDS) }.getOrNull()
                ack(msg.optLong("seq"), ok = result != null, text = result ?: "error")
            }
            "get_text" -> {
                val vid = msg.optString("vid")
                val task = FutureTask { handler.on_get_text(vid) }
                main_handler.post(task)
                val text = runCatching { task.get(5, TimeUnit.SECONDS) }.getOrDefault("")
                ack(msg.optLong("seq"), text = text)
            }
            "log" -> {
                val logger = bound_log
                val text = msg.optString("text")
                main_handler.post { logger?.invoke(text) }
                ack(msg.optLong("seq"))
            }
            "system" -> {
                val action = msg.optString("action")
                val task = FutureTask { handler.on_system_call(action, msg) }
                main_handler.post(task)
                val result = runCatching { task.get(5, TimeUnit.SECONDS) }.getOrNull()
                ack(msg.optLong("seq"), ok = result != null, text = result)
            }
            "quit" -> {
                val quit_ack = ack(msg.optLong("seq"))
                main_handler.post { handler.on_quit() }
                quit_ack
            }
            else -> ack(msg.optLong("seq"), ok = false, text = "不支持的 op: ${msg.optString("op")}")
        }
    }

    /** 控件/生命周期事件下发（与原 send_event 字段一致）。 */
    fun send_event(id: String, event: String, text: String = "", number: Double = 0.0, checked: Boolean = false) {
        bridgeEvent(
            JSONObject()
                .put("op", "event")
                .put("vid", id)
                .put("event", event)
                .put("text", text)
                .put("number", number)
                .put("boolean", checked)
                .toString()
        )
    }

    fun send_lifecycle(event: String) {
        send_event("", event)
    }

    /** 通知 Go 侧关闭（一次性防重入；.so 常驻本进程不可卸载，属预期）。 */
    fun stop() {
        if (closed) return
        closed = true
        runCatching { bridgeEvent("{\"op\":\"close\"}") }
    }

    /**
     * Android 没有 /etc/resolv.conf，Go 侧解析不了域名。
     * 取系统 DNS 服务器（活动网络优先，IPv4 优先）经 bridgeInit 传给 Go，
     * appsdk 的 netdns.go 会用它接管 net.DefaultResolver。
     */
    fun system_dns_servers(context: Context): List<String> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val active = runCatching { cm.activeNetwork }.getOrNull()
        val servers = runCatching { cm.allNetworks }.getOrDefault(emptyArray())
            .sortedByDescending { it == active }
            .flatMap { network ->
                runCatching { cm.getLinkProperties(network)?.dnsServers ?: emptyList() }
                    .getOrDefault(emptyList())
            }
            .mapNotNull { it.hostAddress }
            .distinct()
        val ipv4 = servers.filter { !it.contains(':') }
        return (if (ipv4.isNotEmpty()) ipv4 else servers).take(3)
    }

    /**
     * Android 系统 CA 证书目录：Go 的 x509 只认 Linux 证书路径（Android 上不存在），
     * HTTPS 会报 x509 unknown authority；显式指向 Android 系统 CA
     * （Android 14+ 在 conscrypt apex，更早版本在 /system）。
     */
    fun certificate_dir(): String? =
        listOf("/apex/com.android.conscrypt/cacerts", "/system/etc/security/cacerts")
            .firstOrNull { File(it).isDirectory }

    private fun ack(seq: Long, ok: Boolean = true, text: String? = null): String {
        val result = JSONObject().put("op", "ack").put("seq", seq).put("ok", ok)
        if (text != null) result.put("text", text)
        return result.toString()
    }
}
