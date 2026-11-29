package com.gostudio.git

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiContainers
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.ui.theme.app_theme_provider

/** Git 页壳:按宿主容器自适应(编辑器侧栏带返回顶栏,整页只留刷新),胶囊双 Tab 切换提交历史/分支,内容区渲染对应 Tab。 */
@Composable
internal fun git_history_page_view(
    scope: UiScope,
    context: PluginContext,
    manager: git_manager,
    history: git_history_manager,
    refs: git_ref_manager
) {
    val colors = app_theme_provider.colors
    val in_editor_side = scope.container == UiContainers.EDITOR_SIDE
    val project = scope.project
    if (project == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.editor_bg)
        ) {
            if (in_editor_side) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { scope.close() }, modifier = Modifier.size(32.dp)) {
                        git_icon("ArrowBack", colors.editor_icon, 18.dp, content_description = "返回")
                    }
                    Text(
                        text = "提交历史",
                        color = colors.editor_text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp)
                    )
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("没有打开的项目", color = colors.editor_hint, fontSize = 13.sp)
            }
        }
        return
    }
    val project_root_path = project.root.absolutePath
    val initial_tab = (scope.input as? git_page_tab) ?: git_page_tab.HISTORY
    var selected_tab by remember { mutableStateOf(initial_tab) }
    var refresh_tick by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.editor_bg)
    ) {
        if (in_editor_side) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { scope.close() }, modifier = Modifier.size(32.dp)) {
                    git_icon("ArrowBack", colors.editor_icon, 18.dp, content_description = "返回")
                }
                Text(
                    text = if (selected_tab == git_page_tab.HISTORY) "提交历史" else "分支",
                    color = colors.editor_text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                )
                IconButton(onClick = { refresh_tick++ }, modifier = Modifier.size(32.dp)) {
                    git_icon("Refresh", colors.editor_hint, 18.dp, content_description = "刷新")
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = { refresh_tick++ }, modifier = Modifier.size(32.dp)) {
                    git_icon("Refresh", colors.editor_hint, 18.dp, content_description = "刷新")
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            git_page_tab_button(
                label = "提交历史",
                active = selected_tab == git_page_tab.HISTORY,
                modifier = Modifier.weight(1f)
            ) { selected_tab = git_page_tab.HISTORY }
            git_page_tab_button(
                label = "分支",
                active = selected_tab == git_page_tab.BRANCHES,
                modifier = Modifier.weight(1f)
            ) { selected_tab = git_page_tab.BRANCHES }
        }

        Box(modifier = Modifier.weight(1f)) {
            when (selected_tab) {
                git_page_tab.HISTORY -> git_log_tab_view(project_root_path, history, refs, refresh_tick)
                git_page_tab.BRANCHES -> git_branches_tab_view(
                    project_root_path = project_root_path,
                    manager = manager,
                    refs = refs,
                    refresh_tick = refresh_tick,
                    on_state_changed = { refresh_tick++ }
                )
            }
        }
    }
}

@Composable
private fun git_page_tab_button(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) colors.editor_sidebar_selected_bg else colors.editor_button_bg)
            .clickable(onClick = on_click)
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) colors.editor_text else colors.editor_hint,
            fontSize = 12.sp,
            maxLines = 1
        )
    }
}
