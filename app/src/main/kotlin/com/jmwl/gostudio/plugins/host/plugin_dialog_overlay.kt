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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.Ui
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object plugin_dialog_overlay {

    private val gate = Mutex()
    private val main_handler = Handler(Looper.getMainLooper())

    suspend fun confirm(
        activity: Activity,
        title: String,
        message: String,
        confirm_text: String,
        cancel_text: String?
    ): Boolean = gate.withLock {
        show_on(activity) { on_done ->
            confirm_content(title, message, confirm_text, cancel_text, on_done)
        }
    }

    suspend fun prompt(activity: Activity, title: String, message: String, initial: String): String? =
        gate.withLock {
            show_on(activity) { on_done ->
                prompt_content(title, message, initial, on_done)
            }
        }

    suspend fun choose(activity: Activity, title: String, options: List<Ui.Choice>): Ui.Choice? =
        gate.withLock {
            show_on(activity) { on_done ->
                choose_content(title, options, on_done)
            }
        }

    suspend fun <T> with_progress(activity: Activity, title: String, block: suspend (Ui.Progress) -> T): T =
        gate.withLock {
            show_on(activity) { on_done ->
                with_progress_content(title, block, on_done)
            }
        }

    suspend fun install_progress(
        activity: Activity,
        title: String,
        task: suspend (on_log: (String) -> Unit, on_progress: (Int) -> Unit) -> Boolean
    ): Boolean = gate.withLock {
        show_on(activity) { on_done ->
            install_progress_content(title, task, on_done)
        }
    }

    private class overlay_release {
        val released = AtomicBoolean(false)
    }

    private suspend fun <T> show_on(activity: Activity, content: @Composable ((T) -> Unit) -> Unit): T {
        if (activity.isFinishing || activity.isDestroyed) {
            throw IllegalStateException("前台界面已销毁,无法显示插件弹窗")
        }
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
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            for (option in options) {
                androidx.compose.material3.Surface(
                    onClick = { on_done(option) },
                    color = MaterialTheme.colorScheme.surface,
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

@Composable
private fun <T> with_progress_content(
    title: String,
    block: suspend (Ui.Progress) -> T,
    on_done: (T) -> Unit
) {
    var message by remember { mutableStateOf("") }
    var percent by remember { mutableStateOf<Int?>(null) }
    val progress = remember {
        Ui.Progress { update_message, update_percent ->
            message = update_message
            percent = update_percent
        }
    }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (message.isNotEmpty()) {
                    Text(message)
                }
                when (val value = percent) {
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
    LaunchedEffect(Unit) {
        val result = block(progress)
        on_done(result)
    }
}

@Composable
private fun install_progress_content(
    title: String,
    task: suspend (on_log: (String) -> Unit, on_progress: (Int) -> Unit) -> Boolean,
    on_done: (Boolean) -> Unit
) {
    val colors = app_theme_provider.colors
    val list_state = rememberLazyListState()
    var is_running by remember { mutableStateOf(true) }
    var succeeded by remember { mutableStateOf(false) }
    var current_progress by remember { mutableIntStateOf(0) }
    val logs = remember { mutableStateListOf<String>() }

    fun add_log(text: String) {
        if (text.startsWith("\r") && logs.isNotEmpty()) {
            logs[logs.lastIndex] = text.removePrefix("\r")
        } else {
            logs.add(text)
        }
    }

    LaunchedEffect(Unit) {
        val ok = task({ line -> add_log(line) }, { value -> current_progress = value })
        is_running = false
        succeeded = ok
        if (ok) {
            delay(1500)
            on_done(true)
        }
    }

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) list_state.animateScrollToItem(logs.lastIndex)
    }

    AlertDialog(
        onDismissRequest = { if (!is_running) on_done(succeeded) },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    LazyColumn(
                        state = list_state,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        items(logs) { line ->
                            Text(
                                text = line,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (is_running) {
                    LinearProgressIndicator(
                        progress = { current_progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                } else {
                    Text(
                        text = if (succeeded) "操作成功" else "操作失败",
                        fontSize = 12.sp,
                        color = if (succeeded) colors.success else colors.danger
                    )
                }
            }
        },
        confirmButton = {
            if (!is_running) {
                TextButton(onClick = { on_done(succeeded) }) { Text(if (succeeded) "完成" else "关闭") }
            }
        },
        dismissButton = {}
    )
}
