package com.jmwl.gostudio.runtime

import com.jmwl.gostudio.gostudio_application
import com.jmwl.gostudio.project.project_build_config
import com.jmwl.gostudio.project.project_manager
import com.jmwl.gostudio.toolchain.proot_manager
import com.jmwl.gostudio.toolchain.toolchain_manager
import java.io.File

/**
 * App 界面项目（layout.xml + Go 逻辑）的构建。
 *
 * 编辑器顶栏的运行键和可视化设计器顶栏的运行键走的是同一套：工具链检查、旧项目 SDK 升级、go build 命令，
 * 所以从哪里运行，构建出来的东西都一样。
 */
object app_ui_builder {

    /** 工具链缺什么（Go 没装之类）；返回空列表表示可以构建。 */
    fun missing_environment(project_dir: File): List<String> =
        toolchain_manager.project_environment(project_dir.absolutePath).missing

    /**
     * 旧项目 App SDK 缺新 API 或仍使用旧导入名时，自动升级并迁移。
     * 判定两层：文件存在性（老迁移）+ sdk_version.txt 版本号（模板改动递增，
     * 老项目没有版本文件或版本落后时重拷，让 page.go 等文件级新增 API 生效）。
     *
     * 返回改动过的文件路径（打开着的编辑器标签要跟着刷新）。
     */
    fun upgrade_runtime_sdk_if_needed(project_dir: File): List<String> {
        if (!File(project_dir, "layout.xml").isFile) return emptyList()
        val changed_paths = mutableListOf<String>()
        val sdk_dir = File(project_dir, "gostudio")
        val sdk_file = File(sdk_dir, "gostudio.go")
        val root_mod = File(project_dir, "go.mod")
        val template_version = runCatching {
            gostudio_application.instance.assets.open("templates/app-ui/gostudio/sdk_version.txt")
                .bufferedReader().use { it.readText().trim() }
        }.getOrNull()
        val version_is_current = template_version == null ||
            File(sdk_dir, "sdk_version.txt").takeIf { it.isFile }?.readText()?.trim() == template_version
        val sdk_is_current = version_is_current &&
            sdk_file.isFile &&
            sdk_file.readText().contains("package appsdk") &&
            File(sdk_dir, "view.go").isFile &&
            File(sdk_dir, "image.go").isFile &&
            File(sdk_dir, "collection.go").isFile &&
            File(sdk_dir, "float.go").isFile &&
            File(sdk_dir, "netdns.go").isFile
        val mod_is_current = root_mod.isFile && root_mod.readText().contains(
            "replace gostudio/appsdk => ./gostudio"
        )
        if (sdk_is_current && mod_is_current) return emptyList()

        sdk_dir.mkdirs()
        val asset_dir = "templates/app-ui/gostudio"
        gostudio_application.instance.assets.list(asset_dir)?.forEach { file_name ->
            gostudio_application.instance.assets.open("$asset_dir/$file_name").use { input ->
                File(sdk_dir, file_name).outputStream().use { output -> input.copyTo(output) }
                changed_paths += File(sdk_dir, file_name).absolutePath
            }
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

    /** 拼接 `go build` 命令：根据项目配置加入 -tags / -ldflags / -trimpath / -p / 调试符号。 */
    fun build_command(build: project_build_config): String {
        val parts = mutableListOf("go build")
        if (build.build_tags.isNotBlank()) parts.add("-tags ${shell_quote(build.build_tags)}")
        val ldflags = effective_build_ldflags(build)
        if (ldflags.isNotBlank()) parts.add("-ldflags ${shell_quote(ldflags)}")
        if (build.trimpath) parts.add("-trimpath")
        if (build.parallel_jobs > 0) parts.add("-p ${build.parallel_jobs}")
        if (build.build_type == "Debug") parts.add("-gcflags=\"all=-N -l\"")
        return parts.joinToString(" ")
    }

    /**
     * Release 构建默认补齐 -s -w（剥离符号表与 DWARF，运行行为不变，
     * 打包出的 APK 二进制约小 25~30%）；用户 ldflags 已写的不重复附加。
     */
    private fun effective_build_ldflags(build: project_build_config): String {
        val user = build.ldflags.trim()
        if (build.build_type != "Release") return user
        val tokens = user.split(Regex("\\s+")).filter { it.isNotBlank() }
        val extra = listOfNotNull(
            "-s".takeUnless { "-s" in tokens },
            "-w".takeUnless { "-w" in tokens }
        )
        return (listOf(user) + extra).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun shell_quote(value: String): String {
        if (value.isEmpty()) return "''"
        return "'" + value.replace("'", "'\\''") + "'"
    }

    /**
     * 构建项目，可执行文件写到 bin/<项目名>（运行界面找的就是这个文件）。
     *
     * @param on_log 每一行输出在主线程回调
     * @return 构建是否成功。协程被取消（用户按了停止）时原样抛出 CancellationException
     */
    suspend fun build(project_dir: File, on_log: (String) -> Unit): Boolean {
        val environment = toolchain_manager.project_environment(project_dir.absolutePath)
        val build = project_manager.read_project_build_config(project_dir.absolutePath)
        val bin_dir = File(project_dir, "bin")
        bin_dir.mkdirs()
        val output = File(bin_dir, project_dir.name).absolutePath
        return proot_manager.execute_command_with_environment(
            command = build_command(build) + " -o " + shell_quote(output) + " " + shell_quote(build.run_entry),
            working_dir = project_dir.absolutePath,
            extra_environment = environment.environment,
            on_log = on_log
        )
    }
}
