package com.jmwl.gostudio.pluginapi

import java.io.File

/** 本插件和其他已启用插件在清单 `tutorials` 里声明的教程,需要清单 `"api": 3`。 */
interface Tutorials {
    val all: List<Tutorial>
}

/** 一个教程,在学习页里是一条课程轨道;[assets_dir] 是所属插件包的 assets 目录,课程的 [TutorialLesson.file] 相对于它。 */
data class Tutorial(
    val owner_id: String,
    val owner_name: String,
    val id: String,
    val title: String,
    val summary: String,
    val category: String,
    val lessons: List<TutorialLesson>,
    val assets_dir: File?
) {
    val key: String get() = "$owner_id/$id"
}

/** 教程里的一课,内容是插件自带的 Markdown 文件。 */
data class TutorialLesson(val id: String, val title: String, val file: String)
