package com.jmwl.gostudio.pluginruntime

import androidx.compose.runtime.Composable
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.UiScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

data class command_def(val owner: String, val id: String, val title: String, val icon: String) { val key: String get() = "$owner/$id" }
data class menu_context(val project_kind: String? = null, val file: String? = null)
data class view_def(val owner: String, val id: String, val title: String, val icon: String, val container: String) { val key: String get() = "$owner/$id" }
data class tool_def(val owner: String, val id: String, val name: String, val icon: String, val description: String,
                    val fields: List<form_field_def>, val timeout_millis: Long,
                    val show_in: List<String> = default_tool_show_in) { val key: String get() = "$owner/$id" }
data class project_template_def(val owner: String, val id: String, val title: String, val icon: String, val description: String,
                                val fields: List<form_field_def>, val directory: File?, val after_create: List<String>,
                                val config: Map<String, String>, val hidden: Boolean = false,
                                val project_name_field: String? = null) { val key: String get() = "$owner/$id" }
data class project_kind_def(val owner: String, val id: String, val title: String, val template: String?, val icon: String?,
                            val markers: List<String>, val actions: Map<String, String>)
data class language_def(val owner: String, val id: String, val name: String, val extensions: List<String>, val file_names: List<String>,
                        val grammar_path: String?, val configuration_path: String?,
                        val line_comment: String?, val block_comment: List<String>?, val lsp: lsp_spec?)
data class tutorial_def(val owner: String, val id: String, val title: String, val summary: String, val category: String?,
                        val lessons: List<tutorial_lesson_def>) { val key: String get() = "$owner/$id" }
data class tutorial_lesson_def(val id: String, val title: String, val file: String)
data class lsp_spec(val extensions: List<String>, val command_provider: () -> List<String>,
                    val initialization_options: String?, val requires_toolchain: String?)
data class toolchain_def(val id: String, val owner: String, val name: String, val category: String, val description: String,
                         val version: String?, val path: List<String>, val env: Map<String, String>, val requires: List<String>,
                         val detect: () -> String?, val install: (suspend (toolchain_log) -> Boolean)?,
                         val uninstall: (suspend (toolchain_log) -> Boolean)?,
                         val install_recipe: toolchain_recipe?, val uninstall_recipe: toolchain_recipe?,
                         val detect_recipe: toolchain_detect_recipe? = null)
sealed interface toolchain_detect_recipe {
    val file: String?
    val argv: List<String>
    val output_pattern: String
    data class guest_file(override val file: String) : toolchain_detect_recipe {
        override val argv: List<String> get() = emptyList()
        override val output_pattern: String get() = ""
    }
    data class guest_command(override val argv: List<String>, override val output_pattern: String) : toolchain_detect_recipe {
        override val file: String get() = ""
    }
}
sealed interface toolchain_recipe {
    val target: String
    data class archive(val url: String?, val mirrors: List<String>, val asset: String?, val sha256: String?,
                       val strip_components: Int, override val target: String) : toolchain_recipe
    data class apk(val packages: List<String>, override val target: String = "") : toolchain_recipe
    data class script(val command: String, override val target: String = "") : toolchain_recipe
    data class delete(override val target: String) : toolchain_recipe
}
interface toolchain_log {
    fun log(line: String)
    fun progress(percent: Int)
}
data class configuration_def(val owner: String, val key: String, val title: String, val description: String,
                             val type: String, val default: Any?, val options: List<form_field_option>, val scope: String)
data class form_field_def(val id: String, val title: String, val type: String, val default: String?, val placeholder: String?,
                          val required: Boolean, val pattern: String?, val options: List<form_field_option>,
                          val auto: String? = null)
data class form_field_option(val value: String, val label: String)

data class settings_page_def(val owner: String, val id: String, val title: String, val view: String)
/** AI 助手扩展点定义:open 打开助手面板,explain/fix/settings 是可选命令,均引用本插件已注册的命令 id。 */
data class assistant_def(val owner: String, val name: String, val open: String, val explain: String?,
                          val fix: String?, val settings: String?)
/** 首页标签扩展点定义;[key] 是 "owner/id" 形式的唯一标识。 */
data class home_tab_def(val owner: String, val id: String, val title: String, val icon: String, val view: String) {
    val key: String get() = "$owner/$id"
}
/** 首页卡片扩展点定义:点击卡片触发 command 命令;[key] 是 "owner/id" 形式的唯一标识。 */
data class home_card_def(val owner: String, val id: String, val title: String, val description: String,
                          val icon: String, val command: String) {
    val key: String get() = "$owner/$id"
}

internal data class registered_menu(
    val location: String,
    val command: String,
    val project_kind: String?,
    val file_extensions: List<String>,
    val file_names: List<String>,
    val visible: () -> Boolean = { true },
)

internal class registry_publication(val owner: String, val owner_name: String) {
    val commands = mutableListOf<command_def>()
    val menus = mutableListOf<registered_menu>()
    val views = mutableListOf<view_def>()
    val tools = mutableListOf<tool_def>()
    val project_templates = mutableListOf<project_template_def>()
    val project_kinds = mutableListOf<project_kind_def>()
    val languages = mutableListOf<language_def>()
    val toolchains = mutableListOf<toolchain_def>()
    val configurations = mutableListOf<configuration_def>()
    val settings_pages = mutableListOf<settings_page_def>()
    val assistant = mutableListOf<assistant_def>()
    val home_tabs = mutableListOf<home_tab_def>()
    val home_cards = mutableListOf<home_card_def>()
    val tutorials = mutableListOf<tutorial_def>()
}

class builtin_contribution_builder internal constructor(private val owner: String) {
    internal val commands = mutableListOf<command_def>()
    internal val menus = mutableListOf<registered_menu>()
    internal val views = mutableListOf<view_def>()
    internal val tools = mutableListOf<tool_def>()
    internal val project_templates = mutableListOf<project_template_def>()
    internal val template_factories = mutableMapOf<String, suspend (File, Map<String, String>) -> Unit>()
    internal val project_kinds = mutableListOf<project_kind_def>()
    internal val languages = mutableListOf<language_def>()
    internal val toolchains = mutableListOf<toolchain_def>()
    internal val configurations = mutableListOf<configuration_def>()
    internal val settings_pages = mutableListOf<settings_page_def>()
    internal val command_handlers = mutableMapOf<String, suspend (CommandArgs) -> Unit>()
    internal val view_contents = mutableMapOf<String, @Composable (UiScope) -> Unit>()
    internal val tool_handlers = mutableMapOf<String, suspend (String, Map<String, String>) -> String>()

    fun command(id: String, title: String, icon: String, handler: suspend (CommandArgs) -> Unit) {
        commands += command_def(owner, id, title, icon)
        command_handlers[id] = handler
    }

    fun menu(location: String, command: String, project_kind: String? = null,
             file_extensions: List<String> = emptyList(), file_names: List<String> = emptyList(),
             visible: () -> Boolean = { true }) {
        menus += registered_menu(location, command, project_kind, file_extensions, file_names, visible)
    }

    fun view(id: String, title: String, icon: String, container: String, content: @Composable (UiScope) -> Unit) {
        views += view_def(owner, id, title, icon, container)
        view_contents[id] = content
    }

    fun tool(id: String, name: String, icon: String, description: String, fields: List<form_field_def> = emptyList(),
             timeout_millis: Long = 60000, handler: suspend (String, Map<String, String>) -> String) {
        tools += tool_def(owner, id, name, icon, description, fields, timeout_millis)
        tool_handlers[id] = handler
    }

    fun project_template(id: String, title: String, icon: String, description: String, fields: List<form_field_def> = emptyList(),
                         after_create: List<String> = emptyList(), config: Map<String, String> = emptyMap(),
                         hidden: Boolean = false, factory: suspend (File, Map<String, String>) -> Unit) {
        project_templates += project_template_def(owner, id, title, icon, description, fields, null, after_create, config, hidden)
        template_factories[id] = factory
    }

    fun project_kind(id: String, title: String, template: String?, icon: String?, markers: List<String> = emptyList(),
                     actions: Map<String, String> = emptyMap()) {
        project_kinds += project_kind_def(owner, id, title, template, icon, markers, actions)
    }

    fun language(id: String, name: String, extensions: List<String>, file_names: List<String> = emptyList(),
                 grammar_path: String?, configuration_path: String?, line_comment: String?, block_comment: List<String>?,
                 lsp: lsp_spec? = null) {
        languages += language_def(owner, id, name, extensions, file_names, grammar_path, configuration_path,
            line_comment, block_comment, lsp)
    }

    fun toolchain(id: String, name: String, category: String, description: String, version: String?,
                  path: List<String> = emptyList(), env: Map<String, String> = emptyMap(), requires: List<String> = emptyList(),
                  detect: () -> String?, install: (suspend (toolchain_log) -> Boolean)? = null,
                  uninstall: (suspend (toolchain_log) -> Boolean)? = null,
                  install_recipe: toolchain_recipe? = null, uninstall_recipe: toolchain_recipe? = null,
                  detect_recipe: toolchain_detect_recipe? = null) {
        toolchains += toolchain_def(id, owner, name, category, description, version, path, env, requires,
            detect, install, uninstall, install_recipe, uninstall_recipe, detect_recipe)
    }

    fun configuration(key: String, title: String, description: String, type: String, default: Any?,
                      options: List<form_field_option> = emptyList(), scope: String = "plugin") {
        configurations += configuration_def(owner, key, title, description, type, default, options, scope)
    }

    fun settings_page(id: String, title: String, view: String) {
        settings_pages += settings_page_def(owner, id, title, view)
    }
}

class extension_registry {

    private val lock = Any()
    private val buckets = LinkedHashMap<String, owner_bucket>()

    private val _commands = MutableStateFlow<List<command_def>>(emptyList())
    val commands: StateFlow<List<command_def>> get() = _commands
    private val _views = MutableStateFlow<List<view_def>>(emptyList())
    val views: StateFlow<List<view_def>> get() = _views
    private val _tools = MutableStateFlow<List<tool_def>>(emptyList())
    val tools: StateFlow<List<tool_def>> get() = _tools
    private val _project_templates = MutableStateFlow<List<project_template_def>>(emptyList())
    val project_templates: StateFlow<List<project_template_def>> get() = _project_templates
    private val _project_kinds = MutableStateFlow<List<project_kind_def>>(emptyList())
    val project_kinds: StateFlow<List<project_kind_def>> get() = _project_kinds
    private val _languages = MutableStateFlow<List<language_def>>(emptyList())
    val languages: StateFlow<List<language_def>> get() = _languages
    private val _toolchains = MutableStateFlow<List<toolchain_def>>(emptyList())
    val toolchains: StateFlow<List<toolchain_def>> get() = _toolchains
    private val _configurations = MutableStateFlow<List<configuration_def>>(emptyList())
    val configurations: StateFlow<List<configuration_def>> get() = _configurations
    private val _settings_pages = MutableStateFlow<List<settings_page_def>>(emptyList())
    val settings_pages: StateFlow<List<settings_page_def>> get() = _settings_pages
    private val _assistants = MutableStateFlow<List<assistant_def>>(emptyList())
    val assistants: StateFlow<List<assistant_def>> get() = _assistants
    private val _home_tabs = MutableStateFlow<List<home_tab_def>>(emptyList())
    val home_tabs: StateFlow<List<home_tab_def>> get() = _home_tabs
    private val _home_cards = MutableStateFlow<List<home_card_def>>(emptyList())
    val home_cards: StateFlow<List<home_card_def>> get() = _home_cards
    private val _tutorials = MutableStateFlow<List<tutorial_def>>(emptyList())
    val tutorials: StateFlow<List<tutorial_def>> get() = _tutorials

    fun menu(location: String, context: menu_context): List<command_def> {
        val candidates = synchronized(lock) {
            val matched = mutableListOf<Pair<command_def, () -> Boolean>>()
            for (bucket in sorted_buckets()) {
                for (menu in bucket.menus) {
                    if (menu.location != location) continue
                    if (!menu_matches(menu, context)) continue
                    val command = bucket.commands.firstOrNull { it.id == menu.command } ?: continue
                    matched += command to menu.visible
                }
            }
            matched
        }
        return candidates.filter { it.second() }.map { it.first }
    }

    fun add_builtin(owner: String, build: builtin_contribution_builder.() -> Unit) {
        val builder = builtin_contribution_builder(owner).apply(build)
        synchronized(lock) {
            val previous = buckets[owner]?.takeIf { it.is_builtin }
            val bucket = owner_bucket(owner, owner, is_builtin = true)
            if (previous != null) {
                bucket.merge_with(previous, builder)
            } else {
                bucket.fill_from(builder)
            }
            buckets[owner] = bucket
            refresh()
        }
    }

    fun remove_builtin(owner: String) {
        remove(owner)
    }

    fun builtin_command_handler(key: String): (suspend (CommandArgs) -> Unit)? =
        builtin_lookup(key)?.command_handlers?.get(key.substringAfter('/'))

    fun builtin_view_content(key: String): (@Composable (UiScope) -> Unit)? =
        builtin_lookup(key)?.view_contents?.get(key.substringAfter('/'))

    fun builtin_template_factory(key: String): (suspend (File, Map<String, String>) -> Unit)? =
        builtin_lookup(key)?.template_factories?.get(key.substringAfter('/'))

    fun builtin_tool_handler(key: String): (suspend (String, Map<String, String>) -> String)? =
        builtin_lookup(key)?.tool_handlers?.get(key.substringAfter('/'))

    internal fun publish(publication: registry_publication) {
        val bucket = owner_bucket(publication.owner, publication.owner_name, is_builtin = false)
        bucket.commands += publication.commands
        bucket.menus += publication.menus
        bucket.views += publication.views
        bucket.tools += publication.tools
        bucket.project_templates += publication.project_templates
        bucket.project_kinds += publication.project_kinds
        bucket.languages += publication.languages
        bucket.toolchains += publication.toolchains
        bucket.configurations += publication.configurations
        bucket.settings_pages += publication.settings_pages
        bucket.assistant = publication.assistant.firstOrNull()
        bucket.home_tabs += publication.home_tabs
        bucket.home_cards += publication.home_cards
        bucket.tutorials += publication.tutorials
        synchronized(lock) {
            buckets[publication.owner] = bucket
            refresh()
        }
    }

    internal fun remove(owner: String) {
        synchronized(lock) {
            if (buckets.remove(owner) != null) refresh()
        }
    }

    private fun builtin_lookup(key: String): owner_bucket? {
        val owner = key.substringBefore('/', missingDelimiterValue = "")
        if (owner.isEmpty()) return null
        return synchronized(lock) { buckets[owner]?.takeIf { it.is_builtin } }
    }

    private fun sorted_buckets(): List<owner_bucket> = buckets.values.sortedWith(
        compareBy<owner_bucket> { !it.is_builtin }.thenBy { it.name }.thenBy { it.owner }
    )

    private fun refresh() {
        val ordered = sorted_buckets()
        _commands.value = ordered.flatMap { it.commands }
        _views.value = ordered.flatMap { it.views }
        _tools.value = ordered.flatMap { it.tools }
        _project_templates.value = ordered.flatMap { it.project_templates }
        _project_kinds.value = ordered.flatMap { it.project_kinds }
        _languages.value = ordered.flatMap { it.languages }
        _toolchains.value = ordered.flatMap { it.toolchains }.distinctBy { it.id }
        _configurations.value = ordered.flatMap { it.configurations }
        _settings_pages.value = ordered.flatMap { it.settings_pages }
        _assistants.value = ordered.mapNotNull { it.assistant }
        _home_tabs.value = ordered.flatMap { it.home_tabs }
        _home_cards.value = ordered.flatMap { it.home_cards }
        _tutorials.value = ordered.flatMap { it.tutorials }
    }

    private fun menu_matches(menu: registered_menu, context: menu_context): Boolean {
        if (menu.project_kind != null && context.project_kind != menu.project_kind) return false
        if (menu.file_extensions.isNotEmpty()) {
            val extension = file_extension_of(context.file) ?: return false
            if (menu.file_extensions.none { it.equals(extension, ignoreCase = true) }) return false
        }
        if (menu.file_names.isNotEmpty()) {
            val name = file_name_of(context.file) ?: return false
            if (name !in menu.file_names) return false
        }
        return true
    }
}

private class owner_bucket(val owner: String, val name: String, val is_builtin: Boolean) {
    val commands = mutableListOf<command_def>()
    val menus = mutableListOf<registered_menu>()
    val views = mutableListOf<view_def>()
    val tools = mutableListOf<tool_def>()
    val project_templates = mutableListOf<project_template_def>()
    val template_factories = mutableMapOf<String, suspend (File, Map<String, String>) -> Unit>()
    val project_kinds = mutableListOf<project_kind_def>()
    val languages = mutableListOf<language_def>()
    val toolchains = mutableListOf<toolchain_def>()
    val configurations = mutableListOf<configuration_def>()
    val settings_pages = mutableListOf<settings_page_def>()
    var assistant: assistant_def? = null
    val home_tabs = mutableListOf<home_tab_def>()
    val home_cards = mutableListOf<home_card_def>()
    val tutorials = mutableListOf<tutorial_def>()
    val command_handlers = mutableMapOf<String, suspend (CommandArgs) -> Unit>()
    val view_contents = mutableMapOf<String, @Composable (UiScope) -> Unit>()
    val tool_handlers = mutableMapOf<String, suspend (String, Map<String, String>) -> String>()

    fun fill_from(builder: builtin_contribution_builder) {
        commands += builder.commands
        menus += builder.menus
        views += builder.views
        tools += builder.tools
        project_templates += builder.project_templates
        template_factories += builder.template_factories
        project_kinds += builder.project_kinds
        languages += builder.languages
        toolchains += builder.toolchains
        configurations += builder.configurations
        settings_pages += builder.settings_pages
        command_handlers += builder.command_handlers
        view_contents += builder.view_contents
        tool_handlers += builder.tool_handlers
    }

    fun merge_with(previous: owner_bucket, builder: builtin_contribution_builder) {
        menus += merge_menus(previous.menus, builder.menus)
        commands += merge_by_id(previous.commands, builder.commands) { it.id }
        command_handlers.putAll(previous.command_handlers)
        command_handlers.putAll(builder.command_handlers)
        views += merge_by_id(previous.views, builder.views) { it.id }
        view_contents.putAll(previous.view_contents)
        view_contents.putAll(builder.view_contents)
        tools += merge_by_id(previous.tools, builder.tools) { it.id }
        tool_handlers.putAll(previous.tool_handlers)
        tool_handlers.putAll(builder.tool_handlers)
        project_templates += merge_by_id(previous.project_templates, builder.project_templates) { it.id }
        template_factories.putAll(previous.template_factories)
        template_factories.putAll(builder.template_factories)
        project_kinds += merge_by_id(previous.project_kinds, builder.project_kinds) { it.id }
        languages += merge_by_id(previous.languages, builder.languages) { it.id }
        toolchains += merge_by_id(previous.toolchains, builder.toolchains) { it.id }
        configurations += merge_by_id(previous.configurations, builder.configurations) { it.key }
        settings_pages += merge_by_id(previous.settings_pages, builder.settings_pages) { it.id }
    }

    private fun merge_menus(previous: List<registered_menu>, incoming: List<registered_menu>): List<registered_menu> {
        val result = previous.toMutableList()
        for (menu in incoming) {
            val index = result.indexOfFirst { menu_key_of(it) == menu_key_of(menu) }
            if (index >= 0) result[index] = menu else result += menu
        }
        return result
    }

    private fun menu_key_of(menu: registered_menu): String =
        "${menu.location}|${menu.command}|${menu.project_kind}|${menu.file_extensions}|${menu.file_names}"

    private fun <T> merge_by_id(existing: List<T>, incoming: List<T>, id_of: (T) -> String): List<T> {
        val result = existing.toMutableList()
        for (item in incoming) {
            val index = result.indexOfFirst { id_of(it) == id_of(item) }
            if (index >= 0) result[index] = item else result += item
        }
        return result
    }
}

private fun file_extension_of(file: String?): String? {
    if (file.isNullOrBlank()) return null
    val name = file_name_of(file) ?: return null
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return null
    return name.substring(dot)
}

private fun file_name_of(file: String?): String? {
    if (file.isNullOrBlank()) return null
    return file.substringAfterLast('/').substringAfterLast('\\').takeIf { it.isNotEmpty() }
}
