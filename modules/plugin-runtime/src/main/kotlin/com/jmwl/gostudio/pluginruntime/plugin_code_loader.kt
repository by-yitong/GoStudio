package com.jmwl.gostudio.pluginruntime

import dalvik.system.DexClassLoader
import java.io.File

interface plugin_code_loader {
    fun load(code_file: File, cache_dir: File): ClassLoader
}

class dex_plugin_code_loader : plugin_code_loader {

    override fun load(code_file: File, cache_dir: File): ClassLoader {
        cache_dir.mkdirs()
        return DexClassLoader(code_file.absolutePath, cache_dir.absolutePath, null, javaClass.classLoader)
    }
}
