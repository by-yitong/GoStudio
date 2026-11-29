package com.jmwl.gostudio.pluginapi

/** 本插件专属的加密键值存储:值只能是字符串,其他插件读不到,插件升级数据保留、卸载即删。 */
interface Secrets {
    operator fun get(key: String): String?
    fun set(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}
