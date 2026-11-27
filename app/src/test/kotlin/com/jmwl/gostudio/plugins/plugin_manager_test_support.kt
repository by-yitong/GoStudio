package com.jmwl.gostudio.plugins

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun set_plugin_manager_field(name: String, value: Any?) {
    val field = plugin_manager::class.java.getDeclaredField(name)
    field.isAccessible = true
    field.set(plugin_manager, value)
}

internal fun reset_plugin_manager(plugins_dir: File) {
    set_plugin_manager_field("plugins_dir", plugins_dir)
    set_plugin_manager_field("host_version_code", 999_999)
    set_plugin_manager_field("disabled_ids", mutableSetOf<String>())
    set_plugin_manager_field("enabled_ids", mutableSetOf<String>())
    set_plugin_manager_field("plugins", emptyList<plugin_instance>())
    set_plugin_manager_field("sources", HashMap<String, plugin_install_source>())
    set_plugin_manager_field("broken_records", HashMap<String, plugin_broken_record>())
    set_plugin_manager_field("released_records", HashMap<String, plugin_released_record>())
    plugin_manager.discover()
}

internal fun reload_plugin_manager_state() {
    val method = plugin_manager::class.java.getDeclaredMethod("load_state")
    method.isAccessible = true
    method.invoke(plugin_manager)
}

internal fun await_until(timeout_millis: Long = 10_000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeout_millis
    while (!condition()) {
        if (System.currentTimeMillis() > deadline) throw AssertionError("等待插件状态超时")
        Thread.sleep(10)
    }
}

internal fun dex_jar_bytes(contents: List<Byte> = listOf(1, 2, 3, 4)): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        zip.putNextEntry(ZipEntry("classes.dex"))
        zip.write(contents.toByteArray())
        zip.closeEntry()
    }
    return bytes.toByteArray()
}

internal fun plugin_zip(manifest_json: String, with_code_jar: Boolean = true): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        zip.putNextEntry(ZipEntry("manifest.json"))
        zip.write(manifest_json.toByteArray())
        zip.closeEntry()
        if (with_code_jar) {
            zip.putNextEntry(ZipEntry("code.jar"))
            zip.write(dex_jar_bytes())
            zip.closeEntry()
        }
    }
    return bytes.toByteArray()
}
