package com.jmwl.gostudio.pluginapi

import java.io.File

/** 其他已启用插件的只读列表:不含自己,也不含停用与不兼容的插件。 */
interface Peers {
    val installed: List<PeerPlugin>
}

/** 一个对等插件的信息;[skillsDir] 是插件包里的 skills/ 目录,没有时为 null。 */
data class PeerPlugin(
    val id: String,
    val name: String,
    val version: String,
    val dir: File,
    val skillsDir: File?
)
