package com.gostudio.appui

import com.jmwl.gostudio.pluginapi.ProjectHandle
import com.jmwl.gostudio.pluginapi.Workspace
import java.io.File

private val supported_goos = setOf("linux", "darwin", "android", "windows", "freebsd")
private val supported_goarch = setOf("amd64", "arm64", "386", "arm")

internal const val HOST_BINARY_NAME = "app"

internal data class app_project_settings(
    val goos: String,
    val goarch: String,
    val build_type: String,
    val build_tags: String,
    val ldflags: String,
    val trimpath: Boolean,
    val parallel_jobs: Int,
    val run_entry: String,
    val app_name: String,
    val package_name: String,
    val version_name: String,
    val version_code: Int,
    val icon_path: String
)

internal fun read_app_project_settings(workspace: Workspace, project: ProjectHandle): app_project_settings {
    val config = workspace.config(project)
    fun text(key: String, default: String): String =
        (config[key] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: default
    fun number(key: String, default: Int): Int =
        (config[key] as? Number)?.toInt() ?: default
    fun flag(key: String): Boolean = config[key] as? Boolean ?: false
    return app_project_settings(
        goos = text("build.goos", "linux").takeIf { it in supported_goos } ?: "linux",
        goarch = text("build.goarch", "arm64").takeIf { it in supported_goarch } ?: "arm64",
        build_type = text("build.build_type", "Debug").takeIf { it == "Release" } ?: "Debug",
        build_tags = text("build.build_tags", ""),
        ldflags = text("build.ldflags", ""),
        trimpath = flag("build.trimpath"),
        parallel_jobs = number("build.parallel_jobs", 0).coerceIn(0, 8),
        run_entry = text("build.run_entry", "."),
        app_name = text("app.app_name", ""),
        package_name = text("app.package_name", ""),
        version_name = text("app.version_name", "1.0"),
        version_code = number("app.version_code", 1).coerceIn(1, 2_000_000_000),
        icon_path = text("app.icon_path", "icon.png")
    )
}

fun shell_quote(value: String): String {
    if (value.isEmpty()) return "''"
    return "'" + value.replace("'", "'\\''") + "'"
}

fun valid_android_package_name(name: String): Boolean {
    return Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$").matches(name.trim())
}

/** 决定打包用的 Android 包名:用户配置合法就用配置,否则按项目名生成 com.gs.<segment> 兜底(中文项目名也能出合法包名)。 */
internal fun effective_package_name(configured: String, project_name: String): String {
    val trimmed = configured.trim()
    if (valid_android_package_name(trimmed)) return trimmed
    val ascii = project_name.filter { it.code < 128 && (it.isLetterOrDigit() || it == '_') }.lowercase()
    val segment = when {
        ascii.isEmpty() -> "app"
        ascii[0].isDigit() || ascii[0] == '_' -> "app$ascii"
        else -> ascii
    }
    return "com.gs.$segment"
}

/** 项目内宿主二进制的固定位置:<项目根>/bin/app,构建输出与运行启动都用它,不再随项目目录名变化。 */
internal fun host_binary_file(project_root: File): File = File(File(project_root, "bin"), HOST_BINARY_NAME)

internal fun go_build_command(settings: app_project_settings): String {
    val parts = mutableListOf("go build")
    if (settings.build_tags.isNotBlank()) parts.add("-tags ${shell_quote(settings.build_tags)}")
    val ldflags = effective_build_ldflags(settings)
    if (ldflags.isNotBlank()) parts.add("-ldflags ${shell_quote(ldflags)}")
    if (settings.trimpath) parts.add("-trimpath")
    if (settings.parallel_jobs > 0) parts.add("-p ${settings.parallel_jobs}")
    if (settings.build_type == "Debug") parts.add("-gcflags=\"all=-N -l\"")
    return parts.joinToString(" ")
}

private fun effective_build_ldflags(settings: app_project_settings): String {
    val user = settings.ldflags.trim()
    if (settings.build_type != "Release") return user
    val tokens = user.split(Regex("\\s+")).filter { it.isNotBlank() }
    val extra = listOfNotNull(
        "-s".takeUnless { "-s" in tokens },
        "-w".takeUnless { "-w" in tokens }
    )
    return (listOf(user) + extra).filter { it.isNotBlank() }.joinToString(" ")
}

internal fun entry_file_of(project_root: File, settings: app_project_settings): File {
    val entry = File(project_root, settings.run_entry).canonicalFile
    return entry.takeIf { it.isFile } ?: File(project_root, "main.go").canonicalFile
}
