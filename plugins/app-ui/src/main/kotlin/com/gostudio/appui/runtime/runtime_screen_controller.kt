package com.gostudio.appui.runtime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.content.pm.ActivityInfo
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CalendarView
import android.widget.Chronometer
import android.widget.CompoundButton
import android.widget.DatePicker
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ProgressBar
import android.widget.RatingBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextClock
import android.widget.TextView
import android.widget.TimePicker
import android.widget.Toast
import android.widget.ViewFlipper
import android.webkit.WebView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.Toolbar
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.chip.Chip
import com.google.android.material.color.DynamicColors
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.textfield.TextInputLayout
import com.gostudio.appui.host_binary_file
import com.jmwl.gostudio.pluginapi.ProcessHandle
import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class runtime_screen_controller(
    private val activity: AppCompatActivity,
    private val ui_scope: UiScope,
    private val context_services: PluginContext,
    project_dir: File
) : runtime_bridge.protocol_handler {

    val project_dir: File = project_dir
    val view_scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val views_by_id = mutableMapOf<String, View>()
    private var bridge: runtime_bridge? = null
    private var log_view: TextView? = null
    private var log_scroll: ScrollView? = null
    private var log_expanded = true
    private val started = AtomicBoolean(false)
    private var disposed = false
    var layout_error: String? = null
        private set
    private val page_stack = ArrayDeque<runtime_layout_loader.Result>()
    private lateinit var page_container: FrameLayout
    var content_root: View? = null
        private set
    private val log_lines = ArrayDeque<String>()
    private lateinit var floating_windows: floating_window_manager
    private lateinit var overlays: runtime_overlay_manager
    private var file_picker: androidx.activity.result.ActivityResultLauncher<String>? = null
    private var gallery_permission_launcher: androidx.activity.result.ActivityResultLauncher<String>? = null
    private var pending_gallery_save: String? = null
    private var audio_player: MediaPlayer? = null
    private val main_handler = Handler(Looper.getMainLooper())
    private val lifecycle_gate = runtime_lifecycle_gate()
    private var lifecycle_observer: DefaultLifecycleObserver? = null

    fun build_root(): View {
        DynamicColors.applyToActivityIfAvailable(activity)
        register_pickers()
        floating_windows = floating_window_manager(
            activity = activity,
            base_dir = project_dir,
            register_views = views_by_id::putAll,
            wire_events = ::wire_widget_events,
            on_event = { id, event, value -> bridge?.send_event(id, event, checked = value) }
        )
        overlays = runtime_overlay_manager(
            activity = activity,
            base_dir = project_dir,
            register_views = views_by_id::putAll,
            unregister_views = ::unregister_page_views,
            wire_events = ::wire_widget_events,
            on_event = { id, event, value -> bridge?.send_event(id, event, checked = value) }
        )
        try {
            val first = runtime_layout_loader(activity).load(File(project_dir, "layout.xml"))
            views_by_id.clear()
            page_container = FrameLayout(activity)
            content_root = build_content(page_container)
            show_page(first)
            theme_runtime.apply_activity_state(activity, content_root)
        } catch (e: Exception) {
            layout_error = describe_layout_error(e)
            content_root = build_layout_error_page(layout_error!!)
        }
        return content_root!!
    }

    fun bind_lifecycle(owner: LifecycleOwner) {
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                if (::floating_windows.isInitialized) floating_windows.notify_permission_changed()
                if (lifecycle_gate.should_forward_from_observer()) {
                    bridge?.send_lifecycle("resume")
                }
            }

            override fun onPause(owner: LifecycleOwner) {
                bridge?.send_lifecycle("pause")
            }

            override fun onStop(owner: LifecycleOwner) {
                bridge?.send_lifecycle("stop")
            }
        }
        lifecycle_observer = observer
        owner.lifecycle.addObserver(observer)
    }

    fun on_back() {
        if (theme_runtime.back_pressed_subscribed) {
            bridge?.send_event("", "back_pressed")
            return
        }
        if (!pop_page()) ui_scope.close(null)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        if (::floating_windows.isInitialized) floating_windows.close_all()
        if (::overlays.isInitialized) overlays.close_all()
        stop_audio_player()
        bridge?.send_lifecycle("destroy")
        lifecycle_observer?.let { activity.lifecycle.removeObserver(it) }
        lifecycle_observer = null
        file_picker?.unregister()
        file_picker = null
        gallery_permission_launcher?.unregister()
        gallery_permission_launcher = null
        val b = bridge
        view_scope.launch {
            delay(150)
            b?.stop()
            view_scope.cancel()
        }
    }

    suspend fun start() {
        if (!started.compareAndSet(false, true)) return
        if (layout_error != null) return
        val binary = host_binary_file(project_dir)
        if (!binary.isFile) {
            append_log("错误: 未找到可执行文件 ${binary.absolutePath}，请先构建项目")
            return
        }
        val guest_binary = context_services.processes.guestPath(binary.absolutePath)
        if (guest_binary == null) {
            append_log("错误: 无法把 ${binary.absolutePath} 换算成容器内路径")
            return
        }
        val handle: ProcessHandle = try {
            context_services.processes.start(
                ProcessSpec(
                    command = shell_quote(guest_binary),
                    workingDir = project_dir.absolutePath,
                    stdin = true
                )
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            append_log("错误: 启动失败 ${e.message}")
            return
        }
        val b = runtime_bridge(
            scope = view_scope,
            on_ui_log = { line -> append_log(line) },
            on_exit = { }
        )
        bridge = b
        b.start(handle, this)
        b.send_lifecycle("create")
        b.send_lifecycle("start")
        lifecycle_gate.mark_started()
        if (activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            b.send_lifecycle("resume")
        }
        append_log("已启动 ${project_dir.name}")
    }

    private fun register_pickers() {
        val component = activity as? androidx.activity.ComponentActivity ?: return
        file_picker = component.activityResultRegistry.register(
            "appui_file_pick_${System.identityHashCode(this)}",
            ActivityResultContracts.GetContent()
        ) { uri ->
            view_scope.launch {
                val copied = uri?.let { runCatching { copy_picked_file(it) }.getOrNull() }
                val reply = file_picked_reply_of(picked = uri != null, copied_path = copied)
                main_handler.post {
                    if (reply.warn_copy_failed) append_log("警告: 所选文件拷贝失败")
                    bridge?.send_event("", "file_picked", text = reply.path)
                }
            }
        }
        gallery_permission_launcher = component.activityResultRegistry.register(
            "appui_gallery_perm_${System.identityHashCode(this)}",
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            val path = pending_gallery_save ?: return@register
            pending_gallery_save = null
            if (!granted) {
                append_log("保存相册失败: 未授予存储权限")
                return@register
            }
            view_scope.launch {
                runCatching {
                    val image = resolve_gallery_image(path, project_dir)
                    legacy_copy_image_to_gallery(image.file, image.mime)
                }.onFailure { main_handler.post { append_log("保存相册失败: ${it.message}") } }
            }
        }
    }

    private fun show_page(page: runtime_layout_loader.Result) {
        page_stack.addLast(page)
        (page.root.parent as? ViewGroup)?.removeView(page.root)
        page_container.removeAllViews()
        page_container.addView(
            page.root,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        views_by_id.putAll(page.views)
        page.views.forEach { (id, view) -> wire_widget_events(id, view) }
    }

    private fun unregister_page_views(views: Map<String, View>) {
        views.forEach { (id, view) ->
            if (views_by_id[id] === view) views_by_id.remove(id)
        }
    }

    private fun find_view(vid: String): View? =
        views_by_id[vid] ?: if (::overlays.isInitialized) overlays.find_view(vid) else null

    private fun find_drawer(): DrawerLayout? {
        views_by_id.values.filterIsInstance<DrawerLayout>().firstOrNull()?.let { return it }
        if (!::page_container.isInitialized) return null
        return find_drawer_in(page_container)
    }

    private fun find_drawer_in(view: View): DrawerLayout? {
        if (view is DrawerLayout) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                find_drawer_in(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun push_page(layout_name: String): String? {
        val file = File(project_dir, layout_name)
        if (!file.isFile) return "页面布局不存在: $layout_name"
        return try {
            show_page(runtime_layout_loader(activity).load(file, project_dir))
            null
        } catch (e: Exception) {
            describe_layout_error(e)
        }
    }

    private fun pop_page(): Boolean {
        if (page_stack.size <= 1) return false
        val popped = page_stack.removeLast()
        popped.views.forEach { (id, view) ->
            if (views_by_id[id] === view) views_by_id.remove(id)
        }
        val top = page_stack.last()
        (top.root.parent as? ViewGroup)?.removeView(top.root)
        page_container.removeAllViews()
        page_container.addView(
            top.root,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        views_by_id.putAll(top.views)
        return true
    }

    private fun replace_page(layout_name: String): String? {
        val file = File(project_dir, layout_name)
        if (!file.isFile) return "页面布局不存在: $layout_name"
        return try {
            val page = runtime_layout_loader(activity).load(file, project_dir)
            if (page_stack.isNotEmpty()) {
                val removed = page_stack.removeLast()
                removed.views.forEach { (id, view) ->
                    if (views_by_id[id] === view) views_by_id.remove(id)
                }
            }
            show_page(page)
            null
        } catch (e: Exception) {
            describe_layout_error(e)
        }
    }

    private fun wire_widget_events(id: String, view: View) {
        if (view !is AdapterView<*>) {
            view.setOnClickListener { bridge?.send_event(id, "click") }
        }
        view.setOnLongClickListener {
            bridge?.send_event(id, "long_click")
            true
        }

        when (view) {
            is TextView -> view.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    bridge?.send_event(id, "text_change", text = s?.toString() ?: "")
                }
            })
            is CompoundButton -> view.setOnCheckedChangeListener { _, checked ->
                bridge?.send_event(id, "checked_change", checked = checked)
            }
            is SeekBar -> view.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) bridge?.send_event(id, "progress_change", number = progress.toDouble())
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
            is RatingBar -> view.setOnRatingBarChangeListener { _, rating, fromUser ->
                if (fromUser) bridge?.send_event(id, "rating_change", number = rating.toDouble())
            }
            is runtime_video_view -> view.on_event = { event, number ->
                bridge?.send_event(id, event, number = number)
            }
            is DatePicker -> view.init(
                view.year, view.month, view.dayOfMonth
            ) { _, year, month, day ->
                bridge?.send_event(id, "date_change", text = "%04d-%02d-%02d".format(year, month + 1, day))
            }
            is TimePicker -> view.setOnTimeChangedListener { _, hour, minute ->
                bridge?.send_event(id, "time_change", text = "%02d:%02d".format(hour, minute))
            }
            is AbsListView -> view.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
                bridge?.send_event(
                    id,
                    "item_click",
                    text = view.adapter?.getItem(position)?.toString() ?: "",
                    number = position.toDouble()
                )
            }
            is Spinner -> {
                var selection_ready = false
                view.post { selection_ready = true }
                view.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: AdapterView<*>?, selected: View?, position: Int, row_id: Long) {
                        if (selection_ready) {
                            bridge?.send_event(
                                id,
                                "item_click",
                                text = parent?.getItemAtPosition(position)?.toString() ?: "",
                                number = position.toDouble()
                            )
                        }
                    }
                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                }
            }
            is DrawerLayout -> view.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
                override fun onDrawerOpened(drawerView: View) {
                    bridge?.send_event("", "drawer_opened", text = drawer_view_side(drawerView))
                }

                override fun onDrawerClosed(drawerView: View) {
                    bridge?.send_event("", "drawer_closed", text = drawer_view_side(drawerView))
                }
            })
        }
    }

    private fun drawer_view_side(drawer_view: View): String =
        drawer_gravity_side(
            (drawer_view.layoutParams as? DrawerLayout.LayoutParams)?.gravity ?: Gravity.START
        )

    private fun describe_layout_error(e: Exception): String =
        if (e is org.xmlpull.v1.XmlPullParserException) {
            "布局 XML 语法错误：${e.message}"
        } else {
            "布局加载失败：${e.message ?: e.javaClass.simpleName}"
        }

    private fun build_layout_error_page(message: String): View {
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val scroll = ScrollView(activity)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        container.addView(
            TextView(activity).apply {
                text = "布局加载失败"
                textSize = 20f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(
                    com.google.android.material.color.MaterialColors.getColor(
                        this, com.google.android.material.R.attr.colorError
                    )
                )
            }
        )
        container.addView(
            TextView(activity).apply {
                text = message
                textSize = 13f
                setTextColor(
                    com.google.android.material.color.MaterialColors.getColor(
                        this, com.google.android.material.R.attr.colorOnSurface
                    )
                )
                setPadding(0, dp(12), 0, 0)
            }
        )
        container.addView(
            TextView(activity).apply {
                text = "请点击返回回到上一页，修复 layout.xml 后重新运行。"
                textSize = 13f
                setTextColor(
                    com.google.android.material.color.MaterialColors.getColor(
                        this, com.google.android.material.R.attr.colorOnSurfaceVariant
                    )
                )
                setPadding(0, dp(12), 0, 0)
            }
        )
        scroll.setBackgroundColor(
            com.google.android.material.color.MaterialColors.getColor(scroll, com.google.android.material.R.attr.colorSurface)
        )
        scroll.addView(
            container,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        return scroll
    }

    private fun build_content(root: View): View {
        val frame = FrameLayout(activity)
        frame.setBackgroundColor(com.google.android.material.color.MaterialColors.getColor(frame, com.google.android.material.R.attr.colorSurface))
        frame.addView(
            root,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        val density = activity.resources.displayMetrics.density
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E61B1C1F"))
        }
        val header = TextView(activity).apply {
            text = "运行日志    ▾"
            setTextColor(Color.parseColor("#5CCFE6"))
            textSize = 12f
            setPadding((density * 14).toInt(), (density * 9).toInt(), (density * 14).toInt(), (density * 9).toInt())
            setOnClickListener {
                log_expanded = !log_expanded
                log_scroll?.visibility = if (log_expanded) View.VISIBLE else View.GONE
                text = if (log_expanded) "运行日志    ▾" else "运行日志    ▸"
            }
        }
        log_scroll = ScrollView(activity)
        log_view = TextView(activity).apply {
            setTextIsSelectable(true)
            setTextColor(Color.parseColor("#E6E6E6"))
            textSize = 11f
            setPadding((density * 14).toInt(), (density * 8).toInt(), (density * 14).toInt(), (density * 12).toInt())
        }
        (log_scroll as ScrollView).addView(
            log_view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        (log_scroll as ScrollView).setBackgroundColor(Color.parseColor("#F0101013"))
        panel.addView(
            header,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        panel.addView(
            log_scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (density * 136).toInt()
            )
        )
        frame.addView(
            panel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        return frame
    }

    fun append_log(line: String) {
        main_handler.post {
            val view = log_view ?: return@post
            synchronized(log_lines) {
                log_lines.addLast(line)
                while (log_lines.size > max_log_lines) log_lines.removeFirst()
                view.text = log_lines.joinToString("\n")
            }
            log_scroll?.post { log_scroll?.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    override fun on_set_text(vid: String, text: String) {
        val target = find_view(vid) as? TextView
        if (target != null) {
            target.text = text
        } else {
            append_log("警告: set_text 找不到控件 \"$vid\"")
        }
    }

    override fun on_set_image(vid: String, url: String) {
        load_network_image(vid, url)
    }

    private fun load_network_image(vid: String, url: String) {
        val target = find_view(vid) as? ImageView
        if (target == null) {
            append_log("警告: set_image 找不到控件 \"$vid\"")
            return
        }
        view_scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val parsed = URL(url)
                check(parsed.protocol == "http" || parsed.protocol == "https") { "仅支持 http/https 图片" }
                val connection = parsed.openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "GoStudio Runtime")
                val bitmap = connection.inputStream.use(BitmapFactory::decodeStream)
                checkNotNull(bitmap) { "图片解码失败" }
            }
            main_handler.post {
                if (disposed) return@post
                result.onSuccess { bitmap ->
                    target.setImageBitmap(bitmap)
                    target.invalidate()
                    append_log("图片已更新: $vid")
                }.onFailure { error ->
                    append_log("网络图片加载失败: ${error.message}")
                }
            }
        }
    }

    override fun on_get_text(vid: String): String {
        val view = find_view(vid) as? TextView
            ?: run { append_log("警告: get_text 找不到控件 \"$vid\""); return "" }
        return view.text?.toString() ?: ""
    }

    override fun on_set_property(vid: String, name: String, value: JSONObject): String {
        val view = find_view(vid) ?: error("找不到控件 \"$vid\"")
        val raw = value.opt("value")
        when (name) {
            "visibility" -> view.visibility = when (raw?.toString()) {
                "visible" -> View.VISIBLE
                "invisible" -> View.INVISIBLE
                "gone" -> View.GONE
                else -> error("无效 visibility: $raw")
            }
            "enabled" -> view.isEnabled = raw as? Boolean ?: error("enabled 需要 bool")
            "selected" -> view.isSelected = raw as? Boolean ?: error("selected 需要 bool")
            "alpha" -> view.alpha = (raw as? Number)?.toFloat() ?: error("alpha 需要 number")
            "background" -> {
                val color = Color.parseColor(raw?.toString())
                val shape = view.background as? GradientDrawable
                when {
                    shape != null -> shape.setColor(color)
                    view is Chip -> view.setChipBackgroundColor(ColorStateList.valueOf(color))
                    view is FloatingActionButton -> view.backgroundTintList = ColorStateList.valueOf(color)
                    else -> view.setBackgroundColor(color)
                }
            }
            "text" -> when (view) {
                is Toolbar -> view.title = raw?.toString() ?: ""
                is TextView -> view.text = raw?.toString() ?: error("控件不是文本组件")
                else -> error("控件不是文本组件")
            }
            "hint" -> when (view) {
                is TextInputLayout -> view.hint = raw?.toString() ?: ""
                is TextView -> view.hint = raw?.toString() ?: error("控件不是文本组件")
                else -> error("控件不是文本组件")
            }
            "text_size" -> (view as? TextView)?.textSize = (raw as? Number)?.toFloat() ?: error("字号需要 number")
            "checked" -> (view as? CompoundButton)?.isChecked = raw as? Boolean ?: error("控件不是可选组件")
            "progress" -> (view as? ProgressBar)?.progress = (raw as? Number)?.toInt() ?: error("进度需要 number")
            "max" -> (view as? ProgressBar)?.max = (raw as? Number)?.toInt() ?: error("最大值需要 number")
            "rating" -> (view as? RatingBar)?.rating = (raw as? Number)?.toFloat() ?: error("评分需要 number")
            "num_stars" -> (view as? RatingBar)?.numStars = (raw as? Number)?.toInt() ?: error("星星数需要 number")
            "selection" -> when (view) {
                is Spinner -> view.setSelection((raw as? Number)?.toInt() ?: error("下标需要 number"))
                is NumberPicker -> view.value = (raw as? Number)?.toInt() ?: error("数值需要 number")
                else -> error("组件不支持 selection")
            }
            "scale_type" -> (view as? ImageView)?.scaleType = when (raw?.toString()) {
                "center" -> ImageView.ScaleType.CENTER
                "centerCrop" -> ImageView.ScaleType.CENTER_CROP
                "centerInside" -> ImageView.ScaleType.CENTER_INSIDE
                "fitCenter" -> ImageView.ScaleType.FIT_CENTER
                "fitEnd" -> ImageView.ScaleType.FIT_END
                "fitStart" -> ImageView.ScaleType.FIT_START
                "fitXY" -> ImageView.ScaleType.FIT_XY
                else -> error("无效 scaleType: $raw")
            }
            "orientation" -> when (view) {
                is LinearLayout -> view.orientation = if (raw?.toString() == "vertical") LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                is GridLayout -> view.orientation = if (raw?.toString() == "vertical") GridLayout.VERTICAL else GridLayout.HORIZONTAL
                else -> error("组件不支持 orientation")
            }
            "value" -> (view as? NumberPicker)?.value = (raw as? Number)?.toInt() ?: error("数值需要 number")
            "format" -> when (view) {
                is Chronometer -> view.format = raw?.toString()
                is TextClock -> view.format24Hour = raw?.toString()
                else -> error("组件不支持 format")
            }
            "video" -> (view as? runtime_video_view)?.set_video_uri(Uri.parse(raw?.toString()))
            "url" -> (view as? WebView)?.loadUrl(raw?.toString() ?: error("URL 不能为空"))
            "date" -> set_widget_date(view, raw?.toString() ?: error("日期不能为空"))
            "time" -> {
                val parts = (raw?.toString() ?: error("时间不能为空")).split(":")
                val picker = view as? TimePicker ?: error("组件不是时间选择器")
                picker.hour = parts[0].toIntOrNull() ?: error("时间格式错误")
                picker.minute = parts.getOrNull(1)?.toIntOrNull() ?: error("时间格式错误")
            }
            else -> error("不支持的属性: $name")
        }
        return "ok"
    }

    override fun on_get_property(vid: String, name: String): String {
        val view = find_view(vid) ?: error("找不到控件 \"$vid\"")
        return when (name) {
            "text" -> when (view) {
                is Toolbar -> view.title?.toString() ?: ""
                is TextView -> view.text?.toString() ?: error("控件不是文本组件")
                else -> error("控件不是文本组件")
            }
            "hint" -> when (view) {
                is TextInputLayout -> view.hint?.toString() ?: ""
                is TextView -> view.hint?.toString() ?: error("控件不是文本组件")
                else -> error("控件不是文本组件")
            }
            "checked" -> (view as? CompoundButton)?.isChecked?.toString() ?: error("组件不是可选组件")
            "progress" -> (view as? ProgressBar)?.progress?.toString() ?: error("组件不是进度组件")
            "max" -> (view as? ProgressBar)?.max?.toString() ?: error("组件不是进度组件")
            "rating" -> (view as? RatingBar)?.rating?.toString() ?: error("组件不是评分组件")
            "selection" -> when (view) {
                is Spinner -> view.selectedItemPosition.toString()
                is NumberPicker -> view.value.toString()
                else -> error("组件不支持 selection")
            }
            "enabled" -> view.isEnabled.toString()
            "selected" -> view.isSelected.toString()
            "alpha" -> view.alpha.toString()
            "visibility" -> when (view.visibility) {
                View.VISIBLE -> "visible"
                View.INVISIBLE -> "invisible"
                else -> "gone"
            }
            "value" -> (view as? NumberPicker)?.value?.toString() ?: error("组件不是数字选择器")
            "position" -> (view as? runtime_video_view)?.current_position()?.toString() ?: error("组件不是视频")
            "duration" -> (view as? runtime_video_view)?.duration()?.toString() ?: error("组件不是视频")
            "is_playing" -> (view as? runtime_video_view)?.is_playing()?.toString() ?: error("组件不是视频")
            "date" -> get_widget_date(view)
            "time" -> (view as? TimePicker)?.let { "%02d:%02d".format(it.hour, it.minute) } ?: error("组件不是时间选择器")
            else -> error("不支持的属性: $name")
        }
    }

    override fun on_invoke(vid: String, action: String, value: JSONObject): String {
        val view = find_view(vid) ?: error("找不到控件 \"$vid\"")
        when (action) {
            "toggle" -> (view as? CompoundButton)?.toggle() ?: error("组件不支持 toggle")
            "set_padding" -> {
                val values = value.optJSONArray("value") ?: error("padding 参数错误")
                view.setPadding(
                    values.optInt(0), values.optInt(1), values.optInt(2), values.optInt(3)
                )
            }
            "start" -> when (view) {
                is Chronometer -> view.start()
                is runtime_video_view -> view.start()
                is ViewFlipper -> view.startFlipping()
                else -> error("组件不支持 start")
            }
            "stop" -> when (view) {
                is Chronometer -> view.stop()
                is runtime_video_view -> view.stop_playback()
                is ViewFlipper -> view.stopFlipping()
                else -> error("组件不支持 stop")
            }
            "pause" -> (view as? runtime_video_view)?.pause() ?: error("组件不是视频")
            "seek" -> {
                val video = view as? runtime_video_view ?: error("组件不是视频")
                video.seek_to((value.opt("value") as? Number)?.toInt() ?: error("seek 需要 number 毫秒"))
            }
            "show_controls" -> (view as? runtime_video_view)?.show_controls() ?: error("组件不是视频")
            "hide_controls" -> (view as? runtime_video_view)?.hide_controls() ?: error("组件不是视频")
            "set_controls" -> {
                val video = view as? runtime_video_view ?: error("组件不是视频")
                video.set_controls_enabled(value.opt("value") as? Boolean ?: error("set_controls 需要 bool"))
            }
            "reload" -> (view as? WebView)?.reload() ?: error("组件不是 WebView")
            "go_back" -> (view as? WebView)?.takeIf { it.canGoBack() }?.goBack() ?: error("网页不能后退")
            "go_forward" -> (view as? WebView)?.takeIf { it.canGoForward() }?.goForward() ?: error("网页不能前进")
            "show_next" -> (view as? ViewFlipper)?.showNext() ?: error("组件不是 ViewFlipper")
            "show_previous" -> (view as? ViewFlipper)?.showPrevious() ?: error("组件不是 ViewFlipper")
            "set_range" -> {
                val values = value.optJSONArray("value") ?: error("range 参数错误")
                val picker = view as? NumberPicker ?: error("组件不是数字选择器")
                picker.minValue = values.optInt(0)
                picker.maxValue = values.optInt(1)
            }
            "set_items" -> {
                val array = value.optJSONArray("value") ?: error("items 参数错误")
                val items = mutableListOf<String>()
                repeat(array.length()) { index -> items += array.optString(index) }
                when (view) {
                    is Spinner -> view.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, items).apply {
                        setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                    }
                    is AbsListView -> view.adapter = ArrayAdapter(activity, android.R.layout.simple_list_item_1, items)
                    else -> error("组件不支持数据源")
                }
            }
            else -> error("不支持的操作: $action")
        }
        return "ok"
    }

    private fun set_widget_date(view: View, date: String) {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date) ?: error("日期格式错误")
        val calendar = java.util.Calendar.getInstance().apply { time = parsed }
        when (view) {
            is DatePicker -> view.updateDate(
                calendar.get(java.util.Calendar.YEAR),
                calendar.get(java.util.Calendar.MONTH),
                calendar.get(java.util.Calendar.DAY_OF_MONTH)
            )
            is CalendarView -> view.date = parsed.time
            else -> error("组件不是日期组件")
        }
    }

    private fun get_widget_date(view: View): String {
        val time = when (view) {
            is DatePicker -> java.util.Calendar.getInstance().apply {
                set(view.year, view.month, view.dayOfMonth)
            }.time
            is CalendarView -> java.util.Date(view.date)
            else -> error("组件不是日期组件")
        }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(time)
    }

    override fun on_system_call(action: String, msg: JSONObject): String {
        return when (action) {
            "toast" -> {
                Toast.makeText(
                    activity,
                    msg.optString("text"),
                    if (msg.optInt("duration") == 1) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                ).show()
                ""
            }
            "alert" -> {
                show_native_dialog(
                    title = msg.optString("title"),
                    message = msg.optString("text"),
                    buttons = listOf("确定")
                )
                ""
            }
            "dialog" -> {
                val labels = mutableListOf<String>()
                msg.optJSONArray("value")?.let { array ->
                    repeat(array.length()) { index -> array.optString(index).takeIf { it.isNotBlank() }?.let(labels::add) }
                }
                if (labels.isEmpty()) labels += "确定"
                show_native_dialog(
                    title = msg.optString("title"),
                    message = msg.optString("text"),
                    buttons = labels.take(3)
                )
                ""
            }
            "vibrate" -> {
                val duration = msg.optInt("duration", 200).coerceIn(0, 10_000)
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (activity.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    activity.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(duration.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(duration.toLong())
                }
                ""
            }
            "clipboard_set" -> {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("GoStudio", msg.optString("text")))
                ""
            }
            "clipboard_get" -> {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.primaryClip?.getItemAt(0)?.coerceToText(activity)?.toString() ?: ""
            }
            "open_url" -> {
                val uri = Uri.parse(msg.optString("text"))
                check(uri.scheme == "http" || uri.scheme == "https") { "仅支持 http/https 链接" }
                activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
                ""
            }
            "share" -> {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TITLE, msg.optString("title"))
                    putExtra(Intent.EXTRA_TEXT, msg.optString("text"))
                }
                activity.startActivity(Intent.createChooser(intent, msg.optString("title", "分享")))
                ""
            }
            "audio_play" -> {
                play_audio(msg.optString("text"), msg.optBoolean("boolean"))
                ""
            }
            "audio_pause" -> {
                val player = audio_player ?: error("没有正在播放的音频")
                runCatching { player.pause() }.getOrElse { error("音频尚未准备好") }
                ""
            }
            "audio_resume" -> {
                val player = audio_player ?: error("没有正在播放的音频")
                runCatching { player.start() }.getOrElse { error("音频尚未准备好") }
                ""
            }
            "audio_stop" -> {
                stop_audio_player()
                ""
            }
            "float_can" -> if (floating_windows.can_show()) "true" else "false"
            "show_page" -> {
                val page_error = push_page(msg.optString("text"))
                if (page_error != null) {
                    append_log("错误: $page_error")
                    error(page_error)
                } else ""
            }
            "replace_page" -> {
                val page_error = replace_page(msg.optString("text"))
                if (page_error != null) {
                    append_log("错误: $page_error")
                    error(page_error)
                } else ""
            }
            "back_page" -> if (pop_page()) "" else error("已是最后一个页面")
            "float_request_permission" -> floating_windows.request_permission()
            "float_show" -> floating_windows.show(msg.optString("vid"), msg)
            "float_set_text" -> floating_windows.set_text(msg.optString("vid"), msg.optString("text"))
            "float_move" -> floating_windows.move(msg.optString("vid"), msg.optInt("x"), msg.optInt("y"))
            "float_close" -> floating_windows.close(msg.optString("vid"), msg.optBoolean("boolean"))
            "theme_set" -> {
                val raw = msg.optString("color")
                val color = theme_runtime.parse_color(raw) ?: error("无效颜色: $raw")
                theme_runtime.set_seed(color)
                theme_runtime.apply_activity_state(activity, content_root)
                ""
            }
            "theme_get" -> JSONObject()
                .put("color", theme_runtime.seed_hex() ?: theme_runtime.default_primary_hex)
                .toString()
            "dark_mode_set" -> {
                val mode = msg.optString("mode")
                val night = when (mode) {
                    "light" -> AppCompatDelegate.MODE_NIGHT_NO
                    "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                    "system" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                    else -> error("无效深浅模式: $mode")
                }
                theme_runtime.dark_mode = mode
                runCatching { activity.delegate.setLocalNightMode(night) }
                theme_runtime.apply_activity_state(activity, content_root)
                ""
            }
            "dark_mode_get" -> JSONObject().put("mode", theme_runtime.dark_mode).toString()
            "set_title" -> {
                val title = msg.optString("title")
                apply_runtime_title(
                    title = title,
                    set_activity_title = { activity.setTitle(it) },
                    set_task_label = { label ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            activity.setTaskDescription(android.app.ActivityManager.TaskDescription.Builder().setLabel(label).build())
                        } else {
                            @Suppress("DEPRECATION")
                            activity.setTaskDescription(android.app.ActivityManager.TaskDescription(label))
                        }
                    }
                )
                ""
            }
            "status_bar_color" -> {
                val raw = msg.optString("color")
                if (raw == "transparent") {
                    theme_runtime.status_bar_transparent = true
                    theme_runtime.status_bar_color = null
                    WindowCompat.setDecorFitsSystemWindows(activity.window, false)
                    activity.window.statusBarColor = Color.TRANSPARENT
                } else {
                    val color = theme_runtime.parse_color(raw) ?: error("无效颜色: $raw")
                    theme_runtime.status_bar_transparent = false
                    theme_runtime.status_bar_color = color
                    WindowCompat.setDecorFitsSystemWindows(activity.window, true)
                    activity.window.statusBarColor = color
                }
                ""
            }
            "nav_bar_color" -> {
                val raw = msg.optString("color")
                if (raw == "transparent") {
                    theme_runtime.nav_bar_transparent = true
                    theme_runtime.nav_bar_color = null
                    activity.window.navigationBarColor = Color.TRANSPARENT
                } else {
                    val color = theme_runtime.parse_color(raw) ?: error("无效颜色: $raw")
                    theme_runtime.nav_bar_transparent = false
                    theme_runtime.nav_bar_color = color
                    activity.window.navigationBarColor = color
                }
                ""
            }
            "fullscreen" -> {
                val enabled = msg.optBoolean("enabled")
                theme_runtime.fullscreen = enabled
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                if (enabled) {
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
                ""
            }
            "keep_screen_on" -> {
                val enabled = msg.optBoolean("enabled")
                theme_runtime.keep_screen_on = enabled
                if (enabled) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                ""
            }
            "orientation" -> {
                val mode = msg.optString("mode")
                theme_runtime.orientation_mode = mode
                activity.requestedOrientation = when (mode) {
                    "portrait" -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                    "landscape" -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
                    "auto" -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    else -> error("无效方向: $mode")
                }
                ""
            }
            "hide_keyboard" -> {
                val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                activity.window.currentFocus?.let { focus -> imm.hideSoftInputFromWindow(focus.windowToken, 0) }
                ""
            }
            "bottom_sheet_show" -> {
                val overlay_error = try {
                    overlays.show_bottom_sheet(msg.optString("layout"))
                } catch (e: Exception) {
                    describe_layout_error(e)
                }
                if (overlay_error != null) {
                    append_log("错误: $overlay_error")
                    error(overlay_error)
                } else ""
            }
            "bottom_sheet_dismiss" -> {
                overlays.dismiss_bottom_sheet()
                ""
            }
            "dialog_show" -> {
                val overlay_error = try {
                    overlays.show_dialog(msg.optString("layout"))
                } catch (e: Exception) {
                    describe_layout_error(e)
                }
                if (overlay_error != null) {
                    append_log("错误: $overlay_error")
                    error(overlay_error)
                } else ""
            }
            "dialog_dismiss" -> {
                overlays.dismiss_dialog()
                ""
            }
            "drawer_open" -> {
                val drawer = find_drawer() ?: error("当前页面没有侧滑抽屉")
                val gravity = drawer_action_gravity(msg)
                drawer.openDrawer(gravity)
                ""
            }
            "drawer_close" -> {
                val drawer = find_drawer() ?: error("当前页面没有侧滑抽屉")
                val gravity = drawer_action_gravity(msg)
                drawer.closeDrawer(gravity)
                ""
            }
            "drawer_state" -> {
                val drawer = find_drawer() ?: error("当前页面没有侧滑抽屉")
                val gravity = drawer_action_gravity(msg)
                JSONObject().put("open", drawer.isDrawerOpen(gravity)).toString()
            }
            "files_dir" -> JSONObject().put("path", project_dir.absolutePath).toString()
            "cache_dir" -> {
                val cache = File(project_dir, ".cache").apply { mkdirs() }
                JSONObject().put("path", cache.absolutePath).toString()
            }
            "pick_file" -> {
                file_picker?.launch(msg.optString("mime").ifBlank { "*/*" })
                    ?: error("文件选择器不可用")
                ""
            }
            "save_to_gallery" -> {
                val path = msg.optString("path")
                val image = resolve_gallery_image(path, project_dir)
                start_gallery_save(path, image)
                ""
            }
            "back_pressed_subscribe" -> {
                theme_runtime.back_pressed_subscribed = true
                ""
            }
            "device_info" -> {
                JSONObject()
                    .put("manufacturer", Build.MANUFACTURER)
                    .put("model", Build.MODEL)
                    .put("android", Build.VERSION.RELEASE ?: "")
                    .put("sdk", Build.VERSION.SDK_INT)
                    .put("package_name", activity.packageName)
                    .put("version_name", activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "")
                    .put("width", activity.resources.displayMetrics.widthPixels)
                    .put("height", activity.resources.displayMetrics.heightPixels)
                    .put("density", activity.resources.displayMetrics.density.toDouble())
                    .toString()
            }
            else -> error("不支持的系统 API: $action")
        }
    }

    private fun show_native_dialog(title: String, message: String, buttons: List<String>) {
        val builder = AlertDialog.Builder(activity)
            .setTitle(title.ifBlank { "提示" })
            .setMessage(message)
            .setOnDismissListener { }
        when (buttons.size) {
            1 -> builder.setPositiveButton(buttons[0]) { dialog, _ ->
                dialog.dismiss()
                bridge?.send_event("", "dialog", text = buttons[0])
            }
            else -> {
                builder.setPositiveButton(buttons[0]) { dialog, _ ->
                    dialog.dismiss()
                    bridge?.send_event("", "dialog", text = buttons[0])
                }
                builder.setNegativeButton(buttons[1]) { dialog, _ ->
                    dialog.dismiss()
                    bridge?.send_event("", "dialog", text = buttons[1])
                }
                if (buttons.size > 2) {
                    builder.setNeutralButton(buttons[2]) { dialog, _ ->
                        dialog.dismiss()
                        bridge?.send_event("", "dialog", text = buttons[2])
                    }
                }
            }
        }
        theme_runtime.tint_dialog(builder.show())
    }

    override fun on_quit() {
        ui_scope.close(null)
    }

    private fun drawer_action_gravity(msg: JSONObject): Int =
        parse_drawer_gravity(msg.optString("gravity"))
            ?: error("无效 gravity: ${msg.optString("gravity")}")

    private fun copy_picked_file(uri: Uri): String {
        val dir = File(project_dir, "picked").apply { mkdirs() }
        val existing = dir.list()?.toSet() ?: emptySet()
        val target = File(dir, unique_file_name(existing, sanitize_file_name(query_picked_name(uri))))
        activity.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("无法读取所选文件")
        return target.absolutePath
    }

    private fun query_picked_name(uri: Uri): String? = runCatching {
        activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) cursor.getString(index) else null
        }
    }.getOrNull()

    private fun start_gallery_save(path: String, image: gallery_image_file) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            view_scope.launch {
                runCatching { insert_image_to_gallery(image.file, image.mime) }
                    .onFailure { main_handler.post { append_log("保存相册失败: ${it.message}") } }
            }
        } else if (activity.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            == PackageManager.PERMISSION_GRANTED
        ) {
            view_scope.launch {
                runCatching { legacy_copy_image_to_gallery(image.file, image.mime) }
                    .onFailure { main_handler.post { append_log("保存相册失败: ${it.message}") } }
            }
        } else {
            pending_gallery_save = path
            gallery_permission_launcher?.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                ?: append_log("保存相册失败: 权限申请不可用")
        }
    }

    private fun insert_image_to_gallery(file: File, mime: String) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/GoStudio")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = activity.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("相册写入失败")
        try {
            activity.contentResolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
            } ?: error("相册写入失败")
        } catch (e: Exception) {
            runCatching { activity.contentResolver.delete(uri, null, null) }
            throw e
        }
        activity.contentResolver.update(
            uri,
            ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
            null, null
        )
    }

    private fun legacy_copy_image_to_gallery(file: File, mime: String) {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            "GoStudio"
        )
        if (!dir.exists() && !dir.mkdirs()) error("无法创建图片目录")
        val target = File(dir, file.name)
        file.copyTo(target, overwrite = true)
        MediaScannerConnection.scanFile(activity, arrayOf(target.absolutePath), arrayOf(mime), null)
    }

    private fun stop_audio_player() {
        audio_player?.let { player ->
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        audio_player = null
    }

    private fun play_audio(source: String, loop: Boolean) {
        stop_audio_player()
        val player = MediaPlayer()
        try {
            if (source.startsWith("http://") || source.startsWith("https://")) {
                player.setDataSource(source)
            } else {
                val raw_file = File(source.removePrefix("./"))
                val audio_file = if (raw_file.isAbsolute) raw_file else File(project_dir, raw_file.path)
                check(audio_file.isFile) { "音频文件不存在: ${audio_file.absolutePath}" }
                player.setDataSource(audio_file.absolutePath)
            }
            player.isLooping = loop
            player.setOnErrorListener { failed, _, _ ->
                append_log("音频播放出错，已停止")
                runCatching { failed.release() }
                if (audio_player === failed) audio_player = null
                true
            }
            player.setOnPreparedListener { it.start() }
            player.prepareAsync()
            audio_player = player
        } catch (e: Exception) {
            runCatching { player.release() }
            throw e
        }
    }

    companion object {
        private const val max_log_lines = 200

        fun shell_quote(value: String): String {
            if (value.isEmpty()) return "''"
            return "'" + value.replace("'", "'\\''") + "'"
        }
    }
}

data class file_picked_reply(val path: String, val warn_copy_failed: Boolean)

fun file_picked_reply_of(picked: Boolean, copied_path: String?): file_picked_reply = when {
    !picked -> file_picked_reply(path = "", warn_copy_failed = false)
    copied_path == null -> file_picked_reply(path = "", warn_copy_failed = true)
    else -> file_picked_reply(path = copied_path, warn_copy_failed = false)
}

fun apply_runtime_title(
    title: String,
    set_activity_title: (String) -> Unit,
    set_task_label: (String) -> Unit
) {
    set_activity_title(title)
    if (title.isNotBlank()) set_task_label(title)
}

data class gallery_image_file(val file: File, val mime: String)

fun resolve_gallery_image(path: String, project_dir: File): gallery_image_file {
    val raw = File(path.removePrefix("./"))
    val file = if (raw.isAbsolute) raw else File(project_dir, raw.path)
    check(file.isFile) { "文件不存在: $path" }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    check(bounds.outWidth > 0 && bounds.outHeight > 0) { "不是有效的图片文件: $path" }
    return gallery_image_file(file = file, mime = bounds.outMimeType ?: "image/jpeg")
}
