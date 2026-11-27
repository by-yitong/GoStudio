import org.gradle.api.GradleException
import org.gradle.api.Task
import org.gradle.api.tasks.TaskProvider
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("org.json:json:20240303")
    }
}

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.gostudio.template"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    buildFeatures {
        compose = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget("17"))
        }
    }
}

dependencies {
    compileOnly(files("libs/plugin-api.jar"))
    compileOnly(kotlin("stdlib"))
    compileOnly(platform(libs.androidx.compose.bom))
    compileOnly(libs.androidx.compose.runtime)
    compileOnly(libs.androidx.ui)
    compileOnly(libs.androidx.ui.graphics)
    compileOnly(libs.androidx.foundation)
    compileOnly(libs.kotlinx.coroutines.core)
}

val manifestFile = layout.projectDirectory.file("plugin/manifest.json").asFile
val assetsSource = layout.projectDirectory.dir("plugin-assets").asFile
val distDir = layout.projectDirectory.dir("dist").asFile
val pluginNamespace = android.namespace ?: fail("android.namespace 没有配置")

fun fail(message: String): Nothing = throw GradleException(message)

fun isWindows(): Boolean = System.getProperty("os.name").lowercase().contains("windows")

fun buildToolName(base: String, windowsName: String): String = if (isWindows()) windowsName else base

fun versionKey(name: String): List<Int> = name.split(Regex("[.\\-]")).map { part -> part.toIntOrNull() ?: 0 }

fun compareVersion(a: String, b: String): Int {
    for (i in 0 until maxOf(versionKey(a).size, versionKey(b).size)) {
        val x = versionKey(a).getOrElse(i) { 0 }
        val y = versionKey(b).getOrElse(i) { 0 }
        if (x != y) return x - y
    }
    return a.compareTo(b)
}

fun resolveSdk(): File {
    val candidates = mutableListOf<File>()
    val own = File(projectDir, "local.properties")
    if (own.isFile) candidates.add(own)
    var dir = projectDir.parentFile
    while (dir != null) {
        val parent = File(dir, "local.properties")
        if (parent.isFile) candidates.add(parent)
        dir = dir.parentFile
    }
    for (file in candidates) {
        val props = Properties()
        runCatching { file.inputStream().use { props.load(it) } }
        val path = props.getProperty("sdk.dir")?.trim()
        if (!path.isNullOrEmpty() && File(path).isDirectory) return File(path)
    }
    val env = System.getenv("ANDROID_HOME")?.trim()
    if (!env.isNullOrEmpty() && File(env).isDirectory) return File(env)
    fail("找不到 Android SDK:请在工程目录的 local.properties 里写 sdk.dir=<路径>,或设置环境变量 ANDROID_HOME")
}

fun resolveBuildTools(sdk: File): File {
    val root = File(sdk, "build-tools")
    val d8Name = buildToolName("d8", "d8.bat")
    val best = root.listFiles()?.filter { File(it, d8Name).isFile }?.maxWithOrNull { a, b -> compareVersion(a.name, b.name) }
    return best ?: fail("在 ${root.absolutePath} 里找不到带 $d8Name 的 build-tools,请先用 SDK Manager 装一个 build-tools 版本")
}

fun resolveAndroidJar(sdk: File): File {
    val platforms = File(sdk, "platforms").listFiles()?.filter { File(it, "android.jar").isFile } ?: emptyList()
    val best = platforms.maxWithOrNull { a, b -> compareVersion(a.name, b.name) }
    return best?.let { File(it, "android.jar") } ?: fail("在 ${sdk.absolutePath}/platforms 里找不到 android.jar")
}

fun dexEntryName(name: String): Int = name.removePrefix("classes").removeSuffix(".dex").ifEmpty { "1" }.toIntOrNull() ?: 0

fun validateManifest(json: JSONObject): List<String> {
    val errors = mutableListOf<String>()
    for (key in listOf("id", "name", "version")) {
        val value = json.opt(key)
        when {
            value == null -> errors.add("缺少必填字段 $key")
            value !is String || value.isBlank() -> errors.add("字段 $key 必须是非空字符串")
        }
    }
    val commandIds = mutableSetOf<String>()
    json.optJSONArray("commands")?.let { array ->
        for (i in 0 until array.length()) {
            val id = array.optJSONObject(i)?.optString("id", "").orEmpty()
            if (id.isNotEmpty()) commandIds.add(id)
        }
    }
    val viewIds = mutableSetOf<String>()
    json.optJSONArray("views")?.let { array ->
        for (i in 0 until array.length()) {
            val id = array.optJSONObject(i)?.optString("id", "").orEmpty()
            if (id.isNotEmpty()) viewIds.add(id)
        }
    }
    json.optJSONArray("menus")?.let { array ->
        for (i in 0 until array.length()) {
            val command = array.optJSONObject(i)?.optString("command", "").orEmpty()
            if (command.isNotEmpty() && command !in commandIds) {
                errors.add("menus[$i] 的 command「$command」在本插件 commands 里找不到")
            }
        }
    }
    json.optJSONArray("projectKinds")?.let { array ->
        for (i in 0 until array.length()) {
            val actions = array.optJSONObject(i)?.optJSONObject("actions") ?: continue
            val keys = actions.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val command = actions.optString(key, "")
                if (command.isNotEmpty() && command !in commandIds) {
                    errors.add("projectKinds[$i].actions.$key 的 command「$command」在本插件 commands 里找不到")
                }
            }
        }
    }
    json.optJSONArray("settingsPages")?.let { array ->
        for (i in 0 until array.length()) {
            val view = array.optJSONObject(i)?.optString("view", "").orEmpty()
            if (view.isNotEmpty() && view !in viewIds) {
                errors.add("settingsPages[$i] 的 view「$view」在本插件 views 里找不到")
            }
        }
    }
    if (json.optString("entry", "").isNotEmpty()) {
        val api = json.opt("api")
        if (api !is Number || api.toInt() <= 0) {
            errors.add("声明了 entry(代码插件)就必须声明大于 0 的整数 api")
        }
    }
    return errors
}

fun packagePlugin(bundleJar: TaskProvider<Task>) {
    if (!manifestFile.isFile) fail("找不到 plugin/manifest.json")
    val manifestJson = try {
        JSONObject(manifestFile.readText())
    } catch (e: Exception) {
        fail("plugin/manifest.json 不是合法的 JSON:${e.message}")
    }
    val manifestErrors = validateManifest(manifestJson)
    if (manifestErrors.isNotEmpty()) {
        fail("清单校验未通过:\n" + manifestErrors.joinToString("\n") { "  - $it" })
    }
    val ownBuildPath = File(projectDir, "build").canonicalPath
    val runtimeDeps = configurations.getByName("releaseRuntimeClasspath").files
        .filter { it.name != "android.jar" && !it.canonicalPath.startsWith(ownBuildPath) }
    if (runtimeDeps.isNotEmpty()) {
        fail(
            "插件包不携带 implementation 依赖(检测到 ${runtimeDeps.size} 个):\n" +
                runtimeDeps.take(10).joinToString("\n") { "  - ${it.name}" } +
                "\n宿主已提供的库请写成 compileOnly;其他库暂不支持打进插件包"
        )
    }
    val pluginId = manifestJson.getString("id")
    val pluginVersion = manifestJson.getString("version")
    val entry = manifestJson.optString("entry", "")

    val sdk = resolveSdk()
    val buildTools = resolveBuildTools(sdk)
    val classesDir = File(projectDir, "build/plugin-classes")
    val dexDir = File(projectDir, "build/plugin-dex")
    classesDir.deleteRecursively()
    dexDir.deleteRecursively()
    classesDir.mkdirs()
    dexDir.mkdirs()

    val jarFile = bundleJar.get().outputs.files.singleFile
    if (!jarFile.isFile) fail("拿不到本模块编译出的 classes.jar")
    ZipFile(jarFile).use { zip ->
        val zipEntries = zip.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".class") }.toList()
        if (zipEntries.isEmpty()) fail("classes.jar 里没有 .class 文件,插件没有任何代码")
        for (zipEntry in zipEntries) {
            val target = File(classesDir, zipEntry.name)
            target.parentFile?.mkdirs()
            zip.getInputStream(zipEntry).use { input -> target.outputStream().use { input.copyTo(it) } }
        }
    }

    val namespacePath = pluginNamespace.replace('.', '/')
    val rClassPath = "$namespacePath/R.class"
    val rInnerPrefix = namespacePath + "/R$"
    val classFiles = classesDir.walkTopDown()
        .filter { it.isFile && it.name.endsWith(".class") }
        .filter {
            val relative = it.relativeTo(classesDir).path.replace(File.separatorChar, '/')
            relative != rClassPath && !relative.startsWith(rInnerPrefix)
        }
        .sortedBy { it.path }
    val d8Command = mutableListOf(
        File(buildTools, buildToolName("d8", "d8.bat")).absolutePath,
        "--release",
        "--min-api", "26",
        "--lib", resolveAndroidJar(sdk).absolutePath,
        "--output", dexDir.absolutePath
    )
    configurations.getByName("releaseCompileClasspath").files.filter { it.isFile && it.extension == "jar" }.forEach {
        d8Command.addAll(listOf("--classpath", it.absolutePath))
    }
    classFiles.forEach { d8Command.add(it.absolutePath) }
    val d8Process = ProcessBuilder(d8Command).redirectErrorStream(true).start()
    val d8Output = d8Process.inputStream.bufferedReader().readText()
    if (d8Process.waitFor() != 0) fail("d8 执行失败:\n$d8Output")

    val dexFiles = (dexDir.listFiles() ?: emptyArray<File>())
        .filter { it.isFile && it.name.startsWith("classes") && it.name.endsWith(".dex") }
        .sortedBy { dexEntryName(it.name) }
    if (dexFiles.isEmpty()) fail("d8 没有产出 classes*.dex")

    val dump = StringBuilder()
    for (dex in dexFiles) {
        val process = ProcessBuilder(
            listOf(File(buildTools, buildToolName("dexdump", "dexdump.exe")).absolutePath, "-d", dex.absolutePath)
        ).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        if (process.waitFor() != 0) fail("dexdump 执行失败:${text.take(500)}")
        dump.append(text)
    }
    val dumpText = dump.toString()
    val definedClasses = Regex("Class descriptor\\s*:\\s*'([^']+)'").findAll(dumpText).map { it.groupValues[1] }.toList()

    if (entry.isNotEmpty()) {
        val entryDescriptor = "L" + entry.replace('.', '/') + ";"
        val blocks = dumpText.split(Regex("Class #\\d+\\s*-")).drop(1)
        val entryBlock = blocks.firstOrNull {
            it.contains(Regex("Class descriptor\\s*:\\s*'${Regex.escape(entryDescriptor)}'"))
        } ?: fail("入口类检查失败:dex 里没有 $entry。请确认 manifest.json 的 entry 与代码里的类全名一致")
        val interfacesSection = entryBlock.substringAfter("Interfaces", "").substringBefore("Static fields")
        if (!interfacesSection.contains("'Lcom/jmwl/gostudio/pluginapi/GostudioPlugin;'")) {
            fail("入口类检查失败:$entry 没有实现 com.jmwl.gostudio.pluginapi.GostudioPlugin")
        }
    }

    val reservedPrefixes = listOf(
        "Lkotlin/",
        "Lkotlinx/coroutines/",
        "Landroidx/",
        "Lcom/google/android/material/",
        "Lcom/jmwl/gostudio/pluginapi/",
        "Lcom/android/apksig/"
    )
    val bundled = definedClasses.filter { descriptor -> reservedPrefixes.any { descriptor.startsWith(it) } }
    if (bundled.isNotEmpty()) {
        fail(
            "code.jar 里打进了保留清单里的库,宿主已经自带这些类,依赖必须写成 compileOnly:\n" +
                bundled.take(10).joinToString("\n") { "  - $it" }
        )
    }

        if (dumpText.contains("Landroidx/compose/material/icons/")) {
            fail(
                "code.jar 里引用了图标库 androidx.compose.material.icons:它不在宿主正式版的保留清单里,插件会闪退。" +
                    "请改用 ui.icon(\"图标名\") 取图标,或用 ImageVector.Builder 把图标写成代码"
            )
        }

        val referencedTypes = Regex("L[\\w$/]+;").findAll(dumpText).map { it.value }.toSortedSet()
        val providedPrefixes = listOf(
            "Ljava/",
            "Ljavax/",
            "Landroid/",
            "Ldalvik/",
            "Lkotlin/",
            "Lkotlinx/coroutines/",
            "Landroidx/",
            "Lcom/google/android/material/",
            "Lcom/jmwl/gostudio/pluginapi/",
            "Lcom/android/apksig/"
        )
        val undefinedTypes = referencedTypes.filter { type ->
            providedPrefixes.none { type.startsWith(it) } && type !in definedClasses
        }
        if (undefinedTypes.isNotEmpty()) {
            fail(
                "code.jar 引用了 dex 里没有定义的类,真机运行会 NoClassDefFoundError。这些依赖要么写成 compileOnly(宿主自带),要么暂不支持打进插件包:\n" +
                    undefinedTypes.take(20).joinToString("\n") { "  - $it" }
            )
        }

    val codeJar = File(projectDir, "build/plugin/code.jar")
    codeJar.parentFile?.mkdirs()
    ZipOutputStream(FileOutputStream(codeJar)).use { zip ->
        for (dex in dexFiles) {
            zip.putNextEntry(ZipEntry(dex.name))
            dex.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }

    distDir.mkdirs()
    val zipFile = File(distDir, "$pluginId-$pluginVersion.zip")
    ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zip ->
        fun add(name: String, data: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
        add("$pluginId/manifest.json", manifestFile.readBytes())
        add("$pluginId/code.jar", codeJar.readBytes())
        if (assetsSource.isDirectory) {
            assetsSource.walkTopDown().filter { it.isFile }.sortedBy { it.path }.forEach { file ->
                val relative = file.relativeTo(assetsSource).path.replace(File.separatorChar, '/')
                add("$pluginId/assets/$relative", file.readBytes())
            }
        }
    }
    println("插件包已生成:${zipFile.absolutePath}")
}

afterEvaluate {
    val bundleJar = tasks.named("bundleLibCompileToJarRelease")
    tasks.register("buildPlugin") {
        group = "build"
        description = "编译插件、做四项校验并打出 dist/<id>-<版本>.zip"
        dependsOn(bundleJar)
        doLast {
            packagePlugin(bundleJar)
        }
    }
}
