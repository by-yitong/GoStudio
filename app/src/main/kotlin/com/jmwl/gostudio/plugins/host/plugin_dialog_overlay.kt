package com.jmwl.gostudio.plugins.host

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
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
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class plugin_dialog_progress(val message: String, val percent: Int?)

object plugin_dialog_overlay {

    private val gate = Mutex()
    private val progress_slot = AtomicBoolean(false)
    private val main_handler = Handler(Looper.getMainLooper())

    suspend fun confirm(
        activity: Activity,
        title: String,
        message: String,
        confirm_text: String,
        cancel_text: String?
    ): Boolean {
        val live = live_activity(activity) ?: return false
        return gate.withLock {
            show_on(live) { on_done ->
                confirm_content(title, message, confirm_text, cancel_text, on_done)
            }
        }
    }

    suspend fun prompt(activity: Activity, title: String, message: String, initial: String): String? {
        val live = live_activity(activity) ?: return null
        return gate.withLock {
            show_on(live) { on_done ->
                prompt_content(title, message, initial, on_done)
            }
        }
    }

    suspend fun choose(activity: Activity, title: String, options: List<Ui.Choice>): Ui.Choice? {
        val live = live_activity(activity) ?: return null
        return gate.withLock {
            show_on(live) { on_done ->
                choose_content(title, options, on_done)
            }
        }
    }

    suspend fun <T> with_progress(activity: Activity?, title: String, block: suspend (Ui.Progress) -> T): T {
        val state = MutableStateFlow(plugin_dialog_progress("", null))
        val progress = Ui.Progress { message, percent ->
            state.value = plugin_dialog_progress(message, percent)
        }
        var dialog: progress_dialog_handle? = null
        var claimed = false
        if (progress_slot.compareAndSet(false, true)) {
            claimed = true
            dialog = live_activity(activity)?.let { claim_progress_dialog(it, title, state) }
        }
        try {
            return block(progress)
        } finally {
            dialog?.close()
            if (claimed) progress_slot.set(false)
        }
    }

    suspend fun install_progress(
        activity: Activity,
        title: String,
        task: suspend (on_log: (String) -> Unit, on_progress: (Int) -> Unit) -> Boolean
    ): Boolean {
        val live = live_activity(activity) ?: return run_task_without_dialog(task)
        gate.withLock {
            val target = live_activity(live) ?: return run_task_without_dialog(task)
            return show_on(target) { on_done ->
                var succeeded = false
                com.jmwl.gostudio.ui.dialogs.common.install_progress_dialog(
                    title = title,
                    task = { on_log, on_progress ->
                        task(on_log, on_progress).also { succeeded = it }
                    },
                    on_dismiss = { on_done(succeeded) },
                    on_success = { on_done(true) },
                    on_minimize = {}
                )
            }
        }
    }

    private suspend fun run_task_without_dialog(
        task: suspend (on_log: (String) -> Unit, on_progress: (Int) -> Unit) -> Boolean
    ): Boolean = runCatching { task({ }, { }) }.getOrElse { error ->
        com.jmwl.gostudio.core.logging.logger_manager.e(
            "plugin-host",
            "安装过程出错: ${error.message ?: error::class.java.simpleName}"
        )
        false
    }

    private fun live_activity(activity: Activity?): Activity? =
        activity?.takeIf { !it.isFinishing && !it.isDestroyed }

    private class progress_dialog_handle(private val view: ComposeView) {
        fun close() {
            main_handler.post {
                (view.parent as? ViewGroup)?.removeView(view)
            }
        }
    }

    private suspend fun claim_progress_dialog(
        activity: Activity,
        title: String,
        state: MutableStateFlow<plugin_dialog_progress>
    ): progress_dialog_handle? = suspendCancellableCoroutine { continuation ->
        val handle_ref = AtomicReference<progress_dialog_handle?>(null)
        continuation.invokeOnCancellation {
            handle_ref.get()?.close()
        }
        main_handler.post {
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
            if (continuation.isActive) {
                continuation.resume(placed.getOrNull())
            }
        }
    }

    private class overlay_release {
        val released = AtomicBoolean(false)
    }

    private suspend fun <T> show_on(activity: Activity, content: @Composable ((T) -> Unit) -> Unit): T {
        val release = overlay_release()
        return suspendCancellableCoroutine { continuation ->
            main_handler.post {
                val placed = runCatching {
                    place_overlay(activity, content, continuation, release)
                }
                if (placed.isFailure && release.released.compareAndSet(false, true)) {
                    continuation.resumeWith(Result.failure(placed.exceptionOrNull()!!))
                }
            }
        }
    }

    private fun <T> place_overlay(
        activity: Activity,
        content: @Composable ((T) -> Unit) -> Unit,
        continuation: kotlinx.coroutines.CancellableContinuation<T>,
        release: overlay_release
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
                    if (release.released.compareAndSet(false, true)) {
                        continuation.resumeWith(
                            Result.failure(IllegalStateException("弹窗所在界面已销毁"))
                        )
                    }
                }
            }
        )
        var placed = false
        fun remove_overlay() {
            if (placed) {
                main_handler.post {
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
                main_handler.post { (overlay.parent as? ViewGroup)?.removeView(overlay) }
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
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth()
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
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp)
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
            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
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
