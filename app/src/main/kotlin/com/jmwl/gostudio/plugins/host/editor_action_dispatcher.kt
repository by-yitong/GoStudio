package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.command_def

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

suspend fun run_menu_command(def: command_def, args: CommandArgs) {
    if (def.owner == builtin_owner) {
        editor_action_dispatcher.run(def.key, args)
    } else {
        if (!editor_action_dispatcher.save_open_files_before_plugin_command()) return
        plugin_host.runtime.invoke(def.owner, def.id, args)
    }
}
