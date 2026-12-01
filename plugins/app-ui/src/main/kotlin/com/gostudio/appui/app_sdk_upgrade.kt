package com.gostudio.appui

import java.io.File

internal object sdk_upgrade {

    fun upgrade_if_needed(project_dir: File, template_sdk_dir: File): List<String> {
        if (!File(project_dir, "layout.xml").isFile) return emptyList()
        val changed_paths = mutableListOf<String>()
        val sdk_dir = File(project_dir, "gostudio")
        val sdk_file = File(sdk_dir, "gostudio.go")
        val root_mod = File(project_dir, "go.mod")
        val template_version = File(template_sdk_dir, "sdk_version.txt")
            .takeIf { it.isFile }?.readText()?.trim()
        val version_is_current = template_version == null ||
            File(sdk_dir, "sdk_version.txt").takeIf { it.isFile }?.readText()?.trim() == template_version
        val sdk_is_current = version_is_current &&
            sdk_file.isFile &&
            sdk_file.readText().contains("package appsdk") &&
            File(sdk_dir, "view.go").isFile &&
            File(sdk_dir, "image.go").isFile &&
            File(sdk_dir, "collection.go").isFile &&
            File(sdk_dir, "float.go").isFile &&
            File(sdk_dir, "netdns.go").isFile &&
            File(sdk_dir, "permission.go").isFile
        val mod_is_current = root_mod.isFile && root_mod.readText().contains(
            "replace gostudio/appsdk => ./gostudio"
        )
        if (sdk_is_current && mod_is_current) return emptyList()

        val previous_version = File(sdk_dir, "sdk_version.txt").takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull()
        if (previous_version != null && previous_version < EDGE_TO_EDGE_VERSION) {
            com.gostudio.appui.designer.layout_xml_files_in(project_dir).forEach { layout ->
                val updated = keep_clear_of_system_bars(layout.readText()) ?: return@forEach
                layout.writeText(updated)
                changed_paths += layout.absolutePath
            }
        }

        sdk_dir.mkdirs()
        template_sdk_dir.listFiles()?.filter { it.isFile }?.forEach { file ->
            file.copyTo(File(sdk_dir, file.name), overwrite = true)
            changed_paths += File(sdk_dir, file.name).absolutePath
        }

        if (root_mod.isFile) {
            val old_mod = root_mod.readText()
            val new_mod = old_mod
                .replace("require gostudio v0.0.0", "require gostudio/appsdk v0.0.0")
                .replace("replace gostudio => ./gostudio", "replace gostudio/appsdk => ./gostudio")
            if (new_mod != old_mod) {
                root_mod.writeText(new_mod)
                changed_paths += root_mod.absolutePath
            }
        }

        project_dir.walkTopDown()
            .filter {
                it.isFile && it.extension == "go" &&
                    it.absolutePath != sdk_file.absolutePath &&
                    !it.absolutePath.contains("/gostudio/") &&
                    !it.absolutePath.contains("/bin/") &&
                    !it.absolutePath.contains("/vendor/") &&
                    !it.absolutePath.contains("/.git/")
            }
            .forEach { file ->
                val old = file.readText()
                val updated = old
                    .replace("\"gostudio\"", "\"gostudio/appsdk\"")
                    .replace("gostudio.Start()", "appsdk.Start()")
                    .replace(Regex("""\bgostudio\."""), "appsdk.")
                if (updated != old) {
                    file.writeText(updated)
                    changed_paths += file.absolutePath
                }
            }
        return changed_paths
    }
}

private const val EDGE_TO_EDGE_VERSION = 9

internal fun keep_clear_of_system_bars(layout_text: String): String? {
    var tag_start = layout_text.indexOf('<')
    while (tag_start >= 0 && layout_text.getOrNull(tag_start + 1)?.isLetter() != true) {
        tag_start = layout_text.indexOf('<', tag_start + 1)
    }
    if (tag_start < 0) return null
    var quote = ' '
    var index = tag_start
    while (index < layout_text.length) {
        val character = layout_text[index]
        if (quote == ' ') {
            if (character == '"') quote = character
            if (character == '\u0027') quote = character
            if (character == '>') break
        } else if (character == quote) {
            quote = ' '
        }
        index++
    }
    if (index >= layout_text.length) return null
    val tag = layout_text.substring(tag_start, index)
    if (Regex("\\bfitsSystemWindows\\s*=").containsMatchIn(tag)) return null
    val insert_at = if (tag.endsWith("/")) index - 1 else index
    return layout_text.substring(0, insert_at) + " fitsSystemWindows=\"true\"" + layout_text.substring(insert_at)
}

