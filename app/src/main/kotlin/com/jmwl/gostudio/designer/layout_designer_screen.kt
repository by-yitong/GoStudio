package com.jmwl.gostudio.designer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import android.view.HapticFeedbackConstants
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jmwl.gostudio.ui.theme.app_theme_provider
import com.jmwl.gostudio.ui.toast.app_toast
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 预览上方留的窄边：布局不紧贴文件标签栏，选中整个布局时虚线框也画得出来。 */
internal val PREVIEW_TOP_INSET = 4.dp

/** 预览右边留的一点外边距：贴满宽度的组件，选中框的右边不被屏幕边切掉。 */
internal val PREVIEW_END_INSET = 3.dp

/** 右侧属性抽屉最宽这么多：屏幕更宽时给预览留一条。 */
private val DRAWER_MAX_WIDTH = 340.dp

/** 左侧组件树抽屉最宽这么多，并且始终给右边的预览留出这么宽一条。 */
private val TREE_DRAWER_MAX_WIDTH = 320.dp
private val TREE_DRAWER_PEEK = 96.dp

/** 操作栏最左边的组件树入口连左边距一共占这么宽（和 [designer_icon_button] 带小字的宽度一致）。 */
private val TREE_BUTTON_WIDTH = 48.dp

/**
 * 布局设计器页面。
 *
 * ```
 * 顶栏：返回 · 可视化编辑 · 运行/停止 · 撤销重做 · 层级 · 保存
 * 文件标签栏：layout.xml · note.xml …（点一下切换，没保存的带圆点）
 * ┌ 组件栏 ┬ 预览（原生布局等比缩小）                            ┐
 * │        │   ↑ 属性面板：从右边滑出来的抽屉，盖住预览那一列，   │
 * │        │     高度占满整屏；开关它时预览自己一动不动。         │
 * │        │     抽屉开着时点别处 = 收起（点不到下面的页面）      │
 * │ ← 组件树：从左边滑出来的抽屉，盖住组件栏和预览的大半          │
 * ├        ┴────────────────────────────────────────────────────┤
 * │          操作栏：属性 · 复制/粘贴 · 删除 · 上移 · 下移        │
 * └──────────────────────────────────────────────────────────────┘
 * ```
 *
 * 每个文件各有一份编辑状态（[designer_document]），修改都发布一棵新的树，预览、操作栏、属性面板都从这棵树读；
 * 撤销历史里存的是树和当时的选中节点。
 *
 * @param on_save 把这些文件写到磁盘上（保存之后留在设计器里，不返回编辑器）。返回 false 表示写失败
 * @param on_open_event 保存全部文件、回到编辑器并跳到这个组件的事件代码
 * @param on_exit 离开设计器
 * @param on_run 构建并运行这个项目（运行界面盖在设计器上面，退出运行回到这里）
 * @param build 构建过程的状态，页面照着它画进度和日志
 * @param first_use_prompt 第一次进来时问一句「添加组件后要不要自动开属性」。桌面预览关掉它
 * @param list_layout_files 列出项目里能可视化编辑的 xml 文件；桌面预览可以换成固定的一组
 * @param load_tree 读入并解析一个布局文件；桌面预览可以换成现成的树
 * @param preview_override 只给桌面预览用：换掉原生预览那块。正式运行时为 null。
 * @param initial_selected_uid initial_panel_open initial_has_unsaved_changes initial_build_log_open
 * 同样只给桌面预览用：让预览图里一上来就有选中的组件、打开的面板、没保存的标记、展开的构建日志。
 */
@Composable
internal fun designer_screen(
    initial_file: File,
    initial_tree: d_node?,
    project_dir: File,
    on_save: (List<designer_file_save>) -> Boolean,
    on_open_event: (designer_file_save, component_id: String, event_type: String, component_tag: String) -> Unit,
    on_exit: () -> Unit,
    on_run: () -> Unit = {},
    on_stop_build: () -> Unit = {},
    build: designer_build_state? = null,
    list_layout_files: () -> List<File> = { layout_xml_files_in(project_dir) },
    load_tree: (File) -> d_node? = { file -> parse_xml(if (file.isFile) file.readText() else "") },
    preview_override: (@Composable (selected: d_node?, drop: drop_plan?) -> Unit)? = null,
    first_use_prompt: Boolean = true,
    initial_selected_uid: Int? = null,
    initial_panel_open: Boolean = false,
    initial_has_unsaved_changes: Boolean = false,
    initial_build_log_open: Boolean = false
) {
    val context = LocalContext.current
    val colors = app_theme_provider.colors
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val focus_manager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val settings = remember { designer_settings(context) }

    val documents = remember {
        mutableStateMapOf<String, designer_document>().apply {
            put(initial_file.absolutePath, designer_document(initial_file, initial_tree).also { created ->
                created.selected_uid = initial_selected_uid?.takeIf { uid -> find_by_uid(initial_tree, uid) != null }
                created.panel_open = initial_panel_open
                created.has_unsaved_changes = initial_has_unsaved_changes
            })
        }
    }
    var current_path by remember { mutableStateOf(initial_file.absolutePath) }
    var files by remember { mutableStateOf(with_file(list_layout_files(), initial_file)) }
    var auto_open_panel by remember { mutableStateOf(settings.open_properties_after_add) }
    var clipboard by remember { mutableStateOf<d_node?>(null) }
    var show_exit_confirm by remember { mutableStateOf(false) }
    var confirm_delete_root by remember { mutableStateOf(false) }
    var show_tree_drawer by remember { mutableStateOf(false) }
    var show_reorder_sheet by remember { mutableStateOf(false) }
    var show_build_log by remember { mutableStateOf(initial_build_log_open) }
    // 第一次用：问一句添加组件后要不要自动开属性面板，顺便告诉用户以后在哪儿改
    var show_add_prompt by remember { mutableStateOf(first_use_prompt && !settings.add_prompt_seen) }
    var palette_tab by remember { mutableIntStateOf(0) }
    /** 组件栏搜索框里的字。空串 = 没在搜，照页签列清单。 */
    var palette_query by remember { mutableStateOf("") }
    /** 长按、吸附时的触感从页面上发（不跟系统的「触摸时振动」开关走，见 designer_haptic）。 */
    val page_view = LocalView.current
    var drag by remember { mutableStateOf<drag_session?>(null) }
    /** 刚被长按选中的节点（接下来手指一动就开始拖它）。 */
    var picked_uid by remember { mutableStateOf<Int?>(null) }
    /** 刚被长按拿起的那个节点有多大、手指捏在它哪儿（虚拟屏幕像素）。拖动时它跟着手指走。 */
    var picked_item by remember { mutableStateOf<carried_item?>(null) }
    val bridge = remember { preview_bridge() }

    val doc = checkNotNull(documents[current_path]) { "正在编辑的文件没有对应的文档：$current_path" }

    val tree = doc.tree
    val selected = remember(tree, doc.selected_uid) { find_by_uid(tree, doc.selected_uid) }
    val snapshot = remember(tree, doc.publish_count) { tree?.let { preview_snapshot_of(it) } }
    LaunchedEffect(selected) { selected?.let { doc.panel_node = it } }

    val labels = remember(files, project_dir) {
        files.associate { it.absolutePath to layout_file_label(it, project_dir, files) }
    }
    val dirty_documents = documents.values.filter { it.has_unsaved_changes }
    val panel_visible = doc.panel_open && doc.panel_node != null

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.editor_bg)
    ) {
        // 两个侧边抽屉都占满整个屏幕的高度（顶栏、操作栏都盖住，状态栏和导航栏的位置在抽屉里面让出来）：
        // 属性抽屉盖住预览那一列；组件树从左边滑进来，盖住组件栏和预览的大半，给预览留一条。
        val ime_bottom = WindowInsets.ime.getBottom(density)
        val drawer_width = minOf(maxWidth - DESIGNER_PALETTE_WIDTH, DRAWER_MAX_WIDTH)
        val tree_drawer_width = minOf(maxWidth - TREE_DRAWER_PEEK, TREE_DRAWER_MAX_WIDTH)

        // 回到这个页面时重新列一遍文件：运行界面、别的工具里可能新建了布局
        val lifecycle_owner = LocalLifecycleOwner.current
        DisposableEffect(lifecycle_owner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
                scope.launch {
                    val listed = withContext(Dispatchers.IO) {
                        runCatching { with_file(list_layout_files(), initial_file) }.getOrNull()
                    }
                    if (listed != null) files = listed
                }
            }
            lifecycle_owner.lifecycle.addObserver(observer)
            onDispose { lifecycle_owner.lifecycle.removeObserver(observer) }
        }

        // 构建结束：失败就把日志展开让人看到报错，成功就把日志收起（运行界面马上盖过来）
        LaunchedEffect(build?.running) {
            val state = build ?: return@LaunchedEffect
            if (!state.running) {
                show_build_log = state.failure_unseen
                state.failure_unseen = false
            }
        }

        /* ---------- 修改 ---------- */

        /** 所有修改的最后一步：发布一棵新树让界面重组，记一步历史，标记为未保存。 */
        fun commit(select_uid: Int?, merge_key: String? = null) {
            doc.tree = doc.tree?.deep_copy()
            doc.selected_uid = select_uid?.takeIf { uid -> find_by_uid(doc.tree, uid) != null }
            doc.publish_count++
            doc.has_unsaved_changes = true
            doc.history.record(doc.tree, doc.selected_uid, merge_key)
        }

        /** 收起属性面板，顺手收起键盘（面板里的输入框没了，键盘不该还留着）。 */
        fun dismiss_panel() {
            doc.panel_open = false
            focus_manager.clearFocus()
            keyboard?.hide()
        }

        /**
         * 添加组件并选中它。[container] 为空时加到根的末尾（布局为空时它成为根）。
         * [placement] 是按落点算出来的位置属性。拖进帧 / 相对布局时 [positioned] 为 true：整个位置（对齐加边距）照落点重写，
         * 新组件默认带的上边距、别的边距都不留下；别的情形只是把属性加上。
         * 要不要接着打开属性面板由「设置 → 插件」里的开关决定。
         */
        fun add_component(
            tag: String,
            container: d_node?,
            index: Int = Int.MAX_VALUE,
            placement: Map<String, String> = emptyMap(),
            positioned: Boolean = false
        ) {
            val node = new_node(tag, doc.tree)
            if (positioned) apply_free_position(node, placement) else node.attrs.putAll(placement)
            doc.tree = insert_node(doc.tree, node, container, index)
            commit(select_uid = node.uid, merge_key = "add:${node.uid}")
            if (auto_open_panel) doc.panel_open = true
        }

        fun delete_component(uid: Int) {
            val node = find_by_uid(doc.tree, uid) ?: return
            val parent = node.parent
            if (parent == null) doc.tree = null else parent.children.remove(node)
            // 删掉之后选中它所在的布局：接着往里拖下一个组件，落点就是这里
            commit(select_uid = parent?.uid, merge_key = "delete:$uid")
            if (parent == null) dismiss_panel()
        }

        fun move_component(uid: Int, direction: Int) {
            val node = find_by_uid(doc.tree, uid) ?: return
            val parent = node.parent ?: return
            val index = parent.children.indexOf(node)
            val target = index + direction
            if (target !in parent.children.indices) return
            parent.children.removeAt(index)
            parent.children.add(target, node)
            commit(select_uid = uid)
        }

        fun reorder_children(parent_uid: Int, ordered_uids: List<Int>) {
            val parent = find_by_uid(doc.tree, parent_uid) ?: return
            val ordered = ordered_uids.mapNotNull { find_by_uid(doc.tree, it) }
            if (ordered.size != parent.children.size) return
            parent.children.clear()
            parent.children.addAll(ordered)
            ordered.forEach { it.parent = parent }
            commit(select_uid = selected?.uid)
        }

        fun paste_into(container_uid: Int) {
            val source = clipboard ?: return
            val current = doc.tree ?: return
            val container = find_by_uid(current, container_uid)?.takeIf { it.is_container } ?: return
            val copy = source.deep_copy(fresh_uids = true)
            container.children.add(copy)
            copy.parent = container
            reassign_ids(copy, current)
            commit(select_uid = copy.uid)
        }

        fun set_attr(uid: Int, attr: String, value: String) {
            val node = find_by_uid(doc.tree, uid) ?: return
            if (value.isBlank()) node.attrs.remove(attr) else node.attrs[attr] = value
            commit(select_uid = uid, merge_key = "attr:$uid:$attr")
        }

        fun undo() {
            doc.history.undo()?.let { restored ->
                doc.tree = restored.tree
                doc.selected_uid = restored.selected_uid
                doc.publish_count++
                doc.has_unsaved_changes = true
            }
        }

        fun redo() {
            doc.history.redo()?.let { restored ->
                doc.tree = restored.tree
                doc.selected_uid = restored.selected_uid
                doc.publish_count++
                doc.has_unsaved_changes = true
            }
        }

        /* ---------- 保存 / 运行 / 退出 ---------- */

        fun save_document(target: designer_document, announce: Boolean): Boolean {
            val xml = target.tree?.let(::serialize) ?: ""
            if (!on_save(listOf(designer_file_save(target.file, xml)))) {
                app_toast.show(context, "${target.file.name} 保存失败", app_toast.LENGTH_LONG)
                return false
            }
            target.has_unsaved_changes = false
            if (announce) app_toast.show(context, "已保存 ${target.file.name}", app_toast.LENGTH_SHORT)
            return true
        }

        /** 保存键：只存当前这个文件，存完留在设计器里接着改。 */
        fun save_current() {
            if (!doc.has_unsaved_changes) {
                app_toast.show(context, "没有未保存的修改", app_toast.LENGTH_SHORT)
                return
            }
            save_document(doc, announce = true)
        }

        /** 把所有改过的文件都写盘（运行、跳到事件代码之前）。返回 false 表示有文件没写成功。 */
        fun save_all(): Boolean {
            var success = true
            documents.values.filter { it.has_unsaved_changes }.forEach {
                if (!save_document(it, announce = false)) success = false
            }
            return success
        }

        fun run_project() {
            if (build?.running == true) return
            // 运行的是磁盘上的文件：先把所有改过的布局存了
            if (!save_all()) {
                app_toast.show(context, "有布局没保存成功，先处理再运行", app_toast.LENGTH_LONG)
                return
            }
            on_run()
        }

        /** 头一回进设计器的那个问题答完了：记下选择，以后不再问。 */
        fun answer_add_prompt(auto_open: Boolean) {
            show_add_prompt = false
            settings.add_prompt_seen = true
            settings.open_properties_after_add = auto_open
            auto_open_panel = auto_open
        }

        fun request_exit() {
            when {
                panel_visible -> dismiss_panel()
                dirty_documents.isNotEmpty() -> show_exit_confirm = true
                else -> on_exit()
            }
        }

        /** 点了属性面板里的事件：保存全部文件，回到编辑器跳到对应的处理代码。 */
        fun open_event(node: d_node, component_id: String, event_type: String) {
            if (!save_all()) {
                app_toast.show(context, "有布局没保存成功，先处理再跳转", app_toast.LENGTH_LONG)
                return
            }
            val xml = doc.tree?.let(::serialize) ?: ""
            on_open_event(designer_file_save(doc.file, xml), component_id, event_type, node.tag)
        }

        /* ---------- 从组件栏拖新组件 / 在预览里拖已有组件 ---------- */

        /** 手指在这个位置（页面坐标）压着预览里的什么：不在预览区里就是没有。 */
        fun drop_hit_at(position: Offset, ignored: Set<Int>): preview_hit? {
            // 属性抽屉开着时它盖在预览上面，预览里这时候没有能放的地方
            if (panel_visible) return null
            return bridge.hit_test?.invoke(position, ignored)
        }

        fun update_drag(position: Offset) {
            val current = drag ?: return
            current.position = position
            val hit = drop_hit_at(position, current.ignored)
            // 手指不在能放的地方：没有落点，松手不会有任何事发生
            current.plan = if (hit == null) null else drop_plan_for(doc.tree, hit, current.moving_uid, current.carried)
            // 帧 / 相对布局里组件落位的框（页面坐标）：浮牌要让开它
            current.outline = current.plan?.frame?.let { rect -> bridge.to_page_rect?.invoke(rect) }
            // 刚吸到中线或者边缘上：轻震一下。离开再吸回来会再震，一直吸着不动不重复震
            val snapped_now = current.plan?.let { plan ->
                plan.hint == drop_hint.POSITION && (plan.row_snapped || plan.column_snapped)
            } == true
            if (snapped_now && !current.snapped) page_view.designer_haptic(HapticFeedbackConstants.CLOCK_TICK)
            current.snapped = snapped_now
            if (hit != null) current.entered_preview = true
        }

        fun end_drag(cancelled: Boolean) {
            val current = drag ?: return
            drag = null
            picked_uid = null
            picked_item = null
            if (cancelled) return
            val moving_uid = current.moving_uid
            val tag = current.tag
            val plan = current.plan
            when {
                // 从组件栏拖出来、进过预览却又放到放不了的地方：提醒一下；拖已有组件放回原处不用说话
                plan == null && moving_uid == null && panel_visible ->
                    app_toast.show(context, "属性面板开着，先收起它再往预览里拖", app_toast.LENGTH_SHORT)
                plan == null && moving_uid == null && current.entered_preview ->
                    app_toast.show(context, "这里放不了，拖到预览里的布局上再松手", app_toast.LENGTH_SHORT)
                moving_uid != null -> {
                    val root = doc.tree ?: return
                    val target = plan ?: return
                    if (relocate_node(root, moving_uid, target)) {
                        commit(select_uid = moving_uid, merge_key = "move:$moving_uid")
                    }
                }
                tag != null && plan != null -> add_component(
                    tag,
                    find_by_uid(doc.tree, plan.container_uid),
                    plan.index,
                    plan.placement,
                    positioned = plan.hint == drop_hint.POSITION
                )
            }
        }

        fun start_palette_drag(tag: String, position: Offset) {
            picked_uid = null
            picked_item = null
            drag = drag_session(tag_cn(tag), tag = tag).also { created ->
                created.position = position
                // 先量好它多大：拖动时画的框、松手后的位置都按这个大小算
                created.carried = bridge.measure_new?.invoke(tag)
            }
        }

        /** 长按之后手指动了：开始拖刚才长按选中的那个组件。 */
        fun drag_in_preview(position: Offset) {
            if (drag == null) {
                val node = picked_uid?.let { find_by_uid(doc.tree, it) } ?: return
                drag = drag_session(
                    selection_label_text(node), moving_uid = node.uid, ignored = subtree_uids(node)
                ).also { created ->
                    created.entered_preview = true
                    created.position = position
                    created.carried = picked_item
                }
            }
            update_drag(position)
        }

        /* ---------- 预览里的点按、长按 ---------- */

        fun tap_preview(hit: preview_hit?) {
            val uid = hit?.uid
            // 点预览就是去摆组件了：组件栏搜索框的焦点和键盘收掉，下半屏让出来
            focus_manager.clearFocus()
            keyboard?.hide()
            if (uid != null && uid == doc.selected_uid) {
                // 再点一下已经选中的组件：打开它的属性
                doc.panel_open = true
                return
            }
            doc.selected_uid = uid
            // 点空白处 = 取消选中，面板跟着收起；点组件只选中，不自动弹面板（再点一下，或者用下面的属性键）
            if (uid == null) dismiss_panel()
        }

        fun pick_up(hit: preview_hit) {
            // 长按先选中它：拖起来的时候选中框和浮牌指的就是它
            picked_uid = hit.uid
            hit.uid?.let { doc.selected_uid = it }
            val uid = hit.uid ?: return
            val geometry = hit.geometry ?: return
            val metrics = geometry.metrics ?: return
            // 记下它现在多大、手指捏在它的哪个点上：帧 / 相对布局里拖动时它跟着手指走，捏住的那个点一直在手指底下
            val attrs = find_by_uid(doc.tree, uid)?.attrs
            picked_item = metrics.node_rect(uid)?.let { rect ->
                carried_item(
                    width = rect.right - rect.left,
                    height = rect.bottom - rect.top,
                    fill_width = attrs?.get("layout_width") == "match_parent",
                    fill_height = attrs?.get("layout_height") == "match_parent",
                    grab_x = geometry.x - rect.left,
                    grab_y = geometry.y - rect.top
                )
            }
        }

        fun long_press_preview(hit: preview_hit) {
            // 长按没拖就松手 = 选中它所在的布局：布局被子控件盖住时，这是直接点到布局的办法
            picked_uid = null
            val node = find_by_uid(doc.tree, hit.uid ?: return) ?: return
            doc.selected_uid = (node.parent ?: node).uid
        }

        /* ---------- 切换文件 ---------- */

        fun switch_to(path: String) {
            focus_manager.clearFocus()
            keyboard?.hide()
            drag = null
            picked_uid = null
            picked_item = null
            current_path = path
        }

        fun open_file(file: File) {
            val path = file.absolutePath
            if (path == current_path) return
            if (documents.containsKey(path)) {
                switch_to(path)
                return
            }
            scope.launch {
                val parsed = withContext(Dispatchers.IO) { runCatching { load_tree(file) } }
                parsed.fold(
                    onSuccess = { parsed_tree ->
                        documents[path] = designer_document(file, parsed_tree)
                        switch_to(path)
                    },
                    onFailure = { app_toast.show(context, "${file.name} 打不开：${it.message}", app_toast.LENGTH_LONG) }
                )
            }
        }

        /* ---------- 返回键 ---------- */

        BackHandler(enabled = show_add_prompt) { answer_add_prompt(auto_open = false) }
        BackHandler(enabled = show_tree_drawer && !show_add_prompt) { show_tree_drawer = false }
        BackHandler(enabled = show_build_log && !show_exit_confirm && !confirm_delete_root) { show_build_log = false }
        BackHandler(enabled = panel_visible && !show_exit_confirm && !confirm_delete_root) { dismiss_panel() }
        BackHandler(enabled = !panel_visible && dirty_documents.isNotEmpty() && !show_exit_confirm && !confirm_delete_root) {
            show_exit_confirm = true
        }

        if (show_add_prompt) {
            AlertDialog(
                onDismissRequest = { answer_add_prompt(auto_open = false) },
                title = { Text("添加组件之后", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        text = "每添加一个组件，要不要自动打开它的属性面板？\n\n" +
                            "默认不打开：选中组件后再点一下，或者点下面的「属性」就能改。\n\n" +
                            "以后可以在「设置 → 插件」里修改。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { answer_add_prompt(auto_open = false) }) {
                        Text("不自动打开", color = colors.editor_icon)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { answer_add_prompt(auto_open = true) }) {
                        Text("自动打开", color = colors.editor_hint)
                    }
                },
                containerColor = colors.editor_bg,
                titleContentColor = colors.editor_text,
                textContentColor = colors.editor_hint
            )
        }

        if (show_exit_confirm) {
            AlertDialog(
                onDismissRequest = { show_exit_confirm = false },
                title = { Text("保存修改", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        text = when (dirty_documents.size) {
                            0 -> "布局还没保存，保存后再退出吗？"
                            1 -> "「${dirty_documents[0].file.name}」还有没保存的修改，保存后再退出吗？"
                            else -> "有 ${dirty_documents.size} 个布局文件还没保存，保存后再退出吗？"
                        },
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        show_exit_confirm = false
                        if (save_all()) on_exit()
                    }) { Text("保存", color = colors.editor_icon) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        show_exit_confirm = false
                        on_exit()
                    }) { Text("不保存", color = colors.danger) }
                },
                containerColor = colors.editor_bg,
                titleContentColor = colors.editor_text,
                textContentColor = colors.editor_hint
            )
        }

        if (confirm_delete_root) {
            AlertDialog(
                onDismissRequest = { confirm_delete_root = false },
                title = { Text("删除根布局", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                text = { Text("根布局和里面的全部组件都会被删掉，整个布局清空。可以撤销。", fontSize = 13.sp) },
                confirmButton = {
                    TextButton(onClick = {
                        confirm_delete_root = false
                        selected?.uid?.let(::delete_component)
                    }) { Text("删除", color = colors.danger) }
                },
                dismissButton = {
                    TextButton(onClick = { confirm_delete_root = false }) { Text("取消", color = colors.editor_hint) }
                },
                containerColor = colors.editor_bg,
                titleContentColor = colors.editor_text,
                textContentColor = colors.editor_hint
            )
        }

        /* ---------- 页面 ---------- */

        val current_drag = drag

        Column(Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding()) {
                designer_top_bar(
                    has_unsaved_changes = doc.has_unsaved_changes,
                    building = build?.running == true,
                    can_undo = doc.history.can_undo,
                    can_redo = doc.history.can_redo,
                    on_back = ::request_exit,
                    on_run = ::run_project,
                    on_stop_build = on_stop_build,
                    on_undo = ::undo,
                    on_redo = ::redo,
                    on_save = ::save_current,
                    modifier = Modifier.fillMaxWidth()
                )
                designer_file_tabs(
                    files = files,
                    current = doc.file,
                    label = { labels[it.absolutePath] ?: it.name },
                    is_modified = { documents[it.absolutePath]?.has_unsaved_changes == true },
                    on_select = ::open_file,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 工作区：左边组件栏，右边预览；属性面板和构建日志浮在它上层
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Row(Modifier.fillMaxSize()) {
                    designer_palette(
                        tab = palette_tab,
                        query = palette_query,
                        on_query_change = { palette_query = it },
                        on_tab_change = { palette_tab = it },
                        // 从组件栏加东西：先把搜索框的焦点和键盘收掉，不然键盘一直挡着下半屏
                        on_tap = { tag ->
                            focus_manager.clearFocus()
                            keyboard?.hide()
                            add_component(tag, selected?.takeIf { it.is_container })
                        },
                        on_drag_start = { tag, position ->
                            focus_manager.clearFocus()
                            keyboard?.hide()
                            start_palette_drag(tag, position)
                        },
                        on_drag_move = ::update_drag,
                        on_drag_end = { cancelled -> end_drag(cancelled) },
                        modifier = Modifier.fillMaxHeight()
                    )

                    Box(Modifier.weight(1f).fillMaxHeight().padding(end = PREVIEW_END_INSET)) {
                        if (preview_override != null) {
                            preview_override(selected, current_drag?.plan)
                        } else {
                            designer_preview(
                                snapshot = snapshot,
                                project_dir = project_dir,
                                selected = selected,
                                lifted_uid = current_drag?.moving_uid,
                                drop = current_drag?.plan,
                                bridge = bridge,
                                on_tap = ::tap_preview,
                                on_long_press = ::long_press_preview,
                                on_pick_up = ::pick_up,
                                on_drag_move = ::drag_in_preview,
                                on_drag_end = { cancelled -> end_drag(cancelled) },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                // 构建进度和日志浮在工作区里，裁在工作区内（日志从操作栏后面升上来）
                Box(Modifier.fillMaxSize().clipToBounds()) {
                    build?.let { state ->
                        designer_build_overlay(
                            state = state,
                            log_open = show_build_log,
                            on_open_log = {
                                dismiss_panel()
                                show_tree_drawer = false
                                show_build_log = true
                            },
                            on_close_log = { show_build_log = false },
                            on_stop = on_stop_build,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // 操作栏整行都留着（和上面的组件栏、预览对齐成两列）：
            // 最左边、组件栏的正下方是组件树入口；操作键仍然在预览正下方
            Row(Modifier.fillMaxWidth()) {
                designer_tree_button(on_click = { show_tree_drawer = true })
                Spacer(Modifier.width(DESIGNER_PALETTE_WIDTH - TREE_BUTTON_WIDTH))
                designer_action_bar(
                    selection = selected,
                    can_paste = selected?.is_container == true && clipboard != null,
                    panel_open = panel_visible,
                    on_properties = { if (selected != null) if (doc.panel_open) dismiss_panel() else doc.panel_open = true },
                    on_copy = {
                        selected?.let { node ->
                            clipboard = node.deep_copy()
                            app_toast.show(context, "已复制「${tag_cn(node.tag)}」。选中一个布局后可以粘贴", app_toast.LENGTH_SHORT)
                        }
                    },
                    on_paste = { selected?.uid?.let(::paste_into) },
                    on_delete = {
                        selected?.let { node ->
                            // 删根布局会清空整个布局，先确认；别的直接删，可以撤销
                            if (node === tree) confirm_delete_root = true else delete_component(node.uid)
                        }
                    },
                    on_move = { direction -> selected?.uid?.let { move_component(it, direction) } },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.navigationBarsPadding())
        }

        // 两个侧边抽屉：铺满整屏的一层，盖在顶栏、工作区、操作栏上面。
        // 抽屉开着时，抽屉以外的地方蒙着一层底色：点一下收起抽屉，这一下不会穿到下面的页面上
        Box(Modifier.fillMaxSize()) {
            designer_scrim(visible = panel_visible, on_dismiss = ::dismiss_panel)
            designer_drawer(
                visible = panel_visible,
                from_start = false,
                width = drawer_width
            ) {
                val node = doc.panel_node
                if (node != null) {
                    val current = find_by_uid(doc.tree, node.uid) ?: node
                    designer_property_panel(
                        node = current,
                        is_root = current === doc.tree,
                        project_dir = project_dir,
                        id_taken = { id -> tree?.let { root -> count_id(root, id) > 1 } ?: false },
                        on_attr_change = { attr, value -> set_attr(current.uid, attr, value) },
                        on_open_event = { component_id, event_type ->
                            open_event(current, component_id, event_type)
                        },
                        on_dismiss = ::dismiss_panel,
                        on_swipe_closed = ::dismiss_panel,
                        modifier = Modifier.fillMaxSize(),
                        // 键盘弹出来抽屉里能看的部分变矮：变了就把有焦点的输入框滚到看得见的地方
                        viewport_key = ime_bottom
                    )
                }
            }

            // 组件树在属性抽屉上面：开着的时候蒙住其余的地方。
            // 不按开关条件来组合，收起的动画才播得完
            designer_tree_drawer(
                visible = show_tree_drawer,
                width = tree_drawer_width,
                root = tree,
                selected = selected,
                has_clipboard = clipboard != null,
                clipboard_tag = clipboard?.tag,
                // 选中就收起：回到预览接着干（再点它一下改属性，或者往它里面拖组件）
                on_select = { node ->
                    doc.selected_uid = node.uid
                    show_tree_drawer = false
                },
                on_copy = { node -> clipboard = node.deep_copy() },
                on_paste = { container -> paste_into(container.uid) },
                // 组件树自己会先确认删除根布局
                on_delete = { node -> delete_component(node.uid) },
                on_move = { node, direction -> move_component(node.uid, direction) },
                on_open_reorder = { show_reorder_sheet = true },
                on_dismiss = { show_tree_drawer = false }
            )
        }

        // 拖动浮牌画在最上层
        current_drag?.let { current ->
            designer_drag_ghost(
                drag = current,
                // 帧 / 相对布局里有落位的框和参考线看着就够了，不再挂「松手：放到…」那块牌子；
                // 排列类容器里的牌子说明会插到谁的前后，照旧留着
                hint = if (current.plan?.hint == drop_hint.POSITION) null else describe_drop(tree, current.plan),
                page_width = maxWidth,
                modifier = Modifier.zIndex(10f)
            )
        }

        /* ---------- 拖拽排序（底部弹窗，从组件树里进） ---------- */

        if (show_reorder_sheet) {
            designer_reorder_sheet(
                root = tree,
                initial_parent = selected?.takeIf { it.is_container } ?: tree,
                on_reorder = { parent, ordered -> reorder_children(parent.uid, ordered.map { it.uid }) },
                on_dismiss = { show_reorder_sheet = false }
            )
        }
    }
}

/** 这个 id 在布局里出现了几次（判断 ID 是否重复）。 */
internal fun count_id(root: d_node, id: String): Int {
    var count = if (root.attrs["id"] == id) 1 else 0
    root.children.forEach { count += count_id(it, id) }
    return count
}

