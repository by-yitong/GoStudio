package com.gostudio.appui.designer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.gostudio.appui.app_ui_commands
import com.gostudio.appui.designer_colors
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.Ui
import com.jmwl.gostudio.pluginapi.UiScope
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val PREVIEW_TOP_INSET = 4.dp

internal val PREVIEW_END_INSET = 3.dp

private val DRAWER_MAX_WIDTH = 340.dp

private val TREE_DRAWER_MAX_WIDTH = 320.dp
private val TREE_DRAWER_PEEK = 96.dp

private val TREE_BUTTON_WIDTH = 48.dp

@Composable
internal fun designer_screen(
    ui_scope: UiScope,
    services: PluginContext,
    commands: app_ui_commands,
    uids: designer_uids,
    initial_file: File,
    initial_tree: d_node?,
    project_dir: File,
    list_layout_files: () -> List<File> = { layout_xml_files_in(project_dir) },
    load_tree: (File) -> d_node? = { file -> parse_xml(if (file.isFile) file.readText() else "", uids) },
    first_use_prompt: Boolean = true
) {
    val colors = designer_colors()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val focus_manager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val settings = remember { designer_settings(services) }
    val build = remember { designer_build_state() }

    var running_build by remember { mutableStateOf<Job?>(null) }

    val snapshot_revision = remember { AtomicInteger() }

    var exit_dialog_up by remember { mutableStateOf(false) }

    val documents = remember {
        mutableStateMapOf<String, designer_document>().apply {
            put(initial_file.absolutePath, designer_document(initial_file, initial_tree))
        }
    }
    var current_path by remember { mutableStateOf(initial_file.absolutePath) }
    var files by remember { mutableStateOf(with_file(list_layout_files(), initial_file)) }
    var auto_open_panel by remember { mutableStateOf(settings.open_properties_after_add) }
    var clipboard by remember { mutableStateOf<d_node?>(null) }
    var show_tree_drawer by remember { mutableStateOf(false) }
    var show_reorder_sheet by remember { mutableStateOf(false) }
    var show_build_log by remember { mutableStateOf(false) }

    var show_add_prompt by remember { mutableStateOf(first_use_prompt && !settings.add_prompt_seen) }
    var palette_tab by remember { mutableIntStateOf(0) }

    var palette_query by remember { mutableStateOf("") }

    val page_view = LocalView.current
    var drag by remember { mutableStateOf<drag_session?>(null) }

    var picked_uid by remember { mutableStateOf<Int?>(null) }

    var picked_item by remember { mutableStateOf<carried_item?>(null) }
    val bridge = remember { preview_bridge() }

    val doc = checkNotNull(documents[current_path]) { "正在编辑的文件没有对应的文档：$current_path" }

    val tree = doc.tree
    val selected = remember(tree, doc.selected_uid) { find_by_uid(tree, doc.selected_uid) }
    val snapshot = remember(tree, doc.publish_count) { tree?.let { preview_snapshot_of(it, snapshot_revision.incrementAndGet()) } }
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
        val drawer_width = minOf(maxWidth - DESIGNER_PALETTE_WIDTH, DRAWER_MAX_WIDTH)
        val tree_drawer_width = minOf(maxWidth - TREE_DRAWER_PEEK, TREE_DRAWER_MAX_WIDTH)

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

        LaunchedEffect(build.running) {
            if (!build.running) {
                show_build_log = build.failure_unseen
                build.failure_unseen = false
            }
        }

        DisposableEffect(Unit) {
            onDispose { running_build?.cancel() }
        }

        fun commit(select_uid: Int?, merge_key: String? = null) {
            doc.tree = doc.tree?.deep_copy()
            doc.selected_uid = select_uid?.takeIf { uid -> find_by_uid(doc.tree, uid) != null }
            doc.publish_count++
            doc.has_unsaved_changes = true
            doc.history.record(doc.tree, doc.selected_uid, merge_key)
        }

        fun dismiss_panel() {
            doc.panel_open = false
            focus_manager.clearFocus()
            keyboard?.hide()
        }

        fun add_component(
            tag: String,
            container: d_node?,
            index: Int = Int.MAX_VALUE,
            placement: Map<String, String> = emptyMap(),
            positioned: Boolean = false
        ) {
            val parent = container?.takeIf { it.is_container } ?: doc.tree
            val node = new_node(tag, doc.tree, uids, horizontal_parent = is_horizontal_container(parent))
            if (positioned) apply_free_position(node, placement) else node.attrs.putAll(placement)
            doc.tree = insert_node(doc.tree, node, container, index)
            commit(select_uid = node.uid, merge_key = "add:${node.uid}")
            if (auto_open_panel) doc.panel_open = true
        }

        fun set_attr(uid: Int, attr: String, value: String) {
            val node = find_by_uid(doc.tree, uid) ?: return
            if (value.isBlank()) node.attrs.remove(attr) else node.attrs[attr] = value
            commit(select_uid = uid, merge_key = "attr:$uid:$attr")
        }

        fun id_taken(id: String): Boolean =
            tree?.let { root -> count_id(root, id) > 1 } ?: false

        fun edit_attribute(node: d_node, attr: String) {
            scope.launch {
                val result = services.ui.openSheet(
                    ATTRIBUTE_SHEET_VIEW,
                    title = ATTR_CN[attr] ?: attr,
                    input = attribute_edit_request(
                        tag = node.tag,
                        attr = attr,
                        value = node.attrs[attr].orEmpty(),
                        default_text = effective_default(node.tag, attr),
                        id_taken = if (attr == "id") ::id_taken else null
                    )
                )
                val edited = (result as? attribute_edit_result)?.value ?: return@launch
                set_attr(node.uid, attr, edited)
            }
        }

        fun open_example(node: d_node) {
            scope.launch {
                val result = services.ui.openScreen(EXAMPLE_VIEW, input = example_request(node.tag))
                val xml = (result as? example_result)?.xml ?: return@launch
                val sample = parse_xml(xml, uids)
                if (sample == null) {
                    services.ui.toast("示例解析不出来")
                    return@launch
                }
                val parent = example_target_for(node, doc.tree)
                val pieces = example_pieces_for(sample, parent?.tag).map { it.deep_copy(uids) }
                if (parent == null) {
                    doc.tree = pieces.singleOrNull() ?: sample.deep_copy(uids)
                } else {
                    pieces.forEach { piece ->
                        release_empty_container_size(parent)
                        fit_example_piece(piece, parent)
                        parent.children.add(piece)
                        piece.parent = parent
                        reassign_ids(piece, doc.tree ?: parent)
                    }
                }
                commit(select_uid = pieces.lastOrNull()?.uid ?: doc.tree?.uid, merge_key = "example:${node.uid}")
                if (parent != null) {
                    services.ui.toast("示例已加进「${tag_cn(parent.tag)}」")
                }
            }
        }

        fun delete_component(uid: Int) {
            val node = find_by_uid(doc.tree, uid) ?: return
            val parent = node.parent
            if (parent == null) doc.tree = null else parent.children.remove(node)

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
            val copy = source.deep_copy(uids)
            release_empty_container_size(container)
            container.children.add(copy)
            copy.parent = container
            reassign_ids(copy, current)
            commit(select_uid = copy.uid)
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

        suspend fun save_document(target: designer_document, announce: Boolean): Boolean {
            val xml = target.tree?.let(::serialize) ?: ""
            val written = withContext(Dispatchers.IO) {
                try {
                    target.file.writeText(xml)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    services.ui.toast("${target.file.name} 写入失败：${e.message}")
                    false
                }
            }
            if (!written) return false
            target.has_unsaved_changes = false
            if (announce) services.ui.toast("已保存 ${target.file.name}")
            return true
        }

        fun save_current() {
            if (!doc.has_unsaved_changes) {
                services.ui.toast("没有未保存的修改")
                return
            }
            scope.launch { save_document(doc, announce = true) }
        }

        suspend fun save_all(): Boolean {
            var success = true
            documents.values.filter { it.has_unsaved_changes }.forEach {
                if (!save_document(it, announce = false)) success = false
            }
            return success
        }

        fun run_project() {
            if (build.running) return
            val project = ui_scope.project ?: services.workspace.currentProject
            if (project == null) {
                services.ui.toast("没有打开的项目")
                return
            }

            scope.launch {
                if (!save_all()) {
                    services.ui.toast("有布局没保存成功，先处理再运行")
                    return@launch
                }

                running_build = services.scope.launch { commands.run_from_designer(project, build) }
            }
        }

        fun stop_build() {
            running_build?.cancel()
        }

        fun answer_add_prompt(auto_open: Boolean) {
            show_add_prompt = false
            settings.add_prompt_seen = true
            settings.open_properties_after_add = auto_open
            auto_open_panel = auto_open
        }

        fun ask_exit() {
            if (exit_dialog_up) return
            exit_dialog_up = true
            val unsaved = dirty_documents.size
            scope.launch {
                try {
                    val choice = services.ui.choose(
                        when (unsaved) {
                            1 -> "「${dirty_documents.first().file.name}」还没保存"
                            else -> "有 $unsaved 个布局文件还没保存"
                        },
                        listOf(Ui.Choice("save", "保存"), Ui.Choice("discard", "不保存"))
                    )?.id
                    when (choice) {
                        "save" -> if (save_all()) ui_scope.close(null)
                        "discard" -> ui_scope.close(null)
                    }
                } finally {
                    exit_dialog_up = false
                }
            }
        }

        fun request_exit() {
            when {
                panel_visible -> dismiss_panel()
                dirty_documents.isNotEmpty() -> ask_exit()
                else -> ui_scope.close(null)
            }
        }

        fun open_event(node: d_node, component_id: String, event_type: String) {
            scope.launch {
                if (!save_all()) {
                    services.ui.toast("有布局没保存成功，先处理再跳转")
                    return@launch
                }
                ui_scope.close(designer_result(doc.file.absolutePath, component_id, event_type, node.tag))
            }
        }

        fun delete_node(node: d_node) {
            if (node !== tree) {
                delete_component(node.uid)
                return
            }
            scope.launch {
                val sure = services.ui.confirm(
                    title = "删除根布局",
                    message = "根布局和里面的全部组件都会被删掉，整个布局清空。可以撤销。",
                    confirmText = "删除",
                    cancelText = "取消"
                )
                if (sure) delete_component(node.uid)
            }
        }

        fun drop_hit_at(position: Offset, ignored: Set<Int>): preview_hit? {
            if (panel_visible) return null
            return bridge.hit_test?.invoke(position, ignored)
        }

        fun update_drag(position: Offset) {
            val current = drag ?: return
            current.position = position
            val hit = drop_hit_at(position, current.ignored)

            current.plan = if (hit == null) null else drop_plan_for(doc.tree, hit, current.moving_uid, current.carried)

            current.outline = current.plan?.frame?.let { rect -> bridge.to_page_rect?.invoke(rect) }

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
                plan == null && moving_uid == null && panel_visible ->
                    services.ui.toast("属性面板开着，先收起它再往预览里拖")
                plan == null && moving_uid == null && current.entered_preview ->
                    services.ui.toast("这里放不了，拖到预览里的布局上再松手")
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

                created.carried = bridge.measure_new?.invoke(tag)
            }
        }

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

        fun tap_preview(hit: preview_hit?) {
            val uid = hit?.uid

            focus_manager.clearFocus()
            keyboard?.hide()
            if (uid != null && uid == doc.selected_uid) {
                doc.panel_open = true
                return
            }
            doc.selected_uid = uid

            if (uid == null) dismiss_panel()
        }

        fun pick_up(hit: preview_hit) {
            picked_uid = hit.uid
            hit.uid?.let { doc.selected_uid = it }
            val uid = hit.uid ?: return
            val geometry = hit.geometry ?: return
            val metrics = geometry.metrics ?: return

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
            picked_uid = null
            val node = find_by_uid(doc.tree, hit.uid ?: return) ?: return
            doc.selected_uid = (node.parent ?: node).uid
        }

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
                    onFailure = { services.ui.toast("${file.name} 打不开：${it.message}") }
                )
            }
        }

        BackHandler(enabled = show_tree_drawer) { show_tree_drawer = false }
        BackHandler(enabled = show_build_log) { show_build_log = false }
        BackHandler(enabled = panel_visible) { dismiss_panel() }
        BackHandler(enabled = !panel_visible && dirty_documents.isNotEmpty()) { ask_exit() }

        LaunchedEffect(show_add_prompt) {
            if (!show_add_prompt) return@LaunchedEffect
            val auto_open = services.ui.confirm(
                title = "添加组件之后",
                message = "每添加一个组件，要不要自动打开它的属性面板？\n\n" +
                    "默认不打开：选中组件后再点一下，或者点下面的「属性」就能改。\n\n" +
                    "以后可以在「设置 → 插件 → App 界面」里修改。",
                confirmText = "自动打开",
                cancelText = "不自动打开"
            )
            answer_add_prompt(auto_open)
        }

        val current_drag = drag

        Column(Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding()) {
                designer_top_bar(
                    has_unsaved_changes = doc.has_unsaved_changes,
                    building = build.running,
                    can_undo = doc.history.can_undo,
                    can_redo = doc.history.can_redo,
                    on_back = ::request_exit,
                    on_run = ::run_project,
                    on_stop_build = ::stop_build,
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

            Box(Modifier.fillMaxWidth().weight(1f)) {
                Row(Modifier.fillMaxSize()) {
                    designer_palette(
                        tab = palette_tab,
                        query = palette_query,
                        on_query_change = { palette_query = it },
                        on_tab_change = { palette_tab = it },

                        on_tap = { tag ->
                            focus_manager.clearFocus()
                            keyboard?.hide()
                            add_target_for(selected).let { add_component(tag, it.container, it.index) }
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
                        designer_preview(
                            uids = uids,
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

                Box(Modifier.fillMaxSize().clipToBounds()) {
                    designer_build_overlay(
                        state = build,
                        log_open = show_build_log,
                        on_open_log = {
                            dismiss_panel()
                            show_tree_drawer = false
                            show_build_log = true
                        },
                        on_close_log = { show_build_log = false },
                        on_stop = ::stop_build,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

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
                            services.ui.toast("已复制「${tag_cn(node.tag)}」。选中一个布局后可以粘贴")
                        }
                    },
                    on_paste = { selected?.uid?.let(::paste_into) },
                    on_delete = {
                        selected?.let { node -> delete_node(node) }
                    },
                    on_move = { direction -> selected?.uid?.let { move_component(it, direction) } },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.navigationBarsPadding())
        }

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
                        id_taken = { id -> tree?.let { root -> count_id(root, id) > 1 } ?: false },
                        on_attr_change = { attr, value -> set_attr(current.uid, attr, value) },
                        on_open_event = { component_id, event_type ->
                            open_event(current, component_id, event_type)
                        },
                        on_edit_attribute = { attr -> edit_attribute(current, attr) },
                        on_open_example = { open_example(current) },
                        on_dismiss = ::dismiss_panel,
                        on_swipe_closed = ::dismiss_panel,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            designer_tree_drawer(
                visible = show_tree_drawer,
                width = tree_drawer_width,
                root = tree,
                selected = selected,
                has_clipboard = clipboard != null,
                clipboard_tag = clipboard?.tag,

                on_select = { node ->
                    doc.selected_uid = node.uid
                    show_tree_drawer = false
                },
                on_copy = { node -> clipboard = node.deep_copy() },
                on_paste = { container -> paste_into(container.uid) },
                on_delete = { node -> delete_node(node) },
                on_move = { node, direction -> move_component(node.uid, direction) },
                on_open_reorder = { show_reorder_sheet = true },
                on_dismiss = { show_tree_drawer = false }
            )
        }

        current_drag?.let { current ->
            designer_drag_ghost(
                drag = current,

                hint = if (current.plan?.hint == drop_hint.POSITION) null else describe_drop(tree, current.plan),
                page_width = maxWidth,
                modifier = Modifier.zIndex(10f)
            )
        }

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

internal fun count_id(root: d_node, id: String): Int {
    var count = if (root.attrs["id"] == id) 1 else 0
    root.children.forEach { count += count_id(it, id) }
    return count
}
