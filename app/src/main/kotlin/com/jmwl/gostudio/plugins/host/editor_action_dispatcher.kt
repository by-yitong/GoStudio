package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.core.logging.logger_manager
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.command_def
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object editor_action_dispatcher {

    @Volatile
    private var host: (suspend (String, CommandArgs) -> Unit)? = null

    @Volatile
    private var save_open_files: (suspend () -> Boolean)? = null

    fun attach(host: suspend (String, CommandArgs) -> Unit) {
        this.host = host
    }

    fun attach_save_open_files(save: suspend () -> Boolean) {
        this.save_open_files = save
    }

    fun detach() {
        host = null
        save_open_files = null
    }

    suspend fun run(key: String, args: CommandArgs) {
        host?.invoke(key, args)
    }

    suspend fun save_open_files_before_plugin_command(): Boolean {
        val save = save_open_files ?: return true
        return save()
    }
}

suspend fun run_menu_command(def: command_def, args: CommandArgs, save_open_files: Boolean = true) {
    if (def.owner == builtin_owner) {
        editor_action_dispatcher.run(def.key, args)
    } else {
        if (save_open_files && !editor_action_dispatcher.save_open_files_before_plugin_command()) return
        val result = withContext(Dispatchers.IO) {
            plugin_host.runtime.invoke(def.owner, def.id, args)
        }
        result.onFailure { error ->
            if (error is kotlinx.coroutines.CancellationException) return@onFailure
            logger_manager.w(
                "plugin/${def.owner}",
                "插件命令 ${def.owner}/${def.id} 未执行: ${error.message ?: error::class.java.simpleName}"
            )
        }
    }
}
