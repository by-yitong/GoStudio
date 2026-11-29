package com.jmwl.gostudio.plugins.host

import android.content.Context
import com.jmwl.gostudio.gostudio_application
import com.jmwl.gostudio.pluginruntime.assistant_def
import com.jmwl.gostudio.pluginruntime.plugin_state
import com.jmwl.gostudio.pluginruntime.plugin_status

internal enum class ai_entry_action { toolbar, selection, diagnostics, settings }

internal data class ai_entry_route(val owner: String, val command_id: String)

/** 把 AI 入口动作映射成要执行的命令路由;助手为 null 或没有声明对应命令时返回 null。 */
internal fun ai_entry_route_of(action: ai_entry_action, assistant: assistant_def?): ai_entry_route? {
    val target = assistant ?: return null
    return when (action) {
        ai_entry_action.toolbar -> ai_entry_route(target.owner, target.open)
        ai_entry_action.selection -> target.explain?.let { ai_entry_route(target.owner, it) }
        ai_entry_action.diagnostics -> target.fix?.let { ai_entry_route(target.owner, it) }
        ai_entry_action.settings -> target.settings?.let { ai_entry_route(target.owner, it) }
    }
}

/** 判断某个 AI 入口是否应当显示:助手声明了该动作对应的命令才算可见。 */
internal fun ai_entry_visible(action: ai_entry_action, assistant: assistant_def?): Boolean =
    when (action) {
        ai_entry_action.toolbar -> assistant != null
        ai_entry_action.selection -> assistant?.explain != null
        ai_entry_action.diagnostics -> assistant?.fix != null
        ai_entry_action.settings -> assistant?.settings != null
    }

internal object assistant_registry {

    private const val PREFS_NAME = "app_settings"
    private const val DEFAULT_KEY = "default_assistant"

    internal var default_owner_reader: () -> String? = {
        prefs().getString(DEFAULT_KEY, null)
    }

    internal var default_owner_writer: (String?) -> Unit = { owner ->
        prefs().edit().putString(DEFAULT_KEY, owner).apply()
    }

    internal var assistants_source: () -> List<assistant_def> = {
        available_assistants(
            plugin_host.runtime.registry.assistants.value,
            plugin_host.runtime.states.value
        )
    }

    /** 当前可用的助手列表:只含状态就绪(READY/ACTIVE)插件声明的助手。 */
    fun assistants(): List<assistant_def> = assistants_source()

    /** 取默认助手:优先用户记住的默认项,没记录或已失效时用第一个可用助手;一个可用助手都没有时返回 null。 */
    fun default(): assistant_def? {
        val all = assistants()
        if (all.isEmpty()) return null
        val remembered = default_owner_reader()
        return all.firstOrNull { it.owner == remembered } ?: all.first()
    }

    /** 记住默认助手的拥有者插件 id;传 null 表示清除记录。 */
    fun set_default(owner: String?) {
        default_owner_writer(owner)
    }

    /** 过滤出状态为 READY 或 ACTIVE 的插件声明的助手。 */
    internal fun available_assistants(all: List<assistant_def>, states: List<plugin_state>): List<assistant_def> {
        val available_owners = states
            .filter { it.status == plugin_status.READY || it.status == plugin_status.ACTIVE }
            .map { it.id }
            .toSet()
        return all.filter { it.owner in available_owners }
    }

    private fun prefs(): android.content.SharedPreferences =
        gostudio_application.instance.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
