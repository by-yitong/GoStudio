package com.jmwl.gostudio.project

import com.jmwl.gostudio.pluginruntime.project_template_def
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

data class template_render_result(
    val created_files: Int,
    val after_create_ok: Boolean,
    val message: String? = null,
    val generation_ok: Boolean = true
)

object project_template_engine {

    const val project_name_field = "projectName"
    private const val max_text_render_bytes = 1024 * 1024
    internal var after_create_timeout_millis = 10 * 60 * 1000L
    private val placeholder_pattern = Regex("\\{\\{([A-Za-z0-9_]+)\\}\\}")
    private val pattern_cache = ConcurrentHashMap<String, Regex?>()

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
                    } else if (value.isNotBlank() && !pattern.isNullOrBlank() &&
                        compiled_pattern(pattern)?.matches(value) == false
                    ) {
                        errors[field.id] = "「${field.title}」格式不正确"
                    }
                }
            }
        }
        return errors
    }

    private fun compiled_pattern(pattern: String): Regex? {
        pattern_cache[pattern]?.let { return it }
        val compiled = runCatching { Regex(pattern) }.getOrNull()
        if (compiled != null) {
            pattern_cache[pattern] = compiled
        }
        return compiled
    }

    suspend fun create(
        project_dir: File,
        def: project_template_def,
        values: Map<String, String>,
        factory: (suspend (File, Map<String, String>) -> Unit)?,
        log: (String) -> Unit,
        run_command: (suspend (command: String, working_dir: File, on_log: (String) -> Unit) -> Boolean)? = null,
        go_version: String? = null
    ): template_render_result {
        val (created_files, generation_error) = generate_files(project_dir, def, values, factory, log)
        if (generation_error != null) {
            return template_render_result(0, false, generation_error, generation_ok = false)
        }
        raise_go_directive(project_dir, go_version)?.let { version ->
            log("go.mod 的 Go 版本按已装工具链调整为 $version")
        }

        val command_runner = run_command ?: ::toolchain_command_runner
        for (command in def.after_create) {
            log("执行: $command")
            val ok = run_with_timeout { command_runner(command, project_dir, log) }
            if (ok != true) {
                return template_render_result(created_files, false, "初始化命令执行失败: $command")
            }
        }
        return template_render_result(created_files, true, null)
    }

    private suspend fun run_with_timeout(block: suspend () -> Boolean): Boolean {
        return try {
            withTimeout(after_create_timeout_millis) { block() }
        } catch (timeout: TimeoutCancellationException) {
            false
        }
    }

    private suspend fun generate_files(
        project_dir: File,
        def: project_template_def,
        values: Map<String, String>,
        factory: (suspend (File, Map<String, String>) -> Unit)?,
        log: (String) -> Unit
    ): Pair<Int, String?> {
        return try {
            val directory = def.directory
            if (directory != null) {
                copy_template_directory(directory, project_dir, values, log) to null
            } else {
                val template_factory = factory
                    ?: return 0 to "模板 ${def.id} 没有可用的生成方式"
                template_factory(project_dir, values)
                count_files(project_dir) to null
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            0 to "生成项目文件失败: ${error.message}"
        }
    }

    private fun copy_template_directory(source_dir: File, project_dir: File, values: Map<String, String>, log: (String) -> Unit): Int {
        if (!source_dir.isDirectory) {
            throw IllegalStateException("模板目录不存在: ${source_dir.name}")
        }
        val project_root = project_dir.canonicalFile
        val source_root = source_dir.canonicalFile
        var created = 0
        Files.walkFileTree(source_root.toPath(), object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (Files.isSymbolicLink(dir)) return FileVisitResult.SKIP_SUBTREE
                val relative = rendered_relative_path(source_root, dir, values) ?: return FileVisitResult.SKIP_SUBTREE
                if (relative.isNotEmpty()) {
                    target_within_project(project_root, relative).mkdirs()
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (Files.isSymbolicLink(file)) return FileVisitResult.CONTINUE
                val relative = rendered_relative_path(source_root, file, values) ?: return FileVisitResult.CONTINUE
                val target = target_within_project(project_root, relative)
                target.parentFile?.mkdirs()
                val text = renderable_text_of(file.toFile())
                if (text != null) {
                    target.writeText(render_text(text, values))
                } else {
                    Files.copy(file, target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
                created++
                log("写入 ${target.relativeToOrNull(project_dir)?.path ?: target.name}")
                return FileVisitResult.CONTINUE
            }
        })
        return created
    }

    private fun rendered_relative_path(source_root: File, path: Path, values: Map<String, String>): String? {
        val relative = source_root.toPath().relativize(path) ?: return null
        if (relative.toString().isEmpty()) return ""
        return relative.joinToString("/") { segment -> render_text(segment.toString(), values) }
    }

    private fun target_within_project(project_root: File, rendered_relative: String): File {
        val segments = rendered_relative.split('/').filter { it.isNotEmpty() && it != "." }
        require(segments.none { it == ".." }) { "模板路径越界: $rendered_relative" }
        var target = project_root
        for (segment in segments) target = File(target, segment)
        val canonical = target.canonicalFile
        require(canonical.path == project_root.path ||
            canonical.path.startsWith(project_root.path + File.separator)) {
            "模板路径越界: $rendered_relative"
        }
        return canonical
    }

    private fun renderable_text_of(file: File): String? {
        if (file.length() > max_text_render_bytes) return null
        val bytes = runCatching { Files.readAllBytes(file.toPath()) }.getOrNull() ?: return null
        if (bytes.isEmpty()) return ""
        if (bytes.contains(0.toByte())) return null
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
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
