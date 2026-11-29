package com.jmwl.gostudio.plugins.host

import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.pluginapi.PluginSelf
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.UiScope
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.plugin_status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class plugin_view_request(
    val owner: String,
    val view_id: String,
    val title: String?,
    val input: Any?,
    val plugin: PluginSelf
)

internal class plugin_view_scope(
    override val plugin: PluginSelf,
    override val project: ProjectHandle?,
    override val input: Any?,
    override val activity: Activity?,
    override val container: String = "",
    private val on_title: (String) -> Unit,
    private val on_close: (Any?) -> Unit
) : UiScope {

    override fun setTitle(title: String) {
        run_on_main { on_title(title) }
    }

    override fun close(result: Any?) {
        run_on_main { on_close(result) }
    }

    private fun run_on_main(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            block()
        } else {
            android.os.Handler(android.os.Looper.getMainLooper()).post(block)
        }
    }
}

@Composable
fun plugin_view_host(owner: String, view_id: String, scope: UiScope, on_unavailable: () -> Unit) {
    var resolved by remember(owner, view_id) { mutableStateOf<(@Composable (UiScope) -> Unit)?>(null) }
    var resolved_done by remember(owner, view_id) { mutableStateOf(false) }

    LaunchedEffect(owner, view_id) {
        val content = withContext(Dispatchers.IO) {
            plugin_host.runtime.resolve_view(owner, view_id)
        }
        resolved = content
        resolved_done = true
        if (content == null) on_unavailable()
    }

    if (!resolved_done) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp))
        }
        return
    }

    val content = resolved
    if (content == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "该插件没有提供此界面",
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    if (owner != builtin_owner) {
        val states by plugin_host.runtime.states.collectAsState()
        val gone = states.none { it.id == owner && it.status == plugin_status.ACTIVE }
        LaunchedEffect(gone) {
            if (gone) scope.close(null)
        }
    }

    content(scope)
}
