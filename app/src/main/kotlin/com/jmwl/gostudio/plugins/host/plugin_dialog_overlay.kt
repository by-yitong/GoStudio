package com.jmwl.gostudio.plugins.host

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.Ui
import com.jmwl.gostudio.ui.theme.app_text_field
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class plugin_dialog_progress(val message: String, val percent: Int?)

internal class progress_dialog_handle internal constructor(private val view: ComposeView) {
    fun close() {
        plugin_dialog_overlay.post {
            (view.parent as? ViewGroup)?.removeView(view)
        }
    }
}

object plugin_dialog_overlay {

    private val gate = Mutex()
    internal val gate_for_test: Mutex get() = gate
    private val progress_slot = AtomicBoolean(false)
    private val main_handler by lazy { Handler(Looper.getMainLooper()) }
    internal var main_poster: (Runnable) -> Unit = { main_handler.post(it) }

    internal fun post(runnable: Runnable) {
        main_poster(runnable)
    }

    internal fun is_progress_slot_busy(): Boolean = progress_slot.get()

    internal suspend fun <T> show_exclusive_overlay(
        activity: Activity,
        default: T,
        content: @Composable ((T) -> Unit) -> Unit
    ): T = gate.withLock {
        show_on(activity, default, content)
    }

    internal suspend fun <T> show_stacked_overlay(
        activity: Activity,
        default: T,
        content: @Composable ((T) -> Unit) -> Unit
    ): T = show_on(activity, default, content)

    suspend fun confirm(
        activity: Activity?,
        title: String,
        message: String,
        confirm_text: String,
        cancel_text: String?
    ): Boolean {
        val live = live_activity(activity) ?: return false
        return show_exclusive_overlay(live, false) { on_done ->
            confirm_content(title, message, confirm_text, cancel_text, on_done)
        }
    }

    suspend fun prompt(activity: Activity?, title: String, message: String, initial: String): String? {
        val live = live_activity(activity) ?: return null
        return show_exclusive_overlay(live, null as String?) { on_done ->
            prompt_content(title, message, initial, on_done)
        }
    }

    suspend fun choose(activity: Activity?, title: String, options: List<Ui.Choice>): Ui.Choice? {
        val live = live_activity(activity) ?: return null
        return show_exclusive_overlay(live, null as Ui.Choice?) { on_done ->
            choose_content(title, options, on_done)
        }
    }

    suspend fun <T> with_progress(activity: Activity?, title: String, block: suspend (Ui.Progress) -> T): T {
        return run_with_progress_dialog(
            claim = { state ->
                live_activity(activity)?.let { target ->
                    claim_progress_dialog(target, title, state)
                }
            },
            block = block
        )
    }

    internal suspend fun <T> run_with_progress_dialog(
        claim: suspend (MutableStateFlow<plugin_dialog_progress>) -> progress_dialog_handle?,
        block: suspend (Ui.Progress) -> T
    ): T {
        val state = MutableStateFlow(plugin_dialog_progress("", null))
        val progress = Ui.Progress { message, percent ->
            state.value = plugin_dialog_progress(message, percent)
        }
        var dialog: progress_dialog_handle? = null
        var claimed = false
        try {
            if (progress_slot.compareAndSet(false, true)) {
                claimed = true
                dialog = claim(state)
            }
            return block(progress)
        } finally {
            dialog?.close()
            if (claimed) progress_slot.set(false)
        }
    }

    suspend fun install_progress(
        activity: Activity?,
        title: String,
        task: suspend (on_log: (String) -> Unit, on_progress: (Int) -> Unit) -> Boolean
    ): Boolean {
        val log_lines = MutableStateFlow<List<String>>(emptyList())
        val percent = MutableStateFlow(0)
        val outcome = CompletableDeferred<Boolean>()
        val live = live_activity(activity)
        fun append_log(line: String) {
            log_lines.update { it + line }
        }
        coroutineScope {
            val work = launch {
                try {
                    val ok = task(
                        { line -> append_log(line) },
                        { value -> percent.value = value.coerceIn(0, 100) }
                    )
                    outcome.complete(ok)
                } catch (error: CancellationException) {
                    outcome.complete(false)
                    throw error
                } catch (error: Throwable) {
                    append_log("安装过程出错: ${error.message ?: error::class.java.simpleName}")
                    outcome.complete(false)
                }
            }
            if (live != null) {
                gate.withLock {
                    live_activity(live)?.let { target ->
                        show_on(target, Unit) { on_done ->
                            com.jmwl.gostudio.ui.dialogs.common.install_progress_dialog(
                                title = title,
                                task = { on_log, on_progress ->
                                    coroutineScope {
                                        val log_relay = launch {
                                            var sent = 0
                                            log_lines.collect { lines ->
                                                while (sent < lines.size) {
                                                    on_log(lines[sent])
                                                    sent += 1
                                                }
                                            }
                                        }
                                        val percent_relay = launch {
                                            var last = -1
                                            percent.collect { value ->
                                                if (value != last) {
                                                    on_progress(value)
                                                    last = value
                                                }
                                            }
                                        }
                                        val ok = outcome.await()
                                        log_relay.cancel()
                                        percent_relay.cancel()
                                        ok
                                    }
                                },
                                on_dismiss = { on_done(Unit) },
                                on_success = { on_done(Unit) },
                                on_minimize = { on_done(Unit) }
                            )
                        }
                    }
                }
            }
            work.join()
        }
        return outcome.await()
    }

    private fun live_activity(activity: Activity?): Activity? =
        activity?.takeIf { !it.isFinishing && !it.isDestroyed }

    private suspend fun claim_progress_dialog(
        activity: Activity,
        title: String,
        state: MutableStateFlow<plugin_dialog_progress>
    ): progress_dialog_handle? = suspendCancellableCoroutine { continuation ->
        val handle_ref = AtomicReference<progress_dialog_handle?>(null)
        continuation.invokeOnCancellation { handle_ref.get()?.close() }
        post {
            if (!continuation.isActive) return@post
            val placed = runCatching {
                val content_view = activity.findViewById<ViewGroup>(android.R.id.content)
                if (content_view == null) {
                    null
                } else {
                    val overlay = ComposeView(activity)
                    overlay.setContent {
                        app_theme_provider {
                            progress_content(title, state)
                        }
                    }
                    content_view.addView(
                        overlay,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                    progress_dialog_handle(overlay).also { handle_ref.set(it) }
                }
            }
            val handle = placed.getOrNull()
            if (continuation.isActive) {
                runCatching { continuation.resumeWith(Result.success(handle)) }
                    .onFailure { handle?.close() }
            } else {
                handle?.close()
            }
        }
    }

    private class overlay_release {
        val released = AtomicBoolean(false)
    }

    private suspend fun <T> show_on(
        activity: Activity,
        default: T,
        content: @Composable ((T) -> Unit) -> Unit
    ): T {
        val release = overlay_release()
        return suspendCancellableCoroutine { continuation ->
            post {
                val placed = runCatching {
                    place_overlay(activity, content, continuation, release, default)
                }
                if (placed.isFailure && release.released.compareAndSet(false, true)) {
                    continuation.resumeWith(Result.success(default))
                }
            }
        }
    }

    private fun <T> place_overlay(
        activity: Activity,
        content: @Composable ((T) -> Unit) -> Unit,
        continuation: kotlinx.coroutines.CancellableContinuation<T>,
        release: overlay_release,
        default: T
    ) {
        if (release.released.get()) return
        val content_view = activity.findViewById<ViewGroup>(android.R.id.content)
            ?: throw IllegalStateException("前台界面没有内容视图")
        fun finish_with(result: T) {
            if (!release.released.compareAndSet(false, true)) return
            continuation.resumeWith(Result.success(result))
        }
        val overlay = ComposeView(activity)
        overlay.addOnAttachStateChangeListener(
            object : android.view.View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: android.view.View) {}

                override fun onViewDetachedFromWindow(view: android.view.View) {
                    finish_with(default)
                }
            }
        )
        var placed = false
        fun remove_overlay() {
            if (placed) {
                post {
                    (overlay.parent as? ViewGroup)?.removeView(overlay)
                }
            }
        }
        overlay.setContent {
            app_theme_provider {
                content { result ->
                    finish_with(result)
                    remove_overlay()
                }
            }
        }
        content_view.addView(
            overlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        placed = true
        continuation.invokeOnCancellation {
            if (release.released.compareAndSet(false, true)) {
                post { (overlay.parent as? ViewGroup)?.removeView(overlay) }
            }
        }
    }
}

@Composable
private fun confirm_content(
    title: String,
    message: String,
    confirm_text: String,
    cancel_text: String?,
    on_done: (Boolean) -> Unit
) {
    AlertDialog(
        onDismissRequest = { on_done(false) },
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = { on_done(true) }) { Text(confirm_text) }
        },
        dismissButton = {
            if (cancel_text != null) {
                TextButton(onClick = { on_done(false) }) { Text(cancel_text) }
            }
        }
    )
}

@Composable
private fun prompt_content(
    title: String,
    message: String,
    initial: String,
    on_done: (String?) -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { on_done(null) },
        title = { Text(title) },
        text = {
            Column {
                if (message.isNotEmpty()) {
                    Text(message)
                    Spacer(Modifier.height(8.dp))
                }
                app_text_field(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { on_done(text) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = { on_done(null) }) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun choose_content(
    title: String,
    options: List<Ui.Choice>,
    on_done: (Ui.Choice?) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = { on_done(null) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(options) { _, option ->
                    Surface(
                        onClick = { on_done(option) },
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ListItem(
                            headlineContent = { Text(option.label) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun progress_content(
    title: String,
    state: MutableStateFlow<plugin_dialog_progress>
) {
    val progress by state.collectAsState()
    AlertDialog(
        onDismissRequest = {},
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (progress.message.isNotEmpty()) {
                    Text(progress.message)
                }
                when (val value = progress.percent) {
                    null -> CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    else -> LinearProgressIndicator(
                        progress = { (value.coerceIn(0, 100)) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {}
    )
}
