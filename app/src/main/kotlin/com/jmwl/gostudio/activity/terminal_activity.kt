package com.jmwl.gostudio.activity

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jmwl.gostudio.ui.terminal.launch_command_tab
import com.jmwl.gostudio.ui.terminal.remember_terminal_state
import com.jmwl.gostudio.ui.terminal.terminal_close_last_behavior
import com.jmwl.gostudio.ui.terminal.terminal_panel
import com.jmwl.gostudio.ui.theme.app_theme_provider

data class terminal_run_spec(
    val title: String,
    val command: String,
    val working_dir: String,
    val environment: Map<String, String> = emptyMap()
)

fun encode_run_spec(spec: terminal_run_spec): String {
    val root = JsonObject()
    root.addProperty("title", spec.title)
    root.addProperty("command", spec.command)
    root.addProperty("working_dir", spec.working_dir)
    val environment = JsonObject()
    spec.environment.forEach { (key, value) -> environment.addProperty(key, value) }
    root.add("environment", environment)
    return root.toString()
}

fun decode_run_spec(json: String): terminal_run_spec? {
    return try {
        val root = JsonParser.parseString(json)
        if (!root.isJsonObject) return null
        val obj = root.asJsonObject
        val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
        val command = obj.get("command")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
        val working_dir = obj.get("working_dir")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
        val environment = obj.get("environment")?.takeIf { it.isJsonObject }?.asJsonObject
            ?.entrySet()
            ?.associate { (key, value) -> key to value.asString }
            ?: emptyMap()
        terminal_run_spec(title, command, working_dir, environment)
    } catch (_: Exception) {
        null
    }
}

class terminal_activity : ComponentActivity() {

    companion object {
        /** 要执行的命令（如 `go run .`），携带此参数时页面直接以命令会话打开 */
        const val EXTRA_RUN_COMMAND = "run_command"
        /** 命令会话标签页标题 */
        const val EXTRA_RUN_TITLE = "run_title"
        /** 命令工作目录（host 绝对路径，如项目目录） */
        const val EXTRA_RUN_WORKING_DIR = "run_working_dir"
        /** 额外环境变量，元素格式为 "key=value" */
        const val EXTRA_RUN_ENVIRONMENT = "run_environment"
        const val EXTRA_RUN_SPECS = "run_specs"
        const val EXTRA_REPORT_LINE_TAPS = "report_line_taps"
        const val EXTRA_OPEN_LINE = "open_line"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            app_theme_provider {
                terminal_screen_content()
            }
        }
    }

    @Composable
    private fun terminal_screen_content() {
        val terminal_state = remember_terminal_state()
        val run_specs = remember {
            intent.getStringArrayListExtra(EXTRA_RUN_SPECS)
                ?.mapNotNull { decode_run_spec(it) }
                ?: emptyList()
        }
        val run_command = remember { intent.getStringExtra(EXTRA_RUN_COMMAND) }
        val run_title = remember { intent.getStringExtra(EXTRA_RUN_TITLE) }
        val run_working_dir = remember { intent.getStringExtra(EXTRA_RUN_WORKING_DIR) }
        val run_environment = remember {
            intent.getStringArrayListExtra(EXTRA_RUN_ENVIRONMENT)
                ?.mapNotNull { entry ->
                    val separator = entry.indexOf('=')
                    if (separator > 0) {
                        entry.substring(0, separator) to entry.substring(separator + 1)
                    } else {
                        null
                    }
                }
                ?.toMap()
                ?: emptyMap()
        }
        val cwd = run_working_dir ?: java.io.File(filesDir, "home").absolutePath
        val report_line_taps = remember { intent.getBooleanExtra(EXTRA_REPORT_LINE_TAPS, false) }
        // 无运行参数时保持原默认：proot 内工作目录用 guest 路径 /home
        val proot_work_dir = run_working_dir ?: "/home"

        LaunchedEffect(Unit) {
            if (terminal_state.terminal_tabs.isEmpty()) {
                if (run_specs.isNotEmpty()) {
                    run_specs.forEach { spec ->
                        terminal_state.launch_command_tab(
                            context = this@terminal_activity,
                            title = spec.title,
                            host_working_dir = spec.working_dir,
                            command = spec.command,
                            extra_environment = spec.environment
                        )
                    }
                    terminal_state.terminal_tabs.firstOrNull()?.let { first_tab ->
                        terminal_state.selected_tab_index = 0
                        terminal_state.terminal_session = first_tab.session
                    }
                } else if (run_command != null) {
                    terminal_state.launch_command_tab(
                        context = this@terminal_activity,
                        title = run_title ?: "run",
                        host_working_dir = cwd,
                        command = run_command,
                        extra_environment = run_environment
                    )
                }
            }
        }

        val colors = app_theme_provider.colors
        val terminal_background = Color(colors.terminal_background.toLong() and 0xFFFFFFFFL)
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = terminal_background
        ) { inner_padding ->
            terminal_panel(
                state = terminal_state,
                cwd = cwd,
                proot_work_dir = proot_work_dir,
                compact = false,
                fill_panel_background = true,
                show_tab_separators = true,
                show_keyboard = true,
                text_size = 28,
                close_last_behavior = terminal_close_last_behavior.ClosePanel,
                on_last_tab_closed = { finish() },
                on_line_click = if (report_line_taps) {
                    { text ->
                        setResult(RESULT_OK, android.content.Intent().putExtra(EXTRA_OPEN_LINE, text))
                        finish()
                    }
                } else {
                    null
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inner_padding)
            )
        }
    }
}
