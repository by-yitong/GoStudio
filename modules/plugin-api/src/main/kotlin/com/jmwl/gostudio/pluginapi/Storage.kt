package com.jmwl.gostudio.pluginapi

interface Storage {
    operator fun get(key: String): String?
    fun set(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}
