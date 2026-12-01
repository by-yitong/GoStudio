package com.jmwl.gostudio.project

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.io.File

internal val project_config_lock = Any()

internal fun atomic_write_string(target: File, content: String): Boolean {
    return runCatching {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        try {
            temp.writeText(content)
            if (temp.renameTo(target)) return true
            if (!target.isFile) return false
            if (!target.delete()) return false
            temp.renameTo(target)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }.getOrDefault(false)
}

internal fun json_element_of(value: Any?): JsonElement = when (value) {
    null -> JsonNull.INSTANCE
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is String -> JsonPrimitive(value)
    is JsonElement -> value
    is List<*> -> JsonArray().apply { value.forEach { add(json_element_of(it)) } }
    is Map<*, *> -> JsonObject().apply { value.forEach { (key, item) -> add(key.toString(), json_element_of(item)) } }
    else -> JsonPrimitive(value.toString())
}

internal fun json_value_of(element: JsonElement?): Any? = when {
    element == null || element.isJsonNull -> null
    element.isJsonArray -> element.asJsonArray.map { json_value_of(it) }
    element.isJsonObject -> element.asJsonObject.entrySet().associate { (key, value) -> key to json_value_of(value) }
    !element.isJsonPrimitive -> null
    element.asJsonPrimitive.isBoolean -> element.asJsonPrimitive.asBoolean
    element.asJsonPrimitive.isNumber -> {
        val number = element.asJsonPrimitive.asDouble
        if (number % 1.0 == 0.0 && !number.isInfinite() && kotlin.math.abs(number) < 9.2E18) number.toLong() else number
    }
    else -> element.asJsonPrimitive.asString
}

internal fun json_element_at(root: JsonObject, dotted_key: String): JsonElement? {
    val segments = dotted_key.split('.').filter { it.isNotEmpty() }
    if (segments.isEmpty()) return null
    var current: JsonElement = root
    for (index in 0 until segments.lastIndex) {
        val next = (current as? JsonObject)?.get(segments[index]) ?: return null
        current = next
    }
    return (current as? JsonObject)?.get(segments.last())
}

internal fun json_element_set(root: JsonObject, dotted_key: String, value: JsonElement) {
    val segments = dotted_key.split('.').filter { it.isNotEmpty() }
    require(segments.isNotEmpty()) { "配置键不能为空" }
    var current = root
    for (index in 0 until segments.lastIndex) {
        val next = current.get(segments[index])
        val child = if (next is JsonObject) next else JsonObject()
        current.add(segments[index], child)
        current = child
    }
    current.add(segments.last(), value)
}

internal fun parse_project_config_root(config_file: File): JsonObject? {
    if (!config_file.isFile) return null
    return runCatching { JsonParser.parseString(config_file.readText()) }
        .getOrNull()
        ?.takeIf { it.isJsonObject }
        ?.asJsonObject
}
