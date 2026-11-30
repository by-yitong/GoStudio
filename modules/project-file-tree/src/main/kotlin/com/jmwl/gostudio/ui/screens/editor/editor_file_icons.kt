package com.jmwl.gostudio.ui.screens.editor

import com.jmwl.gostudio.project_file_tree.R

val file_icon_kinds = listOf(
    "go", "go_package", "go_work", "json", "yaml", "xml", "html", "css", "js", "typescript", "image", "svg", "audio", "video",
    "zip", "jar", "pdf", "sql", "db", "markdown", "text", "log", "shell", "bat", "toml", "ini", "editorconfig", "config", "git",
    "gradle", "kotlin", "java", "android", "dotenv", "csv", "binary", "key", "license", "c", "cpp", "python", "rust", "docker",
    "php", "swift", "lua", "cmake"
)

val folder_icon_kinds = listOf(
    "folder", "folder_type_src", "folder_type_images", "folder_type_test", "folder_type_git", "folder_type_android"
)

private val pale_on_light = setOf("js", "json", "yaml", "toml", "ini", "gradle", "db", "config", "rust")

private val exact_names = mapOf(
    "go.mod" to "go_package", "go.work" to "go_work", ".editorconfig" to "editorconfig",
    "makefile" to "text", "readme" to "text", "changelog" to "text", "dockerfile" to "docker"
)

private val license_names = setOf("license", "licence", "copying", "notice", "unlicense", "copyright", "authors", "contributors")

private val extensions = mapOf(
    "go" to "go", "sum" to "go", "work" to "go_work", "mod" to "go_package",
    "json" to "json", "jsonc" to "json", "json5" to "json", "webmanifest" to "json", "sarif" to "json",
    "yaml" to "yaml", "yml" to "yaml",
    "xml" to "xml", "xsd" to "xml", "xsl" to "xml", "plist" to "xml",
    "html" to "html", "htm" to "html", "xhtml" to "html",
    "css" to "css", "scss" to "css", "sass" to "css", "less" to "css",
    "js" to "js", "mjs" to "js", "cjs" to "js", "jsx" to "js",
    "ts" to "typescript", "mts" to "typescript", "cts" to "typescript", "tsx" to "typescript",
    "png" to "image", "jpg" to "image", "jpeg" to "image", "gif" to "image", "webp" to "image", "bmp" to "image",
    "ico" to "image", "tif" to "image", "tiff" to "image", "avif" to "image", "heic" to "image", "svg" to "svg",
    "mp3" to "audio", "wav" to "audio", "ogg" to "audio", "flac" to "audio", "aac" to "audio", "m4a" to "audio",
    "opus" to "audio", "mid" to "audio", "midi" to "audio",
    "mp4" to "video", "mkv" to "video", "mov" to "video", "avi" to "video", "webm" to "video", "3gp" to "video", "wmv" to "video",
    "zip" to "zip", "7z" to "zip", "rar" to "zip", "tar" to "zip", "gz" to "zip", "bz2" to "zip", "xz" to "zip",
    "tgz" to "zip", "cab" to "zip", "iso" to "zip",
    "jar" to "jar", "war" to "jar", "ear" to "jar",
    "pdf" to "pdf", "sql" to "sql", "db" to "db", "sqlite" to "db", "sqlite3" to "db", "db3" to "db",
    "md" to "markdown", "markdown" to "markdown", "mdx" to "markdown", "rst" to "markdown",
    "log" to "log", "txt" to "text", "text" to "text", "rtf" to "text", "nfo" to "text",
    "sh" to "shell", "bash" to "shell", "zsh" to "shell", "fish" to "shell", "ksh" to "shell",
    "bat" to "bat", "cmd" to "bat", "ps1" to "bat", "psm1" to "bat",
    "toml" to "toml", "ini" to "ini", "cfg" to "ini", "conf" to "ini", "properties" to "ini", "prefs" to "ini",
    "gradle" to "gradle", "kt" to "kotlin", "kts" to "kotlin", "java" to "java",
    "apk" to "android", "aab" to "android", "dex" to "android",
    "csv" to "csv", "tsv" to "csv",
    "bin" to "binary", "so" to "binary", "dll" to "binary", "exe" to "binary", "o" to "binary", "a" to "binary", "class" to "binary",
    "pem" to "key", "key" to "key", "crt" to "key", "cer" to "key", "jks" to "key", "keystore" to "key", "p12" to "key", "pfx" to "key",
    "c" to "c", "h" to "c", "cpp" to "cpp", "cc" to "cpp", "cxx" to "cpp", "hpp" to "cpp",
    "py" to "python", "rs" to "rust", "php" to "php", "swift" to "swift", "lua" to "lua", "cmake" to "cmake"
)

fun file_icon_key(name: String, dark: Boolean): String {
    val lower = name.lowercase()
    val kind = exact_names[lower] ?: when {
        lower.startsWith("dockerfile.") || lower.startsWith("docker-compose") -> "docker"
        lower == "cmakelists.txt" -> "cmake"
        lower.substringBefore('.') in license_names -> "license"
        lower.startsWith("license.") || lower.startsWith("licence.") -> "license"
        lower in setOf(".gitignore", ".gitattributes", ".gitmodules", ".gitkeep") -> "git"
        lower == ".env" || lower.startsWith(".env.") -> "dotenv"
        lower.startsWith('.') && !lower.removePrefix(".").contains('.') -> "config"
        else -> extensions[lower.substringAfterLast('.', "")] ?: "default_file"
    }
    return if (!dark && kind in pale_on_light) "light_$kind" else kind
}

fun folder_icon_key(name: String): String = when (name.lowercase()) {
    "src", "source", "sources" -> "folder_type_src"
    "images", "img", "image", "assets", "drawable", "res", "mipmap", "pictures", "media" -> "folder_type_images"
    "test", "tests", "androidtest", "unittests" -> "folder_type_test"
    ".git" -> "folder_type_git"
    "android" -> "folder_type_android"
    else -> "folder"
}

fun file_icon_res(key: String): Int = when (key) {
    "go" -> R.drawable.ic_file_type_go
    "go_package" -> R.drawable.ic_file_type_go_package
    "go_work" -> R.drawable.ic_file_type_go_work
    "json" -> R.drawable.ic_file_type_json
    "light_json" -> R.drawable.ic_file_type_light_json
    "yaml" -> R.drawable.ic_file_type_yaml
    "light_yaml" -> R.drawable.ic_file_type_light_yaml
    "xml" -> R.drawable.ic_file_type_xml
    "html" -> R.drawable.ic_file_type_html
    "css" -> R.drawable.ic_file_type_css
    "js" -> R.drawable.ic_file_type_js
    "light_js" -> R.drawable.ic_file_type_light_js
    "typescript" -> R.drawable.ic_file_type_typescript
    "image" -> R.drawable.ic_file_type_image
    "svg" -> R.drawable.ic_file_type_svg
    "audio" -> R.drawable.ic_file_type_audio
    "video" -> R.drawable.ic_file_type_video
    "zip" -> R.drawable.ic_file_type_zip
    "jar" -> R.drawable.ic_file_type_jar
    "pdf" -> R.drawable.ic_file_type_pdf
    "sql" -> R.drawable.ic_file_type_sql
    "db" -> R.drawable.ic_file_type_db
    "light_db" -> R.drawable.ic_file_type_light_db
    "markdown" -> R.drawable.ic_file_type_markdown
    "text" -> R.drawable.ic_file_type_text
    "log" -> R.drawable.ic_file_type_log
    "shell" -> R.drawable.ic_file_type_shell
    "bat" -> R.drawable.ic_file_type_bat
    "toml" -> R.drawable.ic_file_type_toml
    "light_toml" -> R.drawable.ic_file_type_light_toml
    "ini" -> R.drawable.ic_file_type_ini
    "light_ini" -> R.drawable.ic_file_type_light_ini
    "editorconfig" -> R.drawable.ic_file_type_editorconfig
    "config" -> R.drawable.ic_file_type_config
    "light_config" -> R.drawable.ic_file_type_light_config
    "git" -> R.drawable.ic_file_type_git
    "gradle" -> R.drawable.ic_file_type_gradle
    "light_gradle" -> R.drawable.ic_file_type_light_gradle
    "kotlin" -> R.drawable.ic_file_type_kotlin
    "java" -> R.drawable.ic_file_type_java
    "android" -> R.drawable.ic_file_type_android
    "dotenv" -> R.drawable.ic_file_type_dotenv
    "csv" -> R.drawable.ic_file_type_csv
    "binary" -> R.drawable.ic_file_type_binary
    "key" -> R.drawable.ic_file_type_key
    "license" -> R.drawable.ic_file_type_license
    "c" -> R.drawable.ic_file_type_c
    "cpp" -> R.drawable.ic_file_type_cpp
    "python" -> R.drawable.ic_file_type_python
    "rust" -> R.drawable.ic_file_type_rust
    "light_rust" -> R.drawable.ic_file_type_light_rust
    "docker" -> R.drawable.ic_file_type_docker
    "php" -> R.drawable.ic_file_type_php
    "swift" -> R.drawable.ic_file_type_swift
    "lua" -> R.drawable.ic_file_type_lua
    "cmake" -> R.drawable.ic_file_type_cmake
    else -> R.drawable.ic_default_file
}

fun folder_icon_res(key: String, expanded: Boolean): Int = when (key) {
    "folder_type_src" -> if (expanded) R.drawable.ic_folder_type_src_opened else R.drawable.ic_folder_type_src
    "folder_type_images" -> if (expanded) R.drawable.ic_folder_type_images_opened else R.drawable.ic_folder_type_images
    "folder_type_test" -> if (expanded) R.drawable.ic_folder_type_test_opened else R.drawable.ic_folder_type_test
    "folder_type_git" -> if (expanded) R.drawable.ic_folder_type_git_opened else R.drawable.ic_folder_type_git
    "folder_type_android" -> if (expanded) R.drawable.ic_folder_type_android_opened else R.drawable.ic_folder_type_android
    else -> if (expanded) R.drawable.ic_folder_opened else R.drawable.ic_folder
}

fun editor_file_icon_res(name: String, dark: Boolean): Int = file_icon_res(file_icon_key(name, dark))

fun editor_folder_icon_res(name: String, expanded: Boolean): Int = folder_icon_res(folder_icon_key(name), expanded)

