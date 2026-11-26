package com.jmwl.gostudio.pluginapi

interface PluginLogger {
    fun i(message: String)
    fun w(message: String)
    fun e(message: String, error: Throwable? = null)
}
