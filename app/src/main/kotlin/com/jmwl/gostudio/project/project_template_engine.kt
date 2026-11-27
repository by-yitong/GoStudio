package com.jmwl.gostudio.project

import com.jmwl.gostudio.pluginruntime.project_template_def
import kotlinx.coroutines.CancellationException
import java.io.File

data class template_render_result(val created_files: Int, val after_create_ok: Boolean, val message: String? = null)

object project_template_engine {

    const val project_name_field = "projectName"
    private const val max_text_render_bytes = 1024 * 1024
    private val placeholder_pattern = Regex("\\{\\{([A-Za-z0-9_]+)}}")

    fun render_values(project_name: String, def: project_template_def, field_values: Map<String, String>): Map<String, String> {
        val values = LinkedHashMap<String, String>()
        values[project_name_field] = project_name
        for (field in def.fields) {
            val provided = field_values[field.id]?.trim().orEmpty()
            values[field.id] = provided.ifBlank { field.default?.trim().orEmpty() }
        }
        return values
    }

    fun render_text(template: String, values: Map<String, String>): String =
        placeholder_pattern.replace(template) { match -> values[match.groupValues[1]] ?: match.value }

    fun validate_fields(def: project_template_def, values: Map<String, String>): Map<String, String> {
        val errors = LinkedHashMap<String, String>()
        for (field in def.fields) {
            val value = values[field.id].orEmpty()
            when (field.type) {
                "select" -> {
                    if (field.required && value.isBlank()) {
                        errors[field.id] = "「${field.title}」不能为空"
                    } else if (value.isNotBlank() && field.options.none { it.value == value }) {
                        errors[field.id] = "「${field.title}」的值不在选项内"
                    }
                }
                "boolean" -> {
                    if (value.isNotBlank() && value != "true" && value != "false") {
                        errors[field.id] = "「${field.title}」的值无效"
                    }
                }
                else -> {
                    val pattern = field.pattern
                    if (field.required && value.isBlank()) {
                        errors[field.id] = "「${field.title}」不能为空"
                    } else if (value.isNotBlank() && !pattern.isNullOrBlank() && !Regex(pattern).matches(value)) {
                        errors[field.id] = "「${field.title}」格式不正确"
                    }
                }
            }
        }
        return errors
    }

    suspend fun create(
        project_dir: File,
        def: project_template_def,
        values: Map<String, String>,
        factory: (suspend (File, Map<String, String>) -> Unit)?,
        log: (String) -> Unit,
        run_command: (suspend (command: String, working_dir: File, on_log: (String) -> Unit) -> Boolean)? = null
    ): template_render_result {
        val created_files = try {
            val directory = def.directory
            if (directory != null) {
                copy_template_directory(directory, project_dir, values, log)
            } else {
                val template_factory = factory ?: return template_render_result(0, false, "模板 ${def.id} 没有可用的生成方式")
                template_factory(project_dir, values)
                count_files(project_dir)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            return template_render_result(0, false, "生成项目文件失败: ${error.message}")
        }

        val command_runner = run_command ?: ::toolchain_command_runner
        for (command in def.after_create) {
            log("执行: $command")
            val ok = command_runner(command, project_dir, log)
            if (!ok) {
                return template_render_result(created_files, false, "初始化命令执行失败: $command")
            }
        }
        return template_render_result(created_files, true, null)
    }

    private fun copy_template_directory(source_dir: File, project_dir: File, values: Map<String, String>, log: (String) -> Unit): Int {
        if (!source_dir.isDirectory) {
            throw IllegalStateException("模板目录不存在: ${source_dir.name}")
        }
        var created = 0
        source_dir.walkTopDown().filter { it.isDirectory }.forEach { directory ->
            val relative = directory.relativeToOrNull(source_dir) ?: return@forEach
            val target_dir = File(project_dir, relative.path)
            if (!target_dir.exists() && !target_dir.mkdirs()) {
                throw IllegalStateException("无法创建目录 ${relative.path}")
            }
        }
        source_dir.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.relativeToOrNull(source_dir) ?: return@forEach
            val target = File(project_dir, render_text(relative.path.replace(File.separatorChar, '/'), values))
            target.parentFile?.mkdirs()
            if (is_renderable_text_file(file)) {
                target.writeText(render_text(file.readText(Charsets.UTF_8), values))
            } else {
                file.copyTo(target, overwrite = true)
            }
            created++
            log("写入 ${target.relativeToOrNull(project_dir)?.path ?: target.name}")
        }
        return created
    }

    private fun is_renderable_text_file(file: File): Boolean {
        if (file.length() > max_text_render_bytes) return false
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        if (bytes.isEmpty()) return true
        if (bytes.contains(0.toByte())) return false
        return runCatching { String(bytes, Charsets.UTF_8) }.isSuccess
    }

    private fun count_files(root: File): Int =
        root.walkTopDown().filter { it.isFile }.count()

    private suspend fun toolchain_command_runner(command: String, working_dir: File, log: (String) -> Unit): Boolean {
        val environment = com.jmwl.gostudio.toolchain.toolchain_manager.project_environment(working_dir.absolutePath)
        if (environment.missing.isNotEmpty()) {
            log("工具链缺失: ${environment.missing.joinToString("；")}")
            return false
        }
        return com.jmwl.gostudio.toolchain.proot_manager.execute_command_with_environment(
            command = command,
            working_dir = working_dir.absolutePath,
            extra_environment = environment.environment,
            on_log = log
        )
    }
}
