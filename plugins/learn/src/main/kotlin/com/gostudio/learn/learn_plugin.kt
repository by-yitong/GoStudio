package com.gostudio.learn

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.vector.ImageVector
import com.jmwl.gostudio.pluginapi.GostudioPlugin
import com.jmwl.gostudio.pluginapi.PluginContext

class learn_plugin : GostudioPlugin {

    private lateinit var services: PluginContext
    private lateinit var progress: learn_progress
    private lateinit var runner: learn_runner

    /** 插件入口:初始化进度存储与判题执行器,并把学习首页、路线页、课程页三个视图注册进宿主。 */
    override suspend fun onLoad(context: PluginContext) {
        services = context
        val catalog = learn_catalog(learn_content.tracks, plugin_tutorial_tracks(context.tutorials.all))
        progress = learn_progress(context.storage, catalog)
        runner = learn_runner(context.plugin.dataDir, context.processes, context.toolchains)
        val icons: (String) -> ImageVector? = { name -> context.ui.icon(name) }

        context.views.register("home") { scope ->
            CompositionLocalProvider(local_learn_icons provides icons) {
                learn_home_view(scope, context, progress, catalog)
            }
        }
        context.views.register("track") { scope ->
            CompositionLocalProvider(local_learn_icons provides icons) {
                learn_track_screen(scope, context, progress, catalog)
            }
        }
        context.views.register("lesson") { scope ->
            CompositionLocalProvider(local_learn_icons provides icons) {
                learn_player_screen(scope, context, progress, runner, catalog)
            }
        }
    }

    override suspend fun onUnload() {}
}
