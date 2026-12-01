package com.jmwl.gostudio.pluginruntime

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

object plugin_manifest_parser {

    fun parse(json: String): plugin_manifest_v2 {
        val root = try {
            JSONObject(json)
        } catch (error: JSONException) {
            throw plugin_manifest_error("清单不是合法的 JSON 对象")
        }
        return plugin_manifest_v2(
            id = required_string(root, "id"),
            name = required_string(root, "name"),
            version = required_string(root, "version"),
            description = optional_string(root, "description"),
            author = optional_string(root, "author"),
            category = optional_string(root, "category"),
            min_app_version = optional_int(root, "min_app_version") ?: 0,
            api = optional_int(root, "api"),
            entry = optional_string(root, "entry"),
            load_at_startup = optional_boolean(root, "loadAtStartup") ?: false,
            activation_events = optional_string_list(root, "activationEvents"),
            permissions = optional_string_list(root, "permissions"),
            commands = object_array(root, "commands") { parse_command(it) },
            menus = object_array(root, "menus") { parse_menu(it) },
            views = object_array(root, "views") { parse_view(it) },
            tools = object_array(root, "tools") { parse_tool(it) },
            project_templates = object_array(root, "projectTemplates") { parse_project_template(it) },
            project_kinds = object_array(root, "projectKinds") { parse_project_kind(it) },
            languages = object_array(root, "languages") { parse_language(it) },
            toolchains = object_array(root, "toolchains") { parse_toolchain(it) },
            configurations = object_array(root, "configuration") { parse_configuration(it) },
            settings_pages = object_array(root, "settingsPages") { parse_settings_page(it) },
            assistant = optional_object(root, "assistant")?.let { parse_assistant(it) },
            home_tabs = object_array(root, "homeTabs") { parse_home_tab(it) },
            home_cards = object_array(root, "homeCards") { parse_home_card(it) },
            tutorials = object_array(root, "tutorials") { parse_tutorial(it) },
        )
    }

    private fun parse_command(json: JSONObject): manifest_command = manifest_command(
        id = required_string(json, "id"),
        title = required_string(json, "title"),
        icon = optional_string(json, "icon") ?: "",
    )

    private fun parse_menu(json: JSONObject): manifest_menu {
        val when_json = optional_object(json, "when")
        return manifest_menu(
            location = required_string(json, "location"),
            command = required_string(json, "command"),
            project_kind = when_json?.let { optional_string(it, "projectKind") },
            file_extensions = when_json?.let { optional_string_list(it, "fileExtensions") } ?: emptyList(),
            file_names = when_json?.let { optional_string_list(it, "fileNames") } ?: emptyList(),
        )
    }

    private fun parse_view(json: JSONObject): manifest_view = manifest_view(
        id = required_string(json, "id"),
        title = optional_string(json, "title") ?: "",
        icon = optional_string(json, "icon") ?: "",
        container = optional_string(json, "container") ?: "sheet",
    )

    private fun parse_tool(json: JSONObject): manifest_tool = manifest_tool(
        id = required_string(json, "id"),
        name = required_string(json, "name"),
        icon = optional_string(json, "icon") ?: "",
        description = optional_string(json, "description") ?: "",
        fields = object_array(json, "fields") { parse_form_field(it) },
        timeout_millis = optional_long(json, "timeoutMs") ?: 60000L,
        show_in = if (json.has("showIn") && !json.isNull("showIn")) string_array(json, "showIn") else null,
    )

    private fun parse_form_field(json: JSONObject): manifest_form_field = manifest_form_field(
        id = required_string(json, "id"),
        title = required_string(json, "title"),
        type = optional_string(json, "type") ?: "text",
        default = json_value_as_string(json.opt("default")),
        placeholder = optional_string(json, "placeholder"),
        required = optional_boolean(json, "required") ?: false,
        pattern = optional_string(json, "pattern"),
        options = object_array(json, "options") { parse_form_option(it) },
        auto = optional_string(json, "auto"),
    )

    private fun parse_form_option(json: JSONObject): manifest_form_option = manifest_form_option(
        value = required_string(json, "value"),
        label = optional_string(json, "label") ?: required_string(json, "value"),
    )

    private fun parse_project_template(json: JSONObject): manifest_project_template {
        val id = required_string(json, "id")
        return manifest_project_template(
            id = id,
            title = required_string(json, "title"),
            icon = optional_string(json, "icon") ?: "",
            description = optional_string(json, "description") ?: "",
            fields = object_array(json, "fields") { parse_form_field(it) },
            directory = optional_string(json, "directory"),
            after_create = optional_string_list(json, "afterCreate"),
            config = optional_string_map(json, "config", "projectTemplates[\"$id\"]"),
            project_name_field = optional_string(json, "projectNameField"),
        )
    }

    private fun parse_project_kind(json: JSONObject): manifest_project_kind {
        val actions_json = optional_object(json, "actions")
        val actions = buildMap {
            if (actions_json != null) {
                for (key in actions_json.keys()) {
                    val value = optional_string(actions_json, key)
                    if (value != null) put(key, value)
                }
            }
        }
        return manifest_project_kind(
            id = required_string(json, "id"),
            title = required_string(json, "title"),
            template = optional_string(json, "template"),
            icon = optional_string(json, "icon"),
            markers = optional_string_list(json, "markers"),
            actions = actions,
        )
    }

    private fun parse_language(json: JSONObject): manifest_language = manifest_language(
        id = required_string(json, "id"),
        name = required_string(json, "name"),
        extensions = optional_string_list(json, "extensions"),
        file_names = optional_string_list(json, "fileNames"),
        grammar = optional_string(json, "grammar"),
        configuration = optional_string(json, "configuration"),
        line_comment = optional_string(json, "lineComment"),
        block_comment = optional_string_list(json, "blockComment").takeIf { it.isNotEmpty() },
        lsp = optional_object(json, "lsp")?.let { lsp ->
            manifest_language_lsp(
                command = string_array(lsp, "command"),
                extensions = optional_string_list(lsp, "extensions"),
                initialization_options = json_value_as_string(lsp.opt("initializationOptions")),
                requires_toolchain = optional_string(lsp, "requiresToolchain"),
            )
        },
    )

    private fun parse_toolchain(json: JSONObject): manifest_toolchain {
        val id = required_string(json, "id")
        return manifest_toolchain(
            id = id,
            name = required_string(json, "name"),
            category = optional_string(json, "category") ?: "development",
            description = optional_string(json, "description") ?: "",
            version = optional_string(json, "version"),
            path = optional_string_list(json, "path"),
            env = optional_string_map(json, "env", "toolchains[\"$id\"]"),
            requires = optional_string_list(json, "requires"),
            detect = optional_object(json, "detect")?.let { detect ->
                manifest_toolchain_detect(
                    file = optional_string(detect, "file"),
                    command = optional_string_list(detect, "command").takeIf { it.isNotEmpty() },
                    output_pattern = optional_string(detect, "outputPattern"),
                )
            },
            install = optional_object(json, "install")?.let { parse_recipe(it) },
            uninstall = optional_object(json, "uninstall")?.let { parse_recipe(it) },
        )
    }

    private fun parse_recipe(json: JSONObject): toolchain_recipe {
        val type = optional_string(json, "type") ?: ""
        val target = optional_string(json, "target") ?: ""
        return when (type) {
            "archive" -> toolchain_recipe.archive(
                url = optional_string(json, "url"),
                mirrors = optional_string_list(json, "mirrors"),
                asset = optional_string(json, "asset"),
                sha256 = optional_string(json, "sha256"),
                strip_components = optional_int(json, "stripComponents") ?: 0,
                target = target,
            )
            "apk" -> toolchain_recipe.apk(packages = string_array(json, "packages"))
            "script" -> toolchain_recipe.script(command = required_string(json, "command"))
            "delete" -> toolchain_recipe.delete(target = target)
            else -> throw plugin_manifest_error("清单的 install/uninstall 配方类型不认识:$type")
        }
    }

    private fun parse_configuration(json: JSONObject): manifest_configuration = manifest_configuration(
        key = required_string(json, "key"),
        title = required_string(json, "title"),
        description = optional_string(json, "description") ?: "",
        type = optional_string(json, "type") ?: "string",
        default = json_value_as_any(json.opt("default")),
        options = object_array(json, "options") { parse_form_option(it) },
        scope = optional_string(json, "scope") ?: "plugin",
    )

    private fun parse_settings_page(json: JSONObject): manifest_settings_page = manifest_settings_page(
        id = required_string(json, "id"),
        title = required_string(json, "title"),
        view = required_string(json, "view"),
    )

    /** 解析清单的 assistant 节:open 必填,name/explain/fix/settings 可选。 */
    private fun parse_assistant(json: JSONObject) = manifest_assistant(
        name = optional_string(json, "name"),
        open = required_string(json, "open"),
        explain = optional_string(json, "explain"),
        fix = optional_string(json, "fix"),
        settings = optional_string(json, "settings"),
    )

    /** 解析清单 homeTabs 数组的一项:id、title、view 必填,icon 省略时为空串。 */
    private fun parse_home_tab(json: JSONObject) = manifest_home_tab(
        id = required_string(json, "id"),
        title = required_string(json, "title"),
        icon = optional_string(json, "icon") ?: "",
        view = required_string(json, "view"),
    )

    /** 解析清单 homeCards 数组的一项:id、title、command 必填,description 与 icon 省略时为空串。 */
    private fun parse_home_card(json: JSONObject) = manifest_home_card(
        id = required_string(json, "id"),
        title = required_string(json, "title"),
        description = optional_string(json, "description") ?: "",
        icon = optional_string(json, "icon") ?: "",
        command = required_string(json, "command"),
    )

    private fun parse_tutorial(json: JSONObject): manifest_tutorial = manifest_tutorial(
        id = required_string(json, "id"),
        title = required_string(json, "title"),
        summary = optional_string(json, "summary") ?: "",
        category = optional_string(json, "category")?.trim()?.takeIf { it.isNotEmpty() },
        lessons = object_array(json, "lessons") { lesson ->
            manifest_tutorial_lesson(
                id = required_string(lesson, "id"),
                title = required_string(lesson, "title"),
                file = required_string(lesson, "file"),
            )
        },
    )

    private fun required_string(json: JSONObject, key: String): String {
        if (!json.has(key) || json.isNull(key)) throw plugin_manifest_error("清单缺少 $key 字段")
        val value = json.opt(key)
        if (value !is String || value.isBlank()) throw plugin_manifest_error("清单的 $key 应为非空字符串")
        return value
    }

    private fun optional_string(json: JSONObject, key: String): String? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.opt(key)
        if (value !is String) throw plugin_manifest_error("清单的 $key 应为字符串")
        return value
    }

    private fun optional_int(json: JSONObject, key: String): Int? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.opt(key)
        if (value !is Number) throw plugin_manifest_error("清单的 $key 应为数字")
        return value.toInt()
    }

    private fun optional_long(json: JSONObject, key: String): Long? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.opt(key)
        if (value !is Number) throw plugin_manifest_error("清单的 $key 应为数字")
        return value.toLong()
    }

    private fun optional_boolean(json: JSONObject, key: String): Boolean? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.opt(key)
        if (value !is Boolean) throw plugin_manifest_error("清单的 $key 应为布尔值")
        return value
    }

    private fun optional_object(json: JSONObject, key: String): JSONObject? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.opt(key)
        if (value !is JSONObject) throw plugin_manifest_error("清单的 $key 应为对象")
        return value
    }

    private fun optional_string_list(json: JSONObject, key: String): List<String> {
        if (!json.has(key) || json.isNull(key)) return emptyList()
        return string_array(json, key)
    }

    private fun string_array(json: JSONObject, key: String): List<String> {
        val array = json.optJSONArray(key) ?: throw plugin_manifest_error("清单的 $key 应为字符串数组")
        return List(array.length()) { index ->
            val value = array.opt(index)
            if (value !is String) throw plugin_manifest_error("清单的 $key[$index] 应为字符串")
            value
        }
    }

    private fun optional_string_map(json: JSONObject, key: String, position: String): Map<String, String> {
        if (!json.has(key) || json.isNull(key)) return emptyMap()
        val value = json.opt(key)
        if (value !is JSONObject) throw plugin_manifest_error("清单的 $position.$key 应为对象")
        return buildMap {
            for (name in value.keys()) {
                val item = value.opt(name)
                if (item !is String) throw plugin_manifest_error("清单的 $position.$key[\"$name\"] 应为字符串")
                put(name, item)
            }
        }
    }

    private inline fun <T> object_array(json: JSONObject, key: String, parse: (JSONObject) -> T): List<T> {
        if (!json.has(key) || json.isNull(key)) return emptyList()
        val array = json.optJSONArray(key) ?: throw plugin_manifest_error("清单的 $key 应为数组")
        return List(array.length()) { index ->
            val item = array.opt(index)
            if (item !is JSONObject) throw plugin_manifest_error("清单的 $key[$index] 应为对象")
            parse(item)
        }
    }

    private fun json_value_as_string(value: Any?): String? = when (value) {
        null, JSONObject.NULL -> null
        is String -> value
        else -> value.toString()
    }

    private fun json_value_as_any(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject, is JSONArray -> value.toString()
        else -> value
    }
}

class plugin_manifest_error(message: String) : IllegalArgumentException(message)
