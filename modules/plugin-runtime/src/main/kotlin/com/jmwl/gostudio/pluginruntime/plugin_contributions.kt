package com.jmwl.gostudio.pluginruntime

import java.io.File

internal fun registry_publication_of(source: plugin_source, manifest: plugin_manifest_v2): registry_publication {
    val publication = registry_publication(owner = manifest.id, owner_name = source.name)
    for (command in manifest.commands) {
        publication.commands += command_def(manifest.id, command.id, command.title, command.icon)
    }
    for (menu in manifest.menus) {
        publication.menus += registered_menu(menu.location, menu.command, menu.project_kind,
            menu.file_extensions, menu.file_names)
    }
    for (view in manifest.views) {
        publication.views += view_def(manifest.id, view.id, view.title, view.icon, view.container)
    }
    for (tool in manifest.tools) {
        publication.tools += tool_def(manifest.id, tool.id, tool.name, tool.icon, tool.description,
            tool.fields.map { form_field_def_of(it) }, tool.timeout_millis, tool.show_in ?: default_tool_show_in)
    }
    for (template in manifest.project_templates) {
        publication.project_templates += project_template_def(manifest.id, template.id, template.title, template.icon,
            template.description, template.fields.map { form_field_def_of(it) },
            template.directory?.let { File(source.dir, it) }, template.after_create, template.config,
            project_name_field = template.project_name_field)
    }
    for (kind in manifest.project_kinds) {
        publication.project_kinds += project_kind_def(manifest.id, kind.id, kind.title, kind.template, kind.icon,
            kind.markers, kind.actions)
    }
    for (language in manifest.languages) {
        publication.languages += language_def(manifest.id, language.id, language.name, language.extensions,
            language.file_names, language.grammar, language.configuration, language.line_comment,
            language.block_comment, language.lsp?.let { lsp_spec_of(it, language.extensions) })
    }
    for (tutorial in manifest.tutorials) {
        publication.tutorials += tutorial_def(manifest.id, tutorial.id, tutorial.title, tutorial.summary, tutorial.category,
            tutorial.lessons.map { tutorial_lesson_def(it.id, it.title, it.file) })
    }
    for (toolchain in manifest.toolchains) {
        publication.toolchains += toolchain_def(toolchain.id, manifest.id, toolchain.name, toolchain.category,
            toolchain.description, toolchain.version, toolchain.path, toolchain.env, toolchain.requires,
            detect = { null },
            install = null,
            uninstall = null,
            install_recipe = toolchain.install,
            uninstall_recipe = toolchain.uninstall,
            detect_recipe = toolchain.detect?.let { detect ->
                if (detect.file != null) {
                    toolchain_detect_recipe.guest_file(detect.file)
                } else {
                    toolchain_detect_recipe.guest_command(detect.command ?: emptyList(), detect.output_pattern ?: "")
                }
            })
    }
    for (configuration in manifest.configurations) {
        publication.configurations += configuration_def(manifest.id, configuration.key, configuration.title,
            configuration.description, configuration.type, configuration.default,
            configuration.options.map { form_field_option(it.value, it.label) }, configuration.scope)
    }
    for (page in manifest.settings_pages) {
        publication.settings_pages += settings_page_def(manifest.id, page.id, page.title, page.view)
    }
    manifest.assistant?.let { assistant ->
        publication.assistant += assistant_def(
            owner = manifest.id,
            name = assistant.name ?: source.name,
            open = assistant.open,
            explain = assistant.explain,
            fix = assistant.fix,
            settings = assistant.settings,
        )
    }
    for (tab in manifest.home_tabs) {
        publication.home_tabs += home_tab_def(manifest.id, tab.id, tab.title, tab.icon, tab.view)
    }
    for (card in manifest.home_cards) {
        publication.home_cards += home_card_def(manifest.id, card.id, card.title, card.description, card.icon, card.command)
    }
    return publication
}

private fun form_field_def_of(field: manifest_form_field): form_field_def =
    form_field_def(field.id, field.title, field.type, field.default, field.placeholder, field.required,
        field.pattern, field.options.map { form_field_option(it.value, it.label) }, field.auto)

private fun lsp_spec_of(lsp: manifest_language_lsp, fallback_extensions: List<String>): lsp_spec =
    lsp_spec(lsp.extensions ?: fallback_extensions, { lsp.command }, lsp.initialization_options,
        lsp.requires_toolchain)
