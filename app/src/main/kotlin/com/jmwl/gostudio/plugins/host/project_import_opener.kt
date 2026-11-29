package com.jmwl.gostudio.plugins.host

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal object project_import_opener {

    internal var bind_timeout_millis = 10_000L
    internal var poll_interval_millis = 50L

    @Volatile
    private var handler: (suspend (String) -> Boolean)? = null

    @Volatile
    var bring_main_to_front: () -> Unit = { main_plugin_navigator.bring_main_to_front() }

    /** 登记真正的项目导入实现(由主界面接线),[import_project] 会调用它。 */
    fun register(handler: suspend (String) -> Boolean) {
        this.handler = handler
    }

    /** 取消已登记的导入实现。 */
    fun unregister() {
        handler = null
    }

    /** 把目录交给已登记的实现导入并返回其结果:路径不是目录直接返回 false;主界面还没接线时先把它带到前台,最多等 bind_timeout_millis,等不到也返回 false。 */
    suspend fun import_project(path: String): Boolean {
        val dir = File(path)
        if (!dir.isDirectory) return false
        handler?.let { return run_handler(it, dir.absolutePath) }
        bring_main_to_front()
        val deadline = System.currentTimeMillis() + bind_timeout_millis
        while (handler == null && System.currentTimeMillis() < deadline) {
            delay(poll_interval_millis)
        }
        val ready = handler ?: return false
        return run_handler(ready, dir.absolutePath)
    }

    /** 执行导入实现,把取消以外的异常吞掉并按失败处理。 */
    private suspend fun run_handler(target: suspend (String) -> Boolean, path: String): Boolean = try {
        target(path)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Throwable) {
        false
    }

    /** 测试复位:清空登记并恢复默认的「把主界面带到前台」钩子。 */
    internal fun reset() {
        handler = null
        bring_main_to_front = { main_plugin_navigator.bring_main_to_front() }
    }
}
