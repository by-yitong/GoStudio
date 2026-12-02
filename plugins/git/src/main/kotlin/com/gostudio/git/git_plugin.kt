package com.gostudio.git

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.vector.ImageVector
import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.ProcessSpec
import java.io.File

class git_plugin : GostudioPlugin {

    private lateinit var services: PluginContext
    private lateinit var auth: git_auth_manager
    private lateinit var manager: git_manager
    private lateinit var history: git_history_manager
    private lateinit var refs: git_ref_manager
    private lateinit var clone_flow: git_clone_flow

    /** 插件入口:组装凭据存取、git 执行器与克隆流程,并把面板、历史、设置、克隆四个视图与两个命令注册进宿主。 */
    override suspend fun onLoad(context: PluginContext) {
        services = context
        val store = git_secret_store(context.secrets)
        auth = git_auth_manager(
            store = store,
            credential_files = git_credential_files(
                auth_root = File(context.plugin.dataDir, ".git-auth"),
                guest_path_of = { host_path -> context.processes.guestPath(host_path) },
                run_in_container = { command ->
                    context.processes.run(
                        ProcessSpec(command = command, timeoutMillis = 15_000L)
                    ).exitCode == 0
                }
            )
        )
        manager = git_manager(
            executor = { command, working_dir, env, timeout_ms ->
                val result = context.processes.run(
                    ProcessSpec(
                        command = command,
                        workingDir = working_dir,
                        env = env,
                        timeoutMillis = timeout_ms
                    )
                )
                git_execution(
                    ok = !result.timedOut && result.exitCode == 0,
                    output = result.stdout + "\n" + result.stderr
                )
            },
            auth = auth,
            log = { ok, message ->
                if (ok) {
                    context.logger.i(message)
                } else {
                    context.logger.e(message)
                    context.output.channel(git_output_channel).error(message)
                }
            }
        )
        history = git_history_manager(
            git = manager,
            log_w = { message -> context.logger.e(message) }
        )
        refs = git_ref_manager(manager)
        clone_flow = git_clone_flow(
            runner = git_process_stream_executor(context.processes),
            auth = auth,
            is_git_available = { manager.is_git_available() }
        )
        val icons: (String) -> ImageVector? = { name -> context.ui.icon(name) }

        context.views.register("panel") { scope ->
            CompositionLocalProvider(local_git_icons provides icons) {
                git_panel_view(scope, context, manager, history)
            }
        }
        context.views.register("history") { scope ->
            CompositionLocalProvider(local_git_icons provides icons) {
                git_history_page_view(scope, context, manager, history, refs)
            }
        }
        context.views.register("settings") { scope ->
            CompositionLocalProvider(local_git_icons provides icons) {
                git_settings_view(scope, context, auth, manager)
            }
        }
        context.views.register("clone") { scope ->
            CompositionLocalProvider(local_git_icons provides icons) {
                git_clone_view(scope, context, clone_flow)
            }
        }
        context.commands.register("clone") { _ ->
            context.ui.openSheet("clone", title = "克隆 Git 项目")
        }
        context.commands.register("open-history") { _ ->
            context.ui.openSide("history")
        }
    }

    override suspend fun onUnload() {}
}
