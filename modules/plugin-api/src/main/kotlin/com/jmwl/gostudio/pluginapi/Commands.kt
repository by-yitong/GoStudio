package com.jmwl.gostudio.pluginapi

interface Commands {
    fun register(id: String, handler: suspend (CommandArgs) -> Unit)
}

data class CommandArgs(val project: ProjectHandle?, val file: String?, val params: Map<String, String>)
