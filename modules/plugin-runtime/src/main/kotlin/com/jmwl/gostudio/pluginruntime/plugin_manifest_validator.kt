package com.jmwl.gostudio.pluginruntime

import com.jmwl.gostudio.pluginapi.PluginApi

object plugin_manifest_validator {

    private val version_pattern = Regex("^\\d+\\.\\d+\\.\\d+$")

    fun validate(manifest: plugin_manifest_v2, all_template_ids: Set<String>): List<String> {
        val reasons = mutableListOf<String>()
        val api = manifest.api
        if (api == null) {
            reasons += "代码插件缺少 api 字段,请更新插件"
        } else if (api > PluginApi.LEVEL) {
            reasons += "插件需要插件接口等级 $api,当前 App 只支持 ${PluginApi.LEVEL},请更新 App"
        }
        if (manifest.entry == null) {
            reasons += "代码插件缺少 entry 字段,请更新插件"
        }
        if (!version_pattern.matches(manifest.version)) {
            reasons += "版本号「${manifest.version}」不是语义化版本(应为 x.y.z)"
        }
        val command_ids = manifest.commands.map { it.id }.toSet()
        val view_ids = manifest.views.map { it.id }.toSet()
        for (menu in manifest.menus) {
            if (menu.command !in command_ids) {
                reasons += "菜单「${menu.location}」引用了不存在的命令「${menu.command}」"
            }
        }
        for (kind in manifest.project_kinds) {
            for ((action, command) in kind.actions) {
                if (command !in command_ids) {
                    reasons += "项目类型「${kind.id}」的动作「$action」引用了不存在的命令「$command」"
                }
            }
            val template = kind.template
            if (!template.isNullOrBlank() && template !in all_template_ids) {
                reasons += "项目类型「${kind.id}」的模板「$template」不存在"
            }
        }
        for (page in manifest.settings_pages) {
            if (page.view !in view_ids) {
                reasons += "设置页「${page.id}」引用了不存在的视图「${page.view}」"
            }
        }
        return reasons
    }
}
