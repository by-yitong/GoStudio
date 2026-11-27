package com.jmwl.gostudio.plugins.host

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.ToolchainState
import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginapi.Toolchains
import com.jmwl.gostudio.pluginruntime.toolchain_def
import com.jmwl.gostudio.toolchain.toolchain_contributions
import com.jmwl.gostudio.toolchain.toolchain_key
import com.jmwl.gostudio.ui.theme.app_theme_provider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class plugin_toolchains_service : Toolchains {

    override val states: StateFlow<List<ToolchainState>>
        get() = plugin_toolchains_state.states

    override suspend fun ensureInstalled(id: String): Boolean {
        return plugin_toolchains_state.ensure_installed(id)
    }
}

internal object plugin_toolchains_state {

    private val _states = MutableStateFlow(compute_states())
    val states: StateFlow<List<ToolchainState>> = _states

    fun refresh() {
        _states.value = compute_states()
    }

    internal fun accept_installed(versions: Map<String, String>) {
        toolchain_contributions.update_installed(versions)
        refresh()
    }

    suspend fun ensure_installed(id: String): Boolean {
        val def = toolchain_contributions.all().firstOrNull { it.id == id } ?: return false
        if (is_installed(def)) return true
        if (toolchain_key(def) in toolchain_status_store.installing_keys()) {
            val ready = toolchain_status_store.await_ready(def.id)
            refresh()
            return ready && is_installed(def)
        }
        val activity = foreground_activity_tracker.current_activity()
        val live = activity?.takeIf { !it.isFinishing && !it.isDestroyed }
        if (live != null && !plugin_dialog_overlay.show_exclusive_overlay(live, false) { on_done ->
                toolchain_install_sheet(toolchain_name = def.name, on_done = on_done)
            }
        ) {
            return false
        }
        if (is_installed(def)) return true
        val ok = plugin_dialog_overlay.install_progress(activity, "安装 ${def.name}") { on_log, on_progress ->
            toolchain_status_store.install(def.id, on_log, on_progress)
        }
        refresh()
        return ok && is_installed(def)
    }

    private fun is_installed(def: toolchain_def): Boolean =
        toolchain_contributions.installed().any { toolchain_key(it) == toolchain_key(def) }

    private fun compute_states(): List<ToolchainState> {
        val installed_ids = toolchain_contributions.installed().map { toolchain_key(it) }.toSet()
        val installing_keys = toolchain_status_store.installing_keys()
        return toolchain_contributions.all().map { def ->
            val key = toolchain_key(def)
            val status = when {
                key in installing_keys -> ToolchainStatus.INSTALLING
                key in installed_ids -> ToolchainStatus.INSTALLED
                else -> ToolchainStatus.NOT_INSTALLED
            }
            ToolchainState(
                id = def.id,
                name = def.name,
                installedVersion = when (status) {
                    ToolchainStatus.INSTALLED -> toolchain_contributions.installed_version_of(def) ?: ""
                    else -> null
                },
                status = status
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun toolchain_install_sheet(toolchain_name: String, on_done: (Boolean) -> Unit) {
    val colors = app_theme_provider.colors
    val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { on_done(false) },
        sheetState = sheet_state,
        containerColor = colors.dialog_bg,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "需要安装 $toolchain_name",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.dialog_text
            )
            Text(
                text = "继续执行需要工具链「$toolchain_name」,安装完成前相关功能无法运行。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = colors.dialog_hint
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { on_done(true) },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.title_highlight,
                    contentColor = Color.White
                )
            ) {
                Text("安装", fontSize = 15.sp)
            }
            TextButton(
                onClick = { on_done(false) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("取消", fontSize = 14.sp, color = colors.dialog_hint)
            }
        }
    }
}
