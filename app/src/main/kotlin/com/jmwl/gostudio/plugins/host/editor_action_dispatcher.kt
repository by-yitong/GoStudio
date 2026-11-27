package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.command_def

object editor_action_dispatcher {

    @Volatile
    private var host: (suspend (String, CommandArgs) -> Unit)? = null

    fun attach(host: suspend (String, CommandArgs) -> Unit) {
        this.host = host
    }

    fun detach() {
        host = null
    }

    suspend fun run(key: String, args: CommandArgs) {
        host?.invoke(key, args)
    }
}

suspend fun run_menu_command(def: command_def, args: CommandArgs) {
    if (def.owner == builtin_owner) {
        editor_action_dispatcher.run(def.key, args)
    } else {
        plugin_host.runtime.invoke(def.owner, def.id, args)
    }
}
