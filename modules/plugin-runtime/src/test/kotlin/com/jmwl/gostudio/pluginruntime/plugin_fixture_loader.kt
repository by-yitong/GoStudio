package com.jmwl.gostudio.pluginruntime

import com.jmwl.gostudio.pluginruntime.fixtures.demo_plugin
import java.net.URLClassLoader

internal const val fixture_package = "com.jmwl.gostudio.pluginruntime.fixtures."

internal class fixture_class_loader(test_classes_url: java.net.URL, parent: ClassLoader) :
    URLClassLoader(arrayOf(test_classes_url), parent) {

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (name.startsWith(fixture_package)) {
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

internal fun fixture_loader(): ClassLoader {
    val probe = demo_plugin::class.java
    val location = probe.protectionDomain?.codeSource?.location
        ?: throw AssertionError("无法定位测试类目录")
    return fixture_class_loader(location, requireNotNull(probe.classLoader))
}

internal object test_fixture_code_loader : plugin_code_loader {
    override fun load(code_file: java.io.File, cache_dir: java.io.File): ClassLoader = fixture_loader()
}
