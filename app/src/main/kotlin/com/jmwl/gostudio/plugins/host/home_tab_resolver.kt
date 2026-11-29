package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginruntime.home_tab_def

internal const val home_tab_key_projects = "projects"
internal const val home_tab_key_settings = "settings"
internal const val home_tab_plugin_prefix = "plugin:"
internal const val home_tab_max_plugin_tabs = 3

/** 生成插件首页标签在选择状态里用的 key:"plugin:<标签 key>"。 */
internal fun plugin_home_tab_key(tab: home_tab_def): String = "$home_tab_plugin_prefix${tab.key}"

/** 取实际展示的插件标签:最多前 [home_tab_max_plugin_tabs] 个。 */
internal fun displayed_home_tabs(plugin_tabs: List<home_tab_def>): List<home_tab_def> =
    plugin_tabs.take(home_tab_max_plugin_tabs)

/** 把选中的标签 id 解析成有效标签:内置标签原样返回,插件标签只在展示列表里才有效,其余(含 null)回落到「项目」标签。 */
internal fun resolved_home_tab(selected: String?, plugin_tabs: List<home_tab_def>): String {
    if (selected == home_tab_key_projects || selected == home_tab_key_settings) {
        return selected
    }
    if (selected != null && selected.startsWith(home_tab_plugin_prefix)) {
        val key = selected.removePrefix(home_tab_plugin_prefix)
        if (displayed_home_tabs(plugin_tabs).any { it.key == key }) return selected
    }
    return home_tab_key_projects
}
