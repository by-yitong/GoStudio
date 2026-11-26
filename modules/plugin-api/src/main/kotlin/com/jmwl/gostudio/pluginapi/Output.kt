package com.jmwl.gostudio.pluginapi

interface OutputSink {
    fun log(line: String)
    fun error(line: String)
}

interface Output {
    fun channel(name: String): OutputSink
}
