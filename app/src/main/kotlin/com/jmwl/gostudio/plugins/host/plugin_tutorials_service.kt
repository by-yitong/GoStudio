package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.Tutorial
import com.jmwl.gostudio.pluginapi.TutorialLesson
import com.jmwl.gostudio.pluginapi.Tutorials
import com.jmwl.gostudio.pluginruntime.tutorial_def
import com.jmwl.gostudio.plugins.plugin_instance
import com.jmwl.gostudio.plugins.plugin_manager
import java.io.File

internal class plugin_tutorials_service : Tutorials {

    override val all: List<Tutorial>
        get() = runCatching { plugin_host.runtime.registry.tutorials.value }.getOrDefault(emptyList())
            .map { tutorial -> tutorial_api_of(tutorial) { owner -> plugin_manager.all().firstOrNull { it.id == owner } } }
}

/** 注册表里的教程转成插件接口里的 Tutorial:插件名和 assets 目录按所属插件在插件管理器里的记录补上,找不到记录时为空。 */
internal fun tutorial_api_of(tutorial: tutorial_def, lookup: (String) -> plugin_instance?): Tutorial {
    val instance = lookup(tutorial.owner)
    return Tutorial(
        owner_id = tutorial.owner,
        owner_name = instance?.manifest?.name ?: tutorial.owner,
        id = tutorial.id,
        title = tutorial.title,
        summary = tutorial.summary,
        category = tutorial.category ?: "",
        lessons = tutorial.lessons.map { TutorialLesson(it.id, it.title, it.file) },
        assets_dir = instance?.let { File(it.dir, "assets") }
    )
}
