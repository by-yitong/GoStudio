package com.jmwl.gostudio.plugins.host

import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.jmwl.gostudio.activity.main_activity
import com.jmwl.gostudio.activity.plugin_screen_activity
import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.gostudio_application
import com.jmwl.gostudio.pluginapi.FloatingHandle
import com.jmwl.gostudio.pluginapi.PluginSelf
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.plugins.plugin_manager
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

object main_plugin_navigator : plugin_ui_navigator {

    private const val LOG_TAG = "main_plugin_navigator"
    internal var page_bind_timeout_millis: Long = 10_000L
    internal var page_dispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Main

    @Volatile
    private var nav_controller: NavController? = null
    private val pending_pages = ConcurrentLinkedQueue<Pair<String, CompletableDeferred<Unit>>>()

    fun bind(nav_controller: NavController, scope: CoroutineScope) {
        this.nav_controller = nav_controller
        while (true) {
            val entry = pending_pages.poll() ?: break
            val (token, ready) = entry
            scope.launch { nav_controller.navigate("plugin_page/$token") }
            ready.complete(Unit)
        }
    }

    fun unbind() {
        nav_controller = null
    }

    override suspend fun open_sheet(owner: String, view_id: String, title: String?, input: Any?): Any? {
        val activity = live_activity() ?: return log_and_null("openSheet($owner/$view_id): 没有前台界面")
        val plugin = plugin_self_of(owner) ?: return log_and_null("openSheet($owner/$view_id): 插件不存在")
        val token = plugin_view_transfers.put(plugin_view_request(owner, view_id, title, input, plugin))
        val deferred = plugin_view_transfers.await_result(token)
        try {
            return plugin_dialog_overlay.show_stacked_overlay(activity, null as Any?) { on_done ->
                plugin_sheet_content(token) { result ->
                    plugin_view_transfers.complete_result(token, result)
                    on_done(result)
                }
            }
        } finally {
            plugin_view_transfers.clear(token)
            deferred.complete(null)
        }
    }

    override suspend fun open_page(owner: String, view_id: String, input: Any?): Any? {
        val plugin = plugin_self_of(owner) ?: return log_and_null("openPage($owner/$view_id): 插件不存在")
        val token = plugin_view_transfers.put(plugin_view_request(owner, view_id, null, input, plugin))
        return open_page_in_navigator_scope(token).await()
    }

    internal fun open_page_in_navigator_scope(token: String): CompletableDeferred<Any?> {
        val deferred = plugin_view_transfers.await_result(token)
        val scope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + page_dispatcher)
        scope.launch {
            val ready = CompletableDeferred<Unit>()
            val entry = token to ready
            try {
                pending_pages.add(entry)
                plugin_dialog_overlay.post {
                    val controller = nav_controller
                    if (controller != null && pending_pages.remove(entry)) {
                        bring_main_to_front()
                        controller.navigate("plugin_page/$token")
                        ready.complete(Unit)
                    }
                }
                if (withTimeoutOrNull(page_bind_timeout_millis) { ready.await() } == null) {
                    log_and_null("openPage: 主界面未就绪")
                    deferred.complete(null)
                }
                deferred.await()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } finally {
                pending_pages.remove(entry)
                plugin_view_transfers.clear(token)
                deferred.complete(null)
            }
        }
        return deferred
    }

    override suspend fun open_screen(owner: String, view_id: String, input: Any?): Any? {
        val plugin = plugin_self_of(owner) ?: return log_and_null("openScreen($owner/$view_id): 插件不存在")
        val activity = live_activity() ?: return log_and_null("openScreen($owner/$view_id): 没有前台界面")
        val token = plugin_view_transfers.put(
            plugin_view_request(owner, view_id, screen_view_title_of(owner, view_id), input, plugin)
        )
        val deferred = plugin_view_transfers.await_result(token)
        try {
            plugin_dialog_overlay.post {
                val started = runCatching {
                    activity.startActivity(
                        Intent(activity, plugin_screen_activity::class.java)
                            .putExtra(plugin_screen_activity.EXTRA_TOKEN, token)
                    )
                }
                if (started.isFailure) {
                    plugin_view_transfers.complete_result(token, null)
                }
            }
            return deferred.await()
        } finally {
            plugin_view_transfers.clear(token)
            deferred.complete(null)
        }
    }

    /** 编辑器侧栏面板已挂载时在面板里打开,不在编辑器里时回落为整页([open_page])打开。 */
    override suspend fun open_side(owner: String, view_id: String, input: Any?): Any? {
        if (editor_side_panel_host.attached.value) {
            return editor_side_panel_host.open(owner, view_id, input)
        }
        return open_page(owner, view_id, input)
    }

    override suspend fun open_web(url: String, title: String?) {
        register_builtin_web_view()
        open_screen(builtin_owner, "web", web_view_input(url, title))
    }

    override fun open_file(file: String, symbol: String?) {
        editor_file_opener.open(editor_project_holder.current, file, symbol)
    }

    override suspend fun import_project(path: String): Boolean =
        project_import_opener.import_project(path)

    override fun show_floating(owner: String, view_id: String, input: Any?): FloatingHandle {
        val plugin = plugin_self_of(owner)
        if (plugin == null) {
            logger_manager.i(LOG_TAG, "showFloating($owner/$view_id) 返回已关闭句柄:插件不存在")
            return closed_floating_handle
        }
        return plugin_floating_host.show(plugin_view_request(owner, view_id, null, input, plugin))
    }

    internal fun bring_main_to_front() {
        val context = foreground_activity_tracker.current_activity() ?: gostudio_application.instance
        runCatching {
            context.startActivity(
                Intent(context, main_activity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            )
        }
    }

    private fun live_activity(): Activity? =
        foreground_activity_tracker.current_activity()?.takeIf { !it.isFinishing && !it.isDestroyed }

    private fun log_and_null(message: String): Any? {
        logger_manager.i(LOG_TAG, message)
        return null
    }
}

internal fun screen_view_title_of(owner: String, view_id: String): String? =
    runCatching { plugin_host.runtime.registry.views.value }
        .getOrNull()
        ?.firstOrNull { it.owner == owner && it.id == view_id }
        ?.title

internal fun plugin_self_of(owner: String): PluginSelf? {
    val app = gostudio_application.instance
    if (owner == builtin_owner) {
        return PluginSelf(
            id = builtin_owner,
            version = "",
            dir = app.filesDir,
            assetsDir = File(app.filesDir, "assets"),
            dataDir = app.cacheDir
        )
    }
    val instance = plugin_manager.all().firstOrNull { it.id == owner } ?: return null
    return PluginSelf(
        id = instance.manifest.id,
        version = instance.manifest.version,
        dir = instance.dir,
        assetsDir = File(instance.dir, "assets"),
        dataDir = File(File(app.filesDir, "home/gostudio/plugin-data"), owner)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun plugin_sheet_content(token: String, on_done: (Any?) -> Unit) {
    val request = remember(token) {
        plugin_view_transfers.peek(token) as? plugin_view_request
    }
    if (request == null) {
        LaunchedEffect(token) { on_done(null) }
        return
    }
    val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val animation_scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(request.title ?: request.plugin.id) }
    var finished by remember { mutableStateOf(false) }

    fun finish_with(result: Any?) {
        if (finished) return
        finished = true
        animation_scope.launch {
            try {
                sheet_state.hide()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
            }
            on_done(result)
        }
    }

    val scope = remember {
        plugin_view_scope(
            plugin = request.plugin,
            project = editor_project_holder.current,
            input = request.input,
            activity = null,
            container = com.jmwl.gostudio.pluginapi.UiContainers.SHEET,
            on_title = { title = it },
            on_close = { result -> finish_with(result) }
        )
    }

    ModalBottomSheet(
        onDismissRequest = { finish_with(null) },
        sheetState = sheet_state
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .padding(horizontal = 16.dp)
            ) {
                plugin_view_host(request.owner, request.view_id, scope, on_unavailable = {})
            }
        }
    }
}
