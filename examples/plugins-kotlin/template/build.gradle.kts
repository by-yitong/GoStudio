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

configurations.configureEach {
    resolutionStrategy {
        force("org.jetbrains.kotlin:kotlin-stdlib:${libs.versions.kotlin.get()}")
        force("org.jetbrains.kotlinx:kotlinx-coroutines-core:${libs.versions.coroutines.get()}")
    }
}

dependencies {
    compileOnly(files("libs/plugin-api.jar"))
    compileOnly(libs.kotlin.stdlib)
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

val hostPrefixes = listOf(
    "Lkotlin/",
    "Lkotlinx/coroutines/",
    "Landroidx/compose/",
    "Landroidx/appcompat/",
    "Landroidx/core/",
    "Landroidx/activity/",
    "Landroidx/lifecycle/",
    "Landroidx/drawerlayout/",
    "Lcom/google/android/material/",
    "Lcom/android/apksig/",
    "Lcom/jmwl/gostudio/pluginapi/",
    "L_COROUTINE/"
)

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
    val pluginId = manifestJson.getString("id")
    val pluginVersion = manifestJson.getString("version")
    val entry = manifestJson.optString("entry", "")

    val sdk = resolveSdk()
    val buildTools = resolveBuildTools(sdk)
    val classesDir = File(projectDir, "build/plugin-classes")
    val depsDir = File(projectDir, "build/plugin-deps")
    val dexDir = File(projectDir, "build/plugin-dex")
    classesDir.deleteRecursively()
    depsDir.deleteRecursively()
    dexDir.deleteRecursively()
    classesDir.mkdirs()
    depsDir.mkdirs()
    dexDir.mkdirs()

    fun descriptorOf(name: String): String = "L" + name.removeSuffix(".class") + ";"

    fun isRClass(name: String): Boolean {
        val segment = name.removeSuffix(".class").substringAfterLast('/')
        return segment == "R" || segment.startsWith("R$")
    }

    fun isHostClass(name: String): Boolean = hostPrefixes.any { descriptorOf(name).startsWith(it) }

    fun extractClasses(zip: ZipFile, targetDir: File, skip: (String) -> Boolean): Int {
        var count = 0
        for (entry in zip.entries().asSequence()) {
            if (entry.isDirectory || !entry.name.endsWith(".class") || entry.name.startsWith("META-INF/")) continue
            if (skip(entry.name)) continue
            val target = File(targetDir, entry.name)
            target.parentFile?.mkdirs()
            zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            count++
        }
        return count
    }

    val jarFile = bundleJar.get().outputs.files.singleFile
    if (!jarFile.isFile) fail("拿不到本模块编译出的 classes.jar")
    val moduleClassCount = ZipFile(jarFile).use { zip ->
        val entries = zip.entries().asSequence()
            .filter { !it.isDirectory && it.name.endsWith(".class") && !it.name.startsWith("META-INF/") && !isRClass(it.name) }
            .toList()
        if (entries.isEmpty()) fail("classes.jar 里没有 .class 文件,插件没有任何代码")
        for (zipEntry in entries) {
            val target = File(classesDir, zipEntry.name)
            target.parentFile?.mkdirs()
            zip.getInputStream(zipEntry).use { input -> target.outputStream().use { input.copyTo(it) } }
        }
        entries.size
    }

    val ownBuildPath = File(projectDir, "build").canonicalPath
    val runtimeArtifacts = configurations.getByName("releaseRuntimeClasspath").files
        .filter { it.name != "android.jar" && it.isFile && !it.canonicalPath.startsWith(ownBuildPath) }
    var depClassCount = 0
    for (artifact in runtimeArtifacts.sortedBy { it.name }) {
        when (artifact.extension.lowercase()) {
            "jar" -> ZipFile(artifact).use { zip ->
                depClassCount += extractClasses(zip, depsDir) { isHostClass(it) || isRClass(it) }
            }
            "aar" -> {
                val innerJar = File(projectDir, "build/aar-classes/${artifact.name}")
                innerJar.parentFile?.mkdirs()
                ZipFile(artifact).use { outer ->
                    val classesEntry = outer.getEntry("classes.jar")
                        ?: fail("依赖 ${artifact.name} 是 .aar 但里面没有 classes.jar")
                    outer.getInputStream(classesEntry).use { input -> innerJar.outputStream().use { input.copyTo(it) } }
                }
                ZipFile(innerJar).use { zip ->
                    depClassCount += extractClasses(zip, depsDir) { isHostClass(it) || isRClass(it) }
                }
                innerJar.delete()
            }
            else -> {}
        }
    }

    val classFiles = (classesDir.walkTopDown().filter { it.isFile && it.name.endsWith(".class") } +
        depsDir.walkTopDown().filter { it.isFile && it.name.endsWith(".class") })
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
    val definedClasses = Regex("Class descriptor\\s*:\\s*'([^']+)'").findAll(dumpText).map { it.groupValues[1] }.toSet()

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

    val bundled = definedClasses.filter { descriptor -> hostPrefixes.any { descriptor.startsWith(it) } }
    if (bundled.isNotEmpty()) {
        fail(
            "code.jar 里打进了宿主保留清单里的类,真机会与宿主自带的那份冲突。宿主已提供的库请写成 compileOnly:\n" +
                bundled.take(10).joinToString("\n") { "  - $it" }
        )
    }

    if (dumpText.contains("Landroidx/compose/material/icons/")) {
        fail(
            "code.jar 里引用了图标库 androidx.compose.material.icons:它不在宿主正式版的保留清单里,插件会闪退。" +
                "请改用 ui.icon(\"图标名\") 取图标,或用 ImageVector.Builder 把图标写成代码"
        )
    }

    val androidJarTypes = ZipFile(resolveAndroidJar(sdk)).use { zip ->
        zip.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".class") }
            .map { descriptorOf(it.name) }.toSet()
    }
    val referencedTypes = Regex("L[\\w$/]+;").findAll(dumpText).map { it.value }.toSortedSet()
    val undefinedTypes = referencedTypes.filter { type ->
        type !in definedClasses && type !in androidJarTypes && hostPrefixes.none { type.startsWith(it) }
    }
    if (undefinedTypes.isNotEmpty()) {
        fail(
            "code.jar 引用了 dex 里没有定义、宿主也不会提供的类,真机运行会 NoClassDefFoundError。" +
                "常见原因:把宿主没有的库写成了 compileOnly,或依赖没有被正确打包。未定义的类型:\n" +
                undefinedTypes.take(20).joinToString("\n") { "  - $it" }
        )
    }

    println("本模块类 $moduleClassCount 个,依赖类 $depClassCount 个(宿主保留清单与 R 类已排除)")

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
        description = "编译插件、做五项校验并打出 dist/<id>-<版本>.zip"
        dependsOn(bundleJar)
        doLast {
            packagePlugin(bundleJar)
        }
    }
}
