package com.jmwl.gostudio.pluginapi

interface Tools {
    fun register(id: String, handler: suspend (input: String, options: Map<String, String>) -> String)
}
