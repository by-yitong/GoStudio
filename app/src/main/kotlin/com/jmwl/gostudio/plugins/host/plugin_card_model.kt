package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.gostudio_application
import com.jmwl.gostudio.pluginapi.PluginApi
import com.jmwl.gostudio.pluginruntime.plugin_status
import com.jmwl.gostudio.plugins.plugin_broken_record
import com.jmwl.gostudio.plugins.plugin_install_source
import com.jmwl.gostudio.plugins.plugin_instance
import com.jmwl.gostudio.plugins.plugin_manager
import java.io.File

enum class plugin_card_state { ENABLED, DISABLED, BROKEN, INCOMPATIBLE }

fun plugin_card_state_of(enabled: Boolean, broken: Boolean, incompatible: Boolean): plugin_card_state = when {
    incompatible -> plugin_card_state.INCOMPATIBLE
    broken -> plugin_card_state.BROKEN
    enabled -> plugin_card_state.ENABLED
    else -> plugin_card_state.DISABLED
}

data class plugin_card_model(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val source: plugin_install_source,
    val enabled: Boolean,
    val broken: plugin_broken_record?,
    val incompatible: Boolean,
    val contributions: Map<String, Int>,
    val category: String = ""
) {
    val state: plugin_card_state
        get() = plugin_card_state_of(enabled, broken != null, incompatible)

    val builtin: Boolean get() = source == plugin_install_source.BUILTIN || category == "builtin"

    val source_label: String = when (source) {
        plugin_install_source.BUILTIN -> "内置"
        plugin_install_source.MARKET -> "市场"
        plugin_install_source.LOCAL -> "本地导入"
    }
}

data class plugin_contribution_counts(
    val commands: Int = 0,
    val views: Int = 0,
    val tools: Int = 0,
    val project_templates: Int = 0,
    val languages: Int = 0,
    val toolchains: Int = 0,
    val configurations: Int = 0,
    val skills: Int = 0,
    val tutorials: Int = 0
)

fun plugin_card_contributions(counts: plugin_contribution_counts): Map<String, Int> = buildMap {
    if (counts.commands > 0) put("命令", counts.commands)
    if (counts.views > 0) put("界面", counts.views)
    if (counts.tools > 0) put("工具", counts.tools)
    if (counts.project_templates > 0) put("项目模板", counts.project_templates)
    if (counts.languages > 0) put("语言", counts.languages)
    if (counts.toolchains > 0) put("工具链", counts.toolchains)
    if (counts.configurations > 0) put("设置项", counts.configurations)
    if (counts.skills > 0) put("AI 技能", counts.skills)
    if (counts.tutorials > 0) put("教程", counts.tutorials)
}

fun plugin_data_dir_of(plugin_id: String): File =
    File(File(gostudio_application.instance.filesDir, "home/gostudio/plugin-data"), plugin_id)

fun plugin_host_display_name(plugin_id: String): String =
    plugin_manager.all().firstOrNull { it.id == plugin_id }?.manifest?.name ?: plugin_id

object plugin_card_models {

    fun all(): List<plugin_card_model> = plugin_manager.all().map { instance -> of(instance) }

    fun of(instance: plugin_instance): plugin_card_model {
        val runtime_incompatible = runCatching {
            plugin_host.status_of(instance.id) == plugin_status.INCOMPATIBLE
        }.getOrDefault(false)
        return plugin_card_model(
            id = instance.id,
            name = instance.manifest.name,
            version = instance.manifest.version,
            author = instance.manifest.author,
            description = instance.manifest.description,
            source = plugin_manager.source_of(instance.id),
            enabled = instance.enabled,
            broken = plugin_manager.broken_of(instance.id),
            incompatible = !instance.compatible || runtime_incompatible,
            contributions = contributions_of(instance),
            category = instance.manifest.category
        )
    }

    private fun contributions_of(instance: plugin_instance): Map<String, Int> {
        val registry = runCatching { plugin_host.runtime.registry }.getOrNull()
        fun owner_count(fetch: () -> Int): Int = runCatching(fetch).getOrDefault(0)
        val registry_tools = registry?.let { owner_count { it.tools.value.count { def -> def.owner == instance.id } } } ?: 0
        return plugin_card_contributions(
            plugin_contribution_counts(
                commands = registry?.let { owner_count { it.commands.value.count { def -> def.owner == instance.id } } } ?: 0,
                views = registry?.let { owner_count { it.views.value.count { def -> def.owner == instance.id } } } ?: 0,
                tools = registry_tools,
                project_templates = registry?.let { owner_count { it.project_templates.value.count { def -> def.owner == instance.id } } } ?: 0,
                languages = registry?.let { owner_count { it.languages.value.count { def -> def.owner == instance.id } } } ?: 0,
                toolchains = registry?.let { owner_count { it.toolchains.value.count { def -> def.owner == instance.id } } } ?: 0,
                configurations = registry?.let { owner_count { it.configurations.value.count { def -> def.owner == instance.id } } } ?: 0,
                tutorials = registry?.let { owner_count { it.tutorials.value.count { def -> def.owner == instance.id } } } ?: 0,
                skills = plugin_skill_count(instance)
            )
        )
    }
}

fun plugin_skill_count(instance: plugin_instance): Int {
    val skills_dir = File(instance.dir, "skills")
    if (!skills_dir.isDirectory) return 0
    return skills_dir.listFiles()?.count { File(it, "SKILL.md").isFile } ?: 0
}

fun marketplace_entry_compatible(api: Int, min_app_version: Int, host_version_code: Int): Boolean =
    api <= PluginApi.LEVEL && min_app_version <= host_version_code

fun view_location_label(view: com.jmwl.gostudio.pluginruntime.view_def): String = when (view.container) {
    "sheet" -> "底部弹层"
    "page" -> "整页"
    "screen" -> "全屏页面"
    "editor.panel" -> "编辑器侧边页签"
    "editor.output" -> "编辑器输出区页签"
    "editor.side" -> "编辑器侧边面板"
    else -> view.container
}

fun permission_label(key: String): String = when (key.lowercase()) {
    "processes" -> "执行命令"
    "network" -> "访问网络"
    "files" -> "读写文件"
    "clipboard" -> "剪贴板"
    "ui" -> "显示界面"
    "floatingwindow" -> "悬浮窗"
    "installapk" -> "安装应用"
    "secrets" -> "加密保存密钥"
    "editor" -> "读取编辑器状态"
    "diagnostics" -> "读取错误诊断"
    else -> key
}

fun plugin_permission_text(permissions: List<String>): String {
    if (permissions.isEmpty()) {
        return "此插件在 App 内运行,拥有 App 的全部权限:读写你的项目文件、访问网络、执行命令。仅安装可信来源的插件。"
    }
    val names = permissions.map { permission_label(it) }
    return "此插件声明了以下能力:" + names.joinToString("、") + "。仅安装可信来源的插件。"
}
