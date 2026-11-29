package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.plugin_status

internal object plugin_command_launcher {

    /** 按拥有者与命令 id 找到已注册命令并执行:插件命令要求其插件处于 ACTIVE/READY 状态;命令不存在、插件未就绪时返回 false,执行成功返回 true。 */
    suspend fun launch(
        owner: String,
        command_id: String,
        project: ProjectHandle?,
        file: String? = null,
        params: Map<String, String> = emptyMap()
    ): Boolean {
        val def = plugin_host.runtime.registry.commands.value.firstOrNull {
            it.owner == owner && it.id == command_id
        } ?: return false
        if (def.owner != builtin_owner) {
            val status = plugin_host.status_of(def.owner)
            if (status != plugin_status.ACTIVE && status != plugin_status.READY) return false
        }
        run_menu_command(def, CommandArgs(project = project, file = file, params = params))
        return true
    }
}
