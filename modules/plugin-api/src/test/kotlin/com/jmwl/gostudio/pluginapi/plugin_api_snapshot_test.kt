package com.jmwl.gostudio.pluginapi

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.GenericArrayType
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.TypeVariable
import java.lang.reflect.WildcardType
import java.net.URLDecoder
import java.util.jar.JarFile
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.jvm.kotlinFunction

class plugin_api_snapshot_test {

    @Test
    fun `公开接口签名与快照逐行一致`() {
        val actual = plugin_api_snapshot_lines()
        val dump = File("api/plugin-api.dump")
        if (System.getenv("PLUGIN_API_DUMP_UPDATE") == "1") {
            dump.writeText(actual.joinToString("\n", postfix = "\n"))
            return
        }
        assertThat(dump.exists()).isTrue()
        val expected = dump.readLines().filter { it.isNotBlank() }
        assertThat(actual).containsExactlyElementsIn(expected).inOrder()
    }

    @Test
    fun `快照能发现参数与返回值可空性的变化`() {
        assertThat(probe_signature(strict_sample::class.java))
            .isEqualTo("fun com.jmwl.gostudio.pluginapi.<sample>.probe(value: String): String")
        assertThat(probe_signature(loose_sample::class.java))
            .isEqualTo("fun com.jmwl.gostudio.pluginapi.<sample>.probe(value: String?): String?")
    }

    @Test
    fun `快照能发现参数默认值的变化`() {
        assertThat(probe_signature(strict_sample::class.java))
            .isEqualTo("fun com.jmwl.gostudio.pluginapi.<sample>.probe(value: String): String")
        assertThat(probe_signature(default_sample::class.java))
            .isEqualTo("fun com.jmwl.gostudio.pluginapi.<sample>.probe(value: String =...): String")
        assertThat(probe_signature(default_tail_sample::class.java))
            .isEqualTo("fun com.jmwl.gostudio.pluginapi.<sample>.probe(value: String, extra: String =...): String")
    }

    private fun probe_signature(clazz: Class<*>): String =
        type_lines(clazz).first { it.contains(".probe(") }.replace(".${clazz.simpleName}.", ".<sample>.")
}

interface strict_sample {
    fun probe(value: String): String
}

interface loose_sample {
    fun probe(value: String?): String?
}

interface default_sample {
    fun probe(value: String = "x"): String
}

interface default_tail_sample {
    fun probe(value: String, extra: String = "x"): String
}

private const val API_PACKAGE = "com.jmwl.gostudio.pluginapi"
private val API_PACKAGE_PATH = API_PACKAGE.replace('.', '/')
private val SYNTHETIC_SEGMENTS = setOf("DefaultImpls", "WhenMappings", "Companion", "annotations")
private val EXCLUDED_METHODS = setOf("equals", "hashCode", "toString", "copy")
private val EXCLUDED_COMPONENT = Regex("^component\\d+$")
private val EXCLUDED_ENUM_STATICS = setOf("values", "valueOf", "getEntries")
private val PRIMITIVE_NAMES = mapOf(
    "int" to "Int",
    "boolean" to "Boolean",
    "long" to "Long",
    "double" to "Double",
    "float" to "Float",
    "short" to "Short",
    "byte" to "Byte",
    "char" to "Char",
    "void" to "Unit",
)

internal fun plugin_api_snapshot_lines(): List<String> {
    val loader = plugin_api_snapshot_test::class.java.classLoader
    val lines = mutableListOf<String>()
    for (name in public_class_names(loader).sorted()) {
        val clazz = Class.forName(name, false, loader)
        if (Modifier.isPublic(clazz.modifiers)) lines += type_lines(clazz)
    }
    return lines.sorted()
}

private fun public_class_names(loader: ClassLoader): Set<String> {
    val names = mutableSetOf<String>()
    val resources = loader.getResources(API_PACKAGE_PATH)
    while (resources.hasMoreElements()) {
        val url = resources.nextElement()
        if (url.path.contains("UnitTest")) continue
        when (url.protocol) {
            "file" -> collect_from_directory(File(url.toURI()), names)
            "jar" -> collect_from_jar(url, names)
        }
    }
    return names
}

private fun collect_from_directory(dir: File, names: MutableSet<String>) {
    for (file in dir.listFiles() ?: return) {
        if (file.isDirectory) continue
        collect_class_name(file.name, names)
    }
}

private fun collect_from_jar(url: java.net.URL, names: MutableSet<String>) {
    val jar_path = URLDecoder.decode(url.path.substringAfter("file:").substringBefore("!"), "UTF-8")
    JarFile(jar_path).use { jar ->
        for (entry in jar.entries()) {
            if (entry.isDirectory) continue
            if (!entry.name.startsWith("$API_PACKAGE_PATH/")) continue
            collect_class_name(entry.name.substringAfterLast('/'), names)
        }
    }
}

private fun collect_class_name(class_file_name: String, names: MutableSet<String>) {
    if (!class_file_name.endsWith(".class")) return
    val simple = class_file_name.removeSuffix(".class")
    if (simple == "package-info" || simple == "module-info") return
    val segments = simple.split('$')
    if (segments.any { it.isEmpty() || it[0].isDigit() }) return
    if (segments.any { it in SYNTHETIC_SEGMENTS }) return
    names += "$API_PACKAGE.$simple"
}

private fun type_lines(clazz: Class<*>): List<String> {
    val lines = mutableListOf<String>()
    val display = clazz.name.replace('$', '.')
    val kind = when {
        clazz.isAnnotation -> "annotation class"
        clazz.isInterface -> "interface"
        clazz.isEnum -> "enum class"
        else -> "class"
    }
    val supers = supertypes_of(clazz)
    lines += if (supers.isEmpty()) "$kind $display" else "$kind $display : ${supers.joinToString(", ")}"
    for (constructor in clazz.declaredConstructors.sortedBy { it.parameterTypes.size }) {
        if (!Modifier.isPublic(constructor.modifiers) || constructor.isSynthetic) continue
        lines += constructor_line(constructor, display)
    }
    for (method in clazz.declaredMethods.sortedBy { it.name }) {
        if (!Modifier.isPublic(method.modifiers)) continue
        if (method.isSynthetic || method.isBridge) continue
        if (method.name.contains('$')) continue
        if (method.name in EXCLUDED_METHODS) continue
        if (EXCLUDED_COMPONENT.matches(method.name)) continue
        if (clazz.isEnum && Modifier.isStatic(method.modifiers) && method.name in EXCLUDED_ENUM_STATICS) continue
        lines += member_line(method, display)
    }
    for (field in clazz.declaredFields.sortedBy { it.name }) {
        if (!Modifier.isPublic(field.modifiers) || field.isSynthetic) continue
        if (field.name.contains('$') || field.name == "INSTANCE" || field.name == "Companion") continue
        if (clazz.isEnum && Modifier.isStatic(field.modifiers) && field.type == clazz) {
            lines += "enum entry $display.${field.name}"
        } else if (Modifier.isStatic(field.modifiers)) {
            lines += "const val $display.${field.name}: ${type_name(field.type)} = ${field.get(null)}"
        }
    }
    return lines
}

private fun constructor_line(constructor: Constructor<*>, display: String): String {
    val optional = kotlin_parameters_of(constructor)
    val params = constructor.genericParameterTypes
        .mapIndexed { index, type ->
            val name = constructor.parameters.getOrNull(index)?.name ?: "arg$index"
            "$name: ${type_name(type)}${suffix_of(optional.getOrNull(index))}"
        }
        .joinToString(", ")
    return "constructor $display($params)"
}

private fun member_line(method: Method, display: String): String {
    val params = method.genericParameterTypes
    val suspend = params.isNotEmpty() && raw_type_name(params.last()) == "kotlin.coroutines.Continuation"
    val value_params = if (suspend) params.dropLast(1) else params.toList()
    val return_type = if (suspend) continuation_return_type(params.last()) else method.genericReturnType
    val kotlin_return_nullable = kotlin_function_of(method)?.returnType?.isMarkedNullable == true
    val return_suffix = if (kotlin_return_nullable) "?" else ""
    val property = property_of(method, value_params, return_type, suspend)
    if (property != null) return "val $display.$property: ${type_name(return_type)}$return_suffix"
    val static_prefix = if (Modifier.isStatic(method.modifiers)) "static " else ""
    val suspend_prefix = if (suspend) "suspend " else ""
    val type_param_prefix = if (method.typeParameters.isEmpty()) "" else method.typeParameters.joinToString(", ", "<", ">") { it.name } + " "
    val optional = kotlin_parameters_of(method)
    val param_text = value_params
        .mapIndexed { index, type -> "${parameter_name(method, index)}: ${type_name(type)}${suffix_of(optional.getOrNull(index))}" }
        .joinToString(", ")
    return "${static_prefix}${suspend_prefix}fun $type_param_prefix$display.${method.name}($param_text): ${type_name(return_type)}$return_suffix"
}

private fun kotlin_function_of(method: Method): KFunction<*>? = try {
    method.kotlinFunction
} catch (error: Throwable) {
    null
}

private fun kotlin_parameters_of(method: Method): List<KParameter> =
    kotlin_function_of(method)?.parameters?.filter { it.kind == KParameter.Kind.VALUE }.orEmpty()

private fun kotlin_function_of(constructor: Constructor<*>): KFunction<*>? = try {
    constructor.kotlinFunction
} catch (error: Throwable) {
    null
}

private fun kotlin_parameters_of(constructor: Constructor<*>): List<KParameter> =
    kotlin_function_of(constructor)?.parameters?.filter { it.kind == KParameter.Kind.VALUE }.orEmpty()

private fun suffix_of(parameter: KParameter?): String {
    if (parameter == null) return ""
    val nullable = if (parameter.type.isMarkedNullable) "?" else ""
    val optional = if (parameter.isOptional) " =..." else ""
    return nullable + optional
}

private fun property_of(method: Method, value_params: List<Type>, return_type: Type, suspend: Boolean): String? {
    if (suspend || value_params.isNotEmpty() || return_type == Void.TYPE) return null
    val name = method.name
    return when {
        name.length > 3 && name.startsWith("get") && name[3].isUpperCase() ->
            name.substring(3).replaceFirstChar { it.lowercaseChar() }
        name.length > 2 && name.startsWith("is") && name[2].isUpperCase() && type_name(return_type) == "Boolean" ->
            name
        else -> null
    }
}

private fun parameter_name(method: Method, index: Int): String =
    method.parameters.getOrNull(index)?.name ?: "arg$index"

private fun continuation_return_type(continuation: Type): Type {
    if (continuation !is ParameterizedType) return Any::class.java
    val argument = continuation.actualTypeArguments[0]
    return if (argument is WildcardType && argument.lowerBounds.isNotEmpty()) argument.lowerBounds[0] else argument
}

private fun supertypes_of(clazz: Class<*>): List<String> {
    val result = mutableListOf<String>()
    val superclass = clazz.superclass
    if (superclass != null && superclass != Any::class.java && superclass != java.lang.Enum::class.java) {
        result += type_name(superclass)
    }
    for (type in clazz.genericInterfaces) result += type_name(type)
    return result.distinct()
}

private fun raw_type_name(type: Type): String = when (type) {
    is ParameterizedType -> (type.rawType as Class<*>).name
    is Class<*> -> type.name
    else -> type.toString()
}

private fun type_name(type: Type): String = when (type) {
    is Class<*> -> class_name(type)
    is ParameterizedType -> "${class_name(type.rawType as Class<*>)}<${type.actualTypeArguments.joinToString(", ") { type_name(it) }}>"
    is WildcardType -> when {
        type.lowerBounds.isNotEmpty() -> "? super ${type_name(type.lowerBounds[0])}"
        type.upperBounds.size == 1 && type.upperBounds[0] == Any::class.java -> "?"
        else -> "? extends ${type_name(type.upperBounds[0])}"
    }
    is TypeVariable<*> -> type.name
    is GenericArrayType -> "Array<${type_name(type.genericComponentType)}>"
    else -> type.toString()
}

private fun class_name(clazz: Class<*>): String {
    if (clazz.isArray) return "Array<${class_name(clazz.componentType)}>"
    return PRIMITIVE_NAMES[clazz.name] ?: clazz.name.replace('$', '.').substringAfterLast('.')
}
