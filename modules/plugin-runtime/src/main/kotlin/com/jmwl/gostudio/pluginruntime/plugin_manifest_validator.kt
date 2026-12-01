package com.jmwl.gostudio.pluginruntime

import com.jmwl.gostudio.pluginapi.PluginApi

object plugin_manifest_validator {

    private val version_pattern = Regex("^\\d+\\.\\d+\\.\\d+$")
    private val id_pattern = Regex("^[a-z0-9_-]+(\\.[a-z0-9_-]+)+$")
    private val local_id_pattern = Regex("^[a-z0-9][a-z0-9_-]*$")
    private val package_name_pattern = Regex("^[A-Za-z0-9][A-Za-z0-9._+-]*$")
    private val known_containers = setOf("sheet", "page", "screen", "editor.panel", "editor.output", "editor.side")
    private val known_locations = setOf("editor.more", "editor.toolbar", "fileTree.context", "project.actions", "tools.page", "settings.main")
    private val known_toolchain_categories = setOf("core", "languageServer", "development")
    private val known_field_types = setOf("text", "select", "boolean", "image")
    private val known_configuration_types = setOf("boolean", "string", "number", "select")
    private val known_configuration_scopes = setOf("plugin", "editor", "project")
    private val action_keys = setOf("run", "build", "preview", "pack", "design")
    private const val level_of_home_and_assistant = 2
    private const val level_of_tutorials = 3
    private const val level_of_tool_placement = 4
    private val known_tool_placements = setOf(tool_placements.TOOLBAR, tool_placements.MORE)
    private const val assistant_name_max = 20
    private const val max_home_tabs_per_plugin = 1
    private const val home_tab_title_max = 6
    private const val max_home_cards_per_plugin = 3
    private const val home_card_title_max = 12
    private const val home_card_description_max = 40
    private const val max_tutorials_per_plugin = 5
    private const val tutorial_title_max = 20

    fun validate(manifest: plugin_manifest_v2, all_template_ids: Set<String>): List<String> {
        val reasons = mutableListOf<String>()
        val api = manifest.api
        if (api == null) {
            reasons += "代码插件缺少 api 字段,请更新插件"
        } else if (api > PluginApi.LEVEL) {
            reasons += "插件需要插件接口等级 $api,当前 App 只支持 ${PluginApi.LEVEL},请更新 App"
        } else if (api <= 0) {
            reasons += "插件的 api 应为正整数,现在是 $api"
        }
        if (manifest.id == builtin_owner) {
            reasons += "插件 id 不能使用保留名「builtin」"
        }
        if (!id_pattern.matches(manifest.id)) {
            reasons += "插件 id「${manifest.id}」不是合法格式(应为点分小写,如 com.example.demo)"
        }
        if (manifest.entry == null) {
            reasons += "代码插件缺少 entry 字段,请更新插件"
        }
        if (!version_pattern.matches(manifest.version)) {
            reasons += "版本号「${manifest.version}」不是语义化版本(应为 x.y.z)"
        }
        for (id in duplicated_ids(manifest.commands.map { it.id })) {
            reasons += "命令 id「$id」重复"
        }
        for (id in duplicated_ids(manifest.views.map { it.id })) {
            reasons += "视图 id「$id」重复"
        }
        for (id in duplicated_ids(manifest.tools.map { it.id })) {
            reasons += "工具 id「$id」重复"
        }
        for (id in duplicated_ids(manifest.project_templates.map { it.id })) {
            reasons += "项目模板 id「$id」重复"
        }
        for (id in duplicated_ids(manifest.project_kinds.map { it.id })) {
            reasons += "项目类型 id「$id」重复"
        }
        for (id in duplicated_ids(manifest.languages.map { it.id })) {
            reasons += "语言 id「$id」重复"
        }
        for (id in duplicated_ids(manifest.toolchains.map { it.id })) {
            reasons += "工具链 id「$id」重复"
        }
        for (key in duplicated_ids(manifest.configurations.map { it.key })) {
            reasons += "设置项 key「$key」重复"
        }
        for (id in duplicated_ids(manifest.settings_pages.map { it.id })) {
            reasons += "设置页 id「$id」重复"
        }
        val command_ids = manifest.commands.map { it.id }.toSet()
        val view_ids = manifest.views.map { it.id }.toSet()
        val level2_ready = api != null && api >= level_of_home_and_assistant
        for (view in manifest.views) {
            if (view.container !in known_containers) {
                reasons += "视图「${view.id}」的 container「${view.container}」无法识别"
            } else if (view.container == "editor.side" && !level2_ready) {
                reasons += "视图「${view.id}」的 container「editor.side」需要 api ≥ $level_of_home_and_assistant"
            }
        }
        for (menu in manifest.menus) {
            if (menu.location !in known_locations) {
                reasons += "菜单的 location「${menu.location}」无法识别"
            }
            if (menu.command !in command_ids) {
                reasons += "菜单「${menu.location}」引用了不存在的命令「${menu.command}」"
            }
        }
        for (tool in manifest.tools) {
            if (tool.timeout_millis <= 0) {
                reasons += "工具「${tool.id}」的 timeoutMs 应大于 0"
            }
            for (reason in field_reasons_of("工具「${tool.id}」", tool.fields, allow_image = false)) {
                reasons += reason
            }
            tool.show_in?.let { show_in ->
                val name = "工具「${tool.id}」"
                if (api == null || api < level_of_tool_placement) reasons += "${name}的 showIn 需要 api ≥ $level_of_tool_placement"
                if (show_in.isEmpty()) reasons += "${name}的 showIn 不能为空"
                for (placement in show_in) {
                    if (placement !in known_tool_placements) reasons += "${name}的 showIn 取值「$placement」无法识别"
                }
            }
        }
        for (template in manifest.project_templates) {
            val owner = "项目模板「${template.id}」"
            for (reason in field_reasons_of(owner, template.fields, allow_image = true)) {
                reasons += reason
            }
            val field_ids = template.fields.map { it.id }.toSet()
            val name_field = template.project_name_field
            if (name_field != null) {
                val named = template.fields.firstOrNull { it.id == name_field }
                if (named == null) {
                    reasons += "${owner}的 projectNameField「$name_field」在 fields 里找不到"
                } else if (named.type != "text") {
                    reasons += "${owner}的 projectNameField「$name_field」只能是 text 类型的字段"
                }
            }
            for (field in template.fields) {
                val auto = field.auto
                if (auto != null) {
                    if (auto.isBlank() || template_form_rules.has_malformed_placeholder(auto)) {
                        reasons += "${owner}的字段「${field.id}」的 auto「$auto」不是合法的规则(应写成 {{<字段id>}} 或 {{slug:<字段id>}})"
                    }
                    for (reference in template_form_rules.references(auto)) {
                        if (reference !in field_ids) {
                            reasons += "${owner}的字段「${field.id}」的 auto 引用了不存在的字段「$reference」"
                        }
                    }
                }
                if (field.type == "image" && !template_form_rules.is_safe_relative_path(field.default)) {
                    reasons += "${owner}的图片字段「${field.id}」需要用 default 指定模板里的图片相对路径(如 icon.png)"
                }
            }
        }
        for (configuration in manifest.configurations) {
            if (configuration.type !in known_configuration_types) {
                reasons += "设置项「${configuration.key}」的 type「${configuration.type}」无法识别"
            }
            if (configuration.scope !in known_configuration_scopes) {
                reasons += "设置项「${configuration.key}」的 scope「${configuration.scope}」无法识别"
            }
        }
        for (kind in manifest.project_kinds) {
            for ((action, command) in kind.actions) {
                if (action !in action_keys) {
                    reasons += "项目类型「${kind.id}」的 actions 里有无法识别的动作「$action」"
                    continue
                }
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
        reasons += assistant_reasons_of(manifest.assistant, command_ids, level2_ready)
        reasons += home_tab_reasons_of(manifest, view_ids, level2_ready)
        reasons += home_card_reasons_of(manifest, command_ids, level2_ready)
        reasons += tutorial_reasons_of(manifest)
        for (toolchain in manifest.toolchains) {
            if (toolchain.category !in known_toolchain_categories) {
                reasons += "工具链「${toolchain.id}」的 category「${toolchain.category}」无法识别"
            }
            val detect = toolchain.detect
            if (detect != null) {
                val has_file = !detect.file.isNullOrBlank()
                val has_command = !detect.command.isNullOrEmpty()
                if (has_file == has_command) {
                    reasons += "工具链「${toolchain.id}」的 detect 必须在 file 与 command 里二选一"
                }
            }
            val install = toolchain.install
            if (install is toolchain_recipe.delete && install.target.isBlank()) {
                reasons += "工具链「${toolchain.id}」的 install 配方缺少 target"
            }
            if (install is toolchain_recipe.apk) {
                for (name in invalid_package_names_of(install.packages)) {
                    reasons += "工具链「${toolchain.id}」的 install 包名「$name」不是合法的 apk 包名"
                }
            }
            val uninstall = toolchain.uninstall
            if (uninstall is toolchain_recipe.delete && uninstall.target.isBlank()) {
                reasons += "工具链「${toolchain.id}」的 uninstall 配方缺少 target"
            }
            if (uninstall is toolchain_recipe.apk) {
                for (name in invalid_package_names_of(uninstall.packages)) {
                    reasons += "工具链「${toolchain.id}」的 uninstall 包名「$name」不是合法的 apk 包名"
                }
            }
        }
        return reasons
    }

    /** 校验一组表单字段:类型必须可识别(image 只允许出现在项目模板里)、pattern 必须是合法正则、auto 只支持 text 类型;返回问题描述列表。 */
    private fun field_reasons_of(owner: String, fields: List<manifest_form_field>, allow_image: Boolean): List<String> {
        val reasons = mutableListOf<String>()
        for (field in fields) {
            val type_known = field.type in known_field_types && (allow_image || field.type != "image")
            if (!type_known) {
                val hint = if (field.type == "image") "(图片字段只能用在 projectTemplates 里)" else ""
                reasons += "${owner}的字段「${field.id}」的 type「${field.type}」无法识别$hint"
            }
            val pattern = field.pattern
            if (pattern != null && runCatching { Regex(pattern) }.isFailure) {
                reasons += "${owner}的字段「${field.id}」的 pattern「$pattern」不是合法正则"
            }
            if (field.auto != null && field.type != "text") {
                reasons += "${owner}的字段「${field.id}」的 auto 只支持 text 类型"
            }
        }
        return reasons
    }

    /** 校验 assistant 声明:需要接口等级 2,name 非空白且不超过 20 字,open/explain/fix/settings 都必须引用已声明的命令;返回问题描述列表。 */
    private fun assistant_reasons_of(
        assistant: manifest_assistant?,
        command_ids: Set<String>,
        level2_ready: Boolean,
    ): List<String> {
        if (assistant == null) return emptyList()
        val reasons = mutableListOf<String>()
        if (!level2_ready) {
            reasons += "assistant 需要 api ≥ $level_of_home_and_assistant"
        }
        val name = assistant.name
        if (name != null) {
            if (name.isBlank()) reasons += "assistant 的 name 不能是空白"
            if (name.length > assistant_name_max) reasons += "assistant 的 name 最多 $assistant_name_max 个字"
        }
        if (assistant.open !in command_ids) {
            reasons += "assistant 的 open「${assistant.open}」引用了不存在的命令"
        }
        for ((field, command) in listOf("explain" to assistant.explain, "fix" to assistant.fix, "settings" to assistant.settings)) {
            if (command == null) continue
            if (command.isBlank()) {
                reasons += "assistant 的 $field 不能是空白(不提供就删掉这个字段)"
                continue
            }
            if (command !in command_ids) reasons += "assistant 的 $field「$command」引用了不存在的命令"
        }
        return reasons
    }

    /** 校验 homeTabs:需要接口等级 2,每个插件最多 1 个、id 不重复、title 不超 6 字,引用的视图必须存在且是 page 容器;返回问题描述列表。 */
    private fun tutorial_reasons_of(manifest: plugin_manifest_v2): List<String> {
        val tutorials = manifest.tutorials
        if (tutorials.isEmpty()) return emptyList()
        val reasons = mutableListOf<String>()
        val api = manifest.api
        if (api == null || api < level_of_tutorials) reasons += "tutorials 需要 api ≥ $level_of_tutorials"
        if (tutorials.size > max_tutorials_per_plugin) reasons += "tutorials 每个插件最多声明 $max_tutorials_per_plugin 个"
        for (id in duplicated_ids(tutorials.map { it.id })) reasons += "教程 id「$id」重复"
        for (tutorial in tutorials) {
            val name = "教程「${tutorial.id}」"
            if (!local_id_pattern.matches(tutorial.id)) reasons += name + "的 id 只能用小写字母、数字、短横线"
            if (tutorial.title.length > tutorial_title_max) reasons += name + "的 title 最多 $tutorial_title_max 个字"
            if (tutorial.lessons.isEmpty()) reasons += name + "至少要有一课"
            for (id in duplicated_ids(tutorial.lessons.map { it.id })) reasons += name + "里课程 id「$id」重复"
            for (lesson in tutorial.lessons) {
                val lesson_name = name + "的课程「${lesson.id}」"
                if (!local_id_pattern.matches(lesson.id)) reasons += lesson_name + "的 id 只能用小写字母、数字、短横线"
                val file = lesson.file
                if (file.isBlank() || file.startsWith("/") || file.startsWith("\\") || file.split('/', '\\').any { it == ".." }) {
                    reasons += lesson_name + "的 file 要是 assets 目录里的相对路径"
                } else if (!file.endsWith(".md", ignoreCase = true)) {
                    reasons += lesson_name + "的 file 要是 .md 文件"
                }
            }
        }
        return reasons
    }

    private fun home_tab_reasons_of(manifest: plugin_manifest_v2, view_ids: Set<String>, level2_ready: Boolean): List<String> {
        val tabs = manifest.home_tabs
        if (tabs.isEmpty()) return emptyList()
        val reasons = mutableListOf<String>()
        if (!level2_ready) reasons += "homeTabs 需要 api ≥ $level_of_home_and_assistant"
        if (tabs.size > max_home_tabs_per_plugin) reasons += "homeTabs 每个插件最多声明 $max_home_tabs_per_plugin 个"
        for (id in duplicated_ids(tabs.map { it.id })) reasons += "首页标签 id「$id」重复"
        for (tab in tabs) {
            if (tab.title.isBlank()) reasons += "首页标签「${tab.id}」的 title 不能是空白"
            if (tab.title.length > home_tab_title_max) reasons += "首页标签「${tab.id}」的 title 最多 $home_tab_title_max 个字"
            val view = manifest.views.firstOrNull { it.id == tab.view }
            if (view == null) {
                reasons += "首页标签「${tab.id}」引用了不存在的视图「${tab.view}」"
            } else if (view.container != "page") {
                reasons += "首页标签「${tab.id}」引用的视图「${tab.view}」必须是 page 容器"
            }
        }
        return reasons
    }

    /** 校验 homeCards:需要接口等级 2,每个插件最多 3 个、id 不重复、title 不超 12 字、description 不超 40 字,command 必须引用已声明的命令;返回问题描述列表。 */
    private fun home_card_reasons_of(manifest: plugin_manifest_v2, command_ids: Set<String>, level2_ready: Boolean): List<String> {
        val cards = manifest.home_cards
        if (cards.isEmpty()) return emptyList()
        val reasons = mutableListOf<String>()
        if (!level2_ready) reasons += "homeCards 需要 api ≥ $level_of_home_and_assistant"
        if (cards.size > max_home_cards_per_plugin) reasons += "homeCards 每个插件最多声明 $max_home_cards_per_plugin 个"
        for (id in duplicated_ids(cards.map { it.id })) reasons += "首页卡片 id「$id」重复"
        for (card in cards) {
            if (card.title.isBlank()) reasons += "首页卡片「${card.id}」的 title 不能是空白"
            if (card.title.length > home_card_title_max) reasons += "首页卡片「${card.id}」的 title 最多 $home_card_title_max 个字"
            if (card.description.length > home_card_description_max) {
                reasons += "首页卡片「${card.id}」的 description 最多 $home_card_description_max 个字"
            }
            if (card.command !in command_ids) {
                reasons += "首页卡片「${card.id}」引用了不存在的命令「${card.command}」"
            }
        }
        return reasons
    }

    private fun duplicated_ids(ids: List<String>): Set<String> {
        val seen = HashSet<String>()
        val duplicated = LinkedHashSet<String>()
        for (id in ids) {
            if (!seen.add(id)) duplicated += id
        }
        return duplicated
    }

    private fun invalid_package_names_of(packages: List<String>): List<String> =
        packages.filter { !package_name_pattern.matches(it) }
}
