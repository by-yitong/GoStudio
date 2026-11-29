package com.gostudio.learn

import com.jmwl.gostudio.pluginapi.Storage

class fake_storage : Storage {

    private val values = LinkedHashMap<String, String>()

    override fun get(key: String): String? = values[key]

    override fun set(key: String, value: String) {
        values[key] = value
    }

    override fun remove(key: String) {
        values.remove(key)
    }

    override fun keys(): Set<String> = values.keys.toSet()
}
