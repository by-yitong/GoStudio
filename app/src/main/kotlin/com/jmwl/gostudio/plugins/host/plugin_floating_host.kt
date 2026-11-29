package com.jmwl.gostudio.plugins.host

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jmwl.gostudio.R
import com.jmwl.gostudio.gostudio_application
import com.jmwl.gostudio.pluginapi.FloatingHandle
import com.jmwl.gostudio.ui.theme.app_theme_provider
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

internal class floating_window_lifecycle_owner : LifecycleOwner, ViewModelStoreOwner,
    SavedStateRegistryOwner, OnBackPressedDispatcherOwner {

    private val lifecycle_registry = LifecycleRegistry(this)
    private val saved_state_controller = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    private val back_dispatcher = OnBackPressedDispatcher()

    override val lifecycle: Lifecycle get() = lifecycle_registry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = saved_state_controller.savedStateRegistry
    override val onBackPressedDispatcher: OnBackPressedDispatcher get() = back_dispatcher

    fun engage() {
        saved_state_controller.performRestore(null)
        lifecycle_registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycle_registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycle_registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun destroy() {
        lifecycle_registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycle_registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycle_registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }
}

internal class floating_window_handle internal constructor(
    private val window_manager: WindowManager,
    private val view: View,
    private val params: WindowManager.LayoutParams,
    private val lifecycle_owner: floating_window_lifecycle_owner
) {
    private val closed = AtomicBoolean(false)
    private val main_handler = Handler(Looper.getMainLooper())

    fun drag_by(dx: Float, dy: Float) {
        if (closed.get()) return
        val metrics = view.resources.displayMetrics
        params.x = (params.x + dx.roundToInt()).coerceIn(0, (metrics.widthPixels - view.width).coerceAtLeast(0))
        params.y = (params.y + dy.roundToInt()).coerceIn(0, (metrics.heightPixels - view.height).coerceAtLeast(0))
        runCatching { window_manager.updateViewLayout(view, params) }
    }

    fun close() {
        main_handler.post {
            if (closed.get()) return@post
            runCatching { window_manager.removeView(view) }
            lifecycle_owner.destroy()
            closed.set(true)
        }
    }
}

object plugin_floating_host {

    private val main_handler = Handler(Looper.getMainLooper())

    internal fun show(request: plugin_view_request): FloatingHandle {
        val handle_ref = AtomicReference<floating_window_handle?>(null)
        main_handler.post {
            val activity = foreground_activity_tracker.current_activity()
            if (activity == null) return@post
            if (!Settings.canDrawOverlays(activity)) {
                runCatching {
                    activity.startActivity(overlay_permission_intent(activity))
                }
                return@post
            }
            handle_ref.set(attach_window(activity, request))
        }
        return object : FloatingHandle {
            private val closed = AtomicBoolean(false)

            override fun close() {
                if (!closed.compareAndSet(false, true)) return
                main_handler.post { handle_ref.get()?.close() }
            }
        }
    }

    private fun overlay_permission_intent(activity: Activity): Intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${activity.packageName}")
    )

    private fun attach_window(activity: Activity, request: plugin_view_request): floating_window_handle? {
        val window_manager = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = activity.resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (24 * density).toInt()
            y = (96 * density).toInt()
        }
        val themed_context = android.view.ContextThemeWrapper(
            gostudio_application.instance,
            R.style.Theme_GoStudio_MaterialPage
        )
        val lifecycle_owner = floating_window_lifecycle_owner()
        val compose = ComposeView(themed_context)
        val handle = floating_window_handle(window_manager, compose, params, lifecycle_owner)
        compose.setViewTreeLifecycleOwner(lifecycle_owner)
        compose.setViewTreeViewModelStoreOwner(lifecycle_owner)
        compose.setViewTreeSavedStateRegistryOwner(lifecycle_owner)
        compose.setViewTreeOnBackPressedDispatcherOwner(lifecycle_owner)
        compose.setContent {
            app_theme_provider {
                floating_content(request, handle)
            }
        }
        return try {
            lifecycle_owner.engage()
            window_manager.addView(compose, params)
            handle
        } catch (error: Throwable) {
            lifecycle_owner.destroy()
            null
        }
    }
}

@Composable
private fun floating_content(request: plugin_view_request, handle: floating_window_handle) {
    var title by remember { mutableStateOf(request.title ?: request.plugin.id) }
    val scope = remember {
        plugin_view_scope(
            plugin = request.plugin,
            project = editor_project_holder.current,
            input = request.input,
            activity = null,
            container = com.jmwl.gostudio.pluginapi.UiContainers.FLOATING,
            on_title = { title = it },
            on_close = { handle.close() }
        )
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = app_theme_provider.colors.card_bg,
        shadowElevation = 6.dp,
        modifier = Modifier.width(280.dp)
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures { change, amount ->
                            change.consume()
                            handle.drag_by(amount.x, amount.y)
                        }
                    }
                    .padding(start = 14.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { handle.close() }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "关闭",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp)
            ) {
                plugin_view_host(request.owner, request.view_id, scope, on_unavailable = {})
            }
        }
    }
}
