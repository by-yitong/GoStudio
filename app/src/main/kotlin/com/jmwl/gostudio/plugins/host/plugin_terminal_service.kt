package com.jmwl.gostudio.plugins.host

import android.content.Context
import android.content.Intent
import com.jmwl.gostudio.activity.encode_run_spec
import com.jmwl.gostudio.activity.terminal_activity
import com.jmwl.gostudio.activity.terminal_run_spec
import com.jmwl.gostudio.pluginapi.TerminalSpec
import com.jmwl.gostudio.pluginapi.Terminals
import com.jmwl.gostudio.toolchain.toolchain_environment
import java.io.File

class plugin_terminal_service(private val context: Context) : Terminals {

    override fun open(title: String, sessions: List<TerminalSpec>) {
        if (sessions.isEmpty()) return
        val default_working_dir = File(context.filesDir, "home").absolutePath
        val environment = toolchain_environment.snapshot().env
        val specs = sessions.map { spec ->
            encode_run_spec(
                terminal_run_spec(
                    title = spec.title ?: title,
                    command = spec.command,
                    working_dir = spec.workingDir?.takeIf { it.isNotBlank() } ?: default_working_dir,
                    environment = environment + spec.env
                )
            )
        }
        val intent = Intent(context, terminal_activity::class.java)
            .putStringArrayListExtra(terminal_activity.EXTRA_RUN_SPECS, ArrayList(specs))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure { error ->
            com.jmwl.gostudio.core.logging.logger_manager.e(
                "plugin-terminal",
                "打开终端失败: ${error.message ?: error::class.java.simpleName}"
            )
        }
    }
}
