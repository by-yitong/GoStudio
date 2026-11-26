package com.jmwl.gostudio.pluginapi

interface Terminals {
    fun open(title: String, sessions: List<TerminalSpec>)
}

data class TerminalSpec(val command: String, val workingDir: String? = null, val env: Map<String, String> = emptyMap(), val title: String? = null)
