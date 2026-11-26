package com.jmwl.gostudio.pluginruntime

import com.jmwl.gostudio.pluginruntime.fixtures.demo_plugin
import java.io.File
import java.net.URLClassLoader

internal class fixture_class_loader(test_classes_url: java.net.URL, parent: ClassLoader, private val own_prefix: String) :
    URLClassLoader(arrayOf(test_classes_url), parent) {

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (name.startsWith(own_prefix)) {
            findLoadedClass(name)?.let { loaded ->
                if (resolve) resolveClass(loaded)
                return loaded
            }
            try {
                val resolved = findClass(name)
                if (resolve) resolveClass(resolved)
                return resolved
            } catch (not_found: ClassNotFoundException) {
            }
        }
        return super.loadClass(name, resolve)
    }
}

internal fun fixture_loader(entry_class_name: String): ClassLoader {
    val probe = demo_plugin::class.java
    val location = probe.protectionDomain?.codeSource?.location
        ?: throw AssertionError("无法定位测试类目录")
    val simple = entry_class_name.substringAfterLast('.')
    return fixture_class_loader(location, requireNotNull(probe.classLoader), "com.jmwl.gostudio.pluginruntime.fixtures.$simple")
}

internal class test_fixture_code_loader(private val entry_class_of: (String) -> String) : plugin_code_loader {
    override fun load(code_file: File, cache_dir: File): ClassLoader {
        val plugin_id = requireNotNull(code_file.parentFile?.name) { "无法从 code.jar 路径解析插件 id" }
        return fixture_loader(entry_class_of(plugin_id))
    }
}
