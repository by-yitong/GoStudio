package com.gostudio.ai

import com.gostudio.ai.mcp.ai_mcp_manager
import com.gostudio.ai.skills.ai_skill_manager
import com.gostudio.ai.skills.load_builtin_skill_body
import com.gostudio.ai.skills.release_builtin_skills
import com.gostudio.ai.tools.ai_tool_registry
import com.gostudio.ai.tools.bash_tool
import com.gostudio.ai.tools.create_skill_tool
import com.gostudio.ai.tools.edit_tool
import com.gostudio.ai.tools.grep_tool
import com.gostudio.ai.tools.ls_tool
import com.gostudio.ai.tools.read_tool
import com.gostudio.ai.tools.write_tool
import com.jmwl.gostudio.pluginapi.Editor
import com.jmwl.gostudio.pluginapi.EditorSnapshot
import com.jmwl.gostudio.pluginapi.Peers
import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.Processes
import com.jmwl.gostudio.pluginapi.ProjectHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class ai_assistant_runtime(
    val settings: ai_settings_store,
    private val scope: CoroutineScope,
    private val editor: Editor,
    private val processes: Processes,
    private val peers: Peers,
    private val assets_skills_dir: File,
    private val home_dir: File
) {
    private val ai_root = File(home_dir, ".ai").apply { mkdirs() }
    private val agents = LinkedHashMap<String, ai_agent_loop>()
    private val session_choices = ConcurrentHashMap<String, ai_model_choice>()

    /** 记录某个 agent（按项目区分）本轮临时选择的模型；传 null 清除，回落到全局设置 */
    fun set_session_choice(agent_key: String, choice: ai_model_choice?) {
        if (choice == null) session_choices.remove(agent_key) else session_choices[agent_key] = choice
    }

    /** 查询某个 agent 本轮临时选择的模型；未选择过返回 null */
    fun session_choice_of(agent_key: String): ai_model_choice? = session_choices[agent_key]

    /** 取该 agent 生效的 AI 设置：有临时模型选择时覆盖全局设置的 provider/model/base_url/api_key */
    fun effective_ai_settings(agent_key: String): ai_settings_state {
        val base = settings.cached_ai_settings()
        val choice = session_choices[agent_key] ?: return base
        return base.copy(
            provider = choice.provider,
            model = choice.model,
            base_url = choice.base_url.ifBlank { base.base_url },
            api_key = choice.api_key.ifBlank { base.api_key }
        )
    }

    /** 项目 → agent 缓存键（项目根的规范路径）；无项目时返回全局键 */
    fun agent_key_for(project: ProjectHandle?): String =
        project?.let { handle ->
            runCatching { handle.root.canonicalPath }.getOrDefault(handle.root.absolutePath)
        } ?: GLOBAL_AGENT_KEY

    /** 全局提示词目录（~/.ai/prompts），跨项目共用 */
    fun global_prompts_dir(): File = File(ai_root, "prompts")

    /** 项目提示词目录（<项目>/.ai/prompts）；无项目时返回 null */
    fun project_prompts_dir(project: ProjectHandle?): File? =
        project?.root?.let { File(it, ".ai/prompts") }

    /** 取 MCP 配置态管理器：项目 agent 已建（含 server 进程能力）优先用它的，否则用只读配置的 */
    suspend fun mcp_settings_manager(project: ProjectHandle?): ai_mcp_manager {
        if (project != null) {
            return agent_for(project).mcp_manager_or_null() ?: mcp_config_manager(project.root)
        }
        return mcp_config_manager(null)
    }

    /** 取技能设置态管理器（全局 + 项目 + 其他插件技能目录），供设置页增删改技能 */
    fun skill_settings_manager(project: ProjectHandle?): ai_skill_manager {
        val global_skills_dir = File(ai_root, "skills")
        runCatching { release_builtin_skills(assets_skills_dir, global_skills_dir) }
        return ai_skill_manager(
            global_skills_dir,
            project?.root?.let { File(it, ".ai/skills") },
            plugin_skill_dirs_provider = { peers.installed.mapNotNull { it.skillsDir } }
        )
    }

    /** 只读写 MCP 配置的轻量管理器；不启动 server 进程（启动会抛错兜底） */
    private fun mcp_config_manager(project_dir: File?): ai_mcp_manager =
        ai_mcp_manager(
            project_dir = project_dir,
            home_dir = home_dir,
            scope = scope,
            start_server_process = { _, _ -> throw IllegalStateException("mcp_config_manager 不启动 server 进程") }
        )

    /** 取（或首次构建并缓存）项目/全局对应的 agent loop；双重检查加锁保证同 key 只建一个 */
    suspend fun agent_for(project: ProjectHandle?): ai_agent_loop {
        val key = agent_key_for(project)
        synchronized(agents) { agents[key]?.let { return it } }
        return withContext(Dispatchers.IO) {
            synchronized(agents) {
                agents[key] ?: (if (project != null) build_project_agent(project) else build_global_agent())
                    .also { agents[key] = it }
            }
        }
    }

    /** 停掉所有缓存的 agent 并清空会话级模型选择；插件卸载时调用 */
    fun shutdown() {
        synchronized(agents) {
            agents.values.forEach { it.shutdown() }
            agents.clear()
        }
        session_choices.clear()
    }

    /** 构建项目级 agent：注册全套文件/命令工具、技能、项目隔离的会话存储与可启 server 的 MCP 管理器 */
    private fun build_project_agent(project: ProjectHandle): ai_agent_loop {
        val project_root = project.root
        val global_skills_dir = File(ai_root, "skills")
        val global_prompts_dir = File(ai_root, "prompts")
        val sessions_dir = File(ai_root, "sessions")
        val project_skills_dir = File(project_root, ".ai/skills")
        val project_prompts_dir = File(project_root, ".ai/prompts")
        runCatching { release_builtin_skills(assets_skills_dir, global_skills_dir) }

        val registry = ai_tool_registry().apply {
            register(read_tool(project_root))
            register(edit_tool(project_root))
            register(grep_tool(project_root))
            register(ls_tool(project_root))
            register(write_tool(project_root))
            register(bash_tool(project_root) { spec -> processes.run(spec) })
        }

        val skill_manager = ai_skill_manager(
            global_skills_dir,
            project_skills_dir,
            plugin_skill_dirs_provider = { peers.installed.mapNotNull { it.skillsDir } }
        )
        registry.register(create_skill_tool(skill_manager))
        val input_processor = ai_input_processor(
            project_dir = project_root,
            skill_manager = skill_manager,
            global_prompts_dir = global_prompts_dir,
            project_prompts_dir = project_prompts_dir
        )
        // 会话按项目隔离：scope = p-<项目名>-<路径哈希>，历史列表只见本项目会话；
        // legacy_ids 让旧版以项目名平铺的会话文件迁移进本项目 scope
        val session_store = ai_session_store(
            sessions_dir,
            scope = ai_session_store.project_scope(project_root),
            legacy_ids = listOf(project.name)
        )
        val mcp_manager = ai_mcp_manager(
            project_dir = project_root,
            home_dir = home_dir,
            scope = scope,
            start_server_process = { argv, env ->
                processes.start(ProcessSpec(
                    command = quote_shell_command(argv),
                    workingDir = project_root.absolutePath,
                    env = env,
                    stdin = true
                ))
            }
        )
        val agent_key = agent_key_for(project)

        return ai_agent_loop(
            settings_provider = { effective_ai_settings(agent_key) },
            env_provider = {
                build_ai_environment_context(
                    project_root = project_root,
                    snapshot = editor.snapshot(),
                    builtin_skills_dir = assets_skills_dir
                )
            },
            tool_registry = registry,
            scope_launcher = { block -> scope.launch { block() } },
            input_processor = input_processor,
            session_store = session_store,
            session_id = project.name,
            skill_manager = skill_manager,
            mcp_manager = mcp_manager,
            file_change_notifier = ai_file_change_notifier(),
            steering_queue = ai_steering_queue()
        )
    }

    /** 构建无项目时的全局 agent：无文件工具、空环境上下文，仅保留技能与问答能力 */
    private fun build_global_agent(): ai_agent_loop {
        val global_skills_dir = File(ai_root, "skills")
        val global_prompts_dir = File(ai_root, "prompts")
        runCatching { release_builtin_skills(assets_skills_dir, global_skills_dir) }
        val skill_mgr = ai_skill_manager(
            global_skills_dir,
            null,
            plugin_skill_dirs_provider = { peers.installed.mapNotNull { it.skillsDir } }
        )
        val agent_key = agent_key_for(null)
        return ai_agent_loop(
            settings_provider = { effective_ai_settings(agent_key) },
            env_provider = { ai_environment_context() },
            tool_registry = ai_tool_registry(),
            scope_launcher = { block -> scope.launch { block() } },
            input_processor = ai_input_processor(
                project_dir = null,
                skill_manager = skill_mgr,
                global_prompts_dir = global_prompts_dir,
                project_prompts_dir = null
            ),
            session_store = ai_session_store(File(ai_root, "sessions")),
            session_id = "global",
            skill_manager = skill_mgr
        )
    }

    companion object {
        private const val GLOBAL_AGENT_KEY = "_global"
    }
}

/** 把参数列表单引号转义拼成一条 shell 命令串，供宿主进程启动器执行 */
internal fun quote_shell_command(argv: List<String>): String =
    argv.joinToString(" ") { arg -> "'" + arg.replace("'", "'\\''") + "'" }

/** 汇总项目环境上下文：项目名/当前文件/光标与选区、go.mod 内容、目录概览，app-ui 项目再注入布局方言教程 */
fun build_ai_environment_context(
    project_root: File,
    snapshot: EditorSnapshot?,
    builtin_skills_dir: File?
): ai_environment_context {
    return ai_environment_context(
        project_dir = project_root,
        project_name = project_root.name,
        current_file_path = snapshot?.file,
        current_file_name = snapshot?.file?.substringAfterLast('/'),
        cursor_line = snapshot?.line ?: 0,
        cursor_column = snapshot?.column ?: 0,
        selection = snapshot?.selection ?: "",
        go_mod_content = runCatching { File(project_root, "go.mod").takeIf { it.isFile }?.readText() }.getOrNull(),
        project_tree_overview = runCatching { collect_tree_overview(project_root) }.getOrNull(),
        // app-ui 项目（项目根含 layout.xml）：自动注入布局方言教程
        layout_guide = if (builtin_skills_dir != null && File(project_root, "layout.xml").isFile) {
            runCatching { load_builtin_skill_body(builtin_skills_dir, "layout-xml") }.getOrNull()
        } else null
    )
}
