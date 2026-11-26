package com.jmwl.gostudio.pluginapi

interface Clipboard {
    fun read(): String?
    fun write(text: String)
}
