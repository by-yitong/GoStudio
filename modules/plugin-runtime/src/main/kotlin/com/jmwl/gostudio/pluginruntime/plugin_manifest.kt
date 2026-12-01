package com.jmwl.gostudio.pluginruntime

data class plugin_manifest_v2(
    val id: String,
    val name: String,
    val version: String,
    val description: String?,
    val author: String?,
    val category: String?,
    val min_app_version: Int,
    val api: Int?,
    val entry: String?,
    val load_at_startup: Boolean,
    val activation_events: List<String>,
    val permissions: List<String>,
    val commands: List<manifest_command>,
    val menus: List<manifest_menu>,
    val views: List<manifest_view>,
    val tools: List<manifest_tool>,
    val project_templates: List<manifest_project_template>,
    val project_kinds: List<manifest_project_kind>,
    val languages: List<manifest_language>,
    val toolchains: List<manifest_toolchain>,
    val configurations: List<manifest_configuration>,
    val settings_pages: List<manifest_settings_page>,
    val assistant: manifest_assistant? = null,
    val home_tabs: List<manifest_home_tab> = emptyList(),
    val home_cards: List<manifest_home_card> = emptyList(),
    val tutorials: List<manifest_tutorial> = emptyList(),
)

data class manifest_tutorial(
    val id: String,
    val title: String,
    val summary: String,
    val category: String?,
    val lessons: List<manifest_tutorial_lesson>,
)

data class manifest_tutorial_lesson(val id: String, val title: String, val file: String)

data class manifest_assistant(
    val name: String?,
    val open: String,
    val explain: String?,
    val fix: String?,
    val settings: String?,
)

data class manifest_home_tab(val id: String, val title: String, val icon: String, val view: String)

data class manifest_home_card(
    val id: String,
    val title: String,
    val description: String,
    val icon: String,
    val command: String,
)

data class manifest_command(val id: String, val title: String, val icon: String)

data class manifest_menu(
    val location: String,
    val command: String,
    val project_kind: String?,
    val file_extensions: List<String>,
    val file_names: List<String>,
)

data class manifest_view(val id: String, val title: String, val icon: String, val container: String)

data class manifest_form_option(val value: String, val label: String)

data class manifest_form_field(
    val id: String,
    val title: String,
    val type: String,
    val default: String?,
    val placeholder: String?,
    val required: Boolean,
    val pattern: String?,
    val options: List<manifest_form_option>,
    val auto: String? = null,
)

data class manifest_tool(
    val id: String,
    val name: String,
    val icon: String,
    val description: String,
    val fields: List<manifest_form_field>,
    val timeout_millis: Long,
    val show_in: List<String>? = null,
)

object tool_placements {
    const val TOOLBAR = "toolbar"
    const val MORE = "more"
}

val default_tool_show_in: List<String> = listOf(tool_placements.MORE)

data class manifest_project_template(
    val id: String,
    val title: String,
    val icon: String,
    val description: String,
    val fields: List<manifest_form_field>,
    val directory: String?,
    val after_create: List<String>,
    val config: Map<String, String>,
    val project_name_field: String? = null,
)

data class manifest_project_kind(
    val id: String,
    val title: String,
    val template: String?,
    val icon: String?,
    val markers: List<String>,
    val actions: Map<String, String>,
)

data class manifest_language_lsp(
    val command: List<String>,
    val extensions: List<String>?,
    val initialization_options: String?,
    val requires_toolchain: String?,
)

data class manifest_language(
    val id: String,
    val name: String,
    val extensions: List<String>,
    val file_names: List<String>,
    val grammar: String?,
    val configuration: String?,
    val line_comment: String?,
    val block_comment: List<String>?,
    val lsp: manifest_language_lsp?,
)

data class manifest_toolchain_detect(val file: String?, val command: List<String>?, val output_pattern: String?)

data class manifest_toolchain(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val version: String?,
    val path: List<String>,
    val env: Map<String, String>,
    val requires: List<String>,
    val detect: manifest_toolchain_detect?,
    val install: toolchain_recipe?,
    val uninstall: toolchain_recipe?,
)

data class manifest_configuration(
    val key: String,
    val title: String,
    val description: String,
    val type: String,
    val default: Any?,
    val options: List<manifest_form_option>,
    val scope: String,
)

data class manifest_settings_page(val id: String, val title: String, val view: String)
