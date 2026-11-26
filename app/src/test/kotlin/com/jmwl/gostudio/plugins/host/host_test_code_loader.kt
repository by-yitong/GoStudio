package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginruntime.plugin_code_loader
import com.jmwl.gostudio.plugins.host.fixtures.host_test_plugin
import java.io.File
import java.net.URL
import java.net.URLClassLoader

internal const val host_test_entry_class = "com.jmwl.gostudio.plugins.host.fixtures.host_test_plugin"

internal class host_test_code_loader : plugin_code_loader {

    override fun load(code_file: File, cache_dir: File): ClassLoader {
        val probe = host_test_plugin::class.java
        val location = probe.protectionDomain?.codeSource?.location
            ?: throw AssertionError("无法定位测试类目录")
        return host_test_class_loader(
            classes_url = location,
            parent = requireNotNull(probe.classLoader) { "测试类加载器缺失" },
            own_prefix = "com.jmwl.gostudio.plugins.host.fixtures.host_test_plugin"
        )
    }
}

private class host_test_class_loader(
    classes_url: URL,
    parent: ClassLoader,
    private val own_prefix: String
) : URLClassLoader(arrayOf(classes_url), parent) {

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
