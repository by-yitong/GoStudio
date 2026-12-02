import org.gradle.api.GradleException
import org.gradle.api.Task
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.tasks.TaskProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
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
    namespace = "com.gostudio.appui"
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
    compileOnly(project(":modules:plugin-api"))
    compileOnly(project(":modules:ui-kit"))
    compileOnly(enforcedPlatform(libs.androidx.compose.bom))
    compileOnly(libs.androidx.compose.runtime)
    compileOnly(libs.androidx.ui)
    compileOnly(libs.androidx.ui.graphics)
    compileOnly(libs.androidx.foundation)
    compileOnly(libs.androidx.material3)
    compileOnly(libs.kotlinx.coroutines.core)
    compileOnly(libs.androidx.appcompat)
    compileOnly(libs.androidx.core.ktx)
    compileOnly(libs.androidx.activity)
    compileOnly(libs.androidx.activity.compose)
    compileOnly(libs.androidx.lifecycle.runtime.ktx)
    compileOnly(libs.androidx.drawerlayout)
    compileOnly(libs.androidx.cardview)
    compileOnly(libs.com.google.android.material)
    compileOnly(libs.com.android.tools.build.apksig)
    implementation(libs.apache.commons.compress)

    testImplementation(project(":modules:plugin-api"))
    testImplementation(project(":modules:plugin-runtime"))
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.runtime)
    testImplementation(libs.androidx.ui)
    testImplementation(libs.androidx.ui.graphics)
    testImplementation(libs.junit4)
    testImplementation(libs.google.truth)
    testImplementation(libs.org.json)
    testImplementation(libs.com.google.android.material)
    testImplementation(libs.com.android.tools.build.apksig)
    testImplementation(libs.net.sf.kxml.kxml2)
}

val manifestFile = layout.projectDirectory.file("plugin/manifest.json").asFile
val assetsSource = layout.projectDirectory.dir("plugin-assets").asFile
val distDir = layout.projectDirectory.dir("build/plugin-dist").asFile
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
    "Landroidx/cardview/",
    "Lcom/google/android/material/",
    "Lcom/android/apksig/",
    "Lcom/jmwl/gostudio/pluginapi/",
    "L_COROUTINE/"
)

val hostModuleNames = mapOf(
    "org.jetbrains.kotlin" to setOf("kotlin-stdlib", "kotlin-stdlib-jdk7", "kotlin-stdlib-jdk8", "kotlin-stdlib-common"),
    "org.jetbrains.kotlinx" to setOf("kotlinx-coroutines-core", "kotlinx-coroutines-core-jvm", "kotlinx-coroutines-android"),
    "androidx.compose.runtime" to setOf("runtime", "runtime-saveable"),
    "androidx.compose.ui" to setOf("ui", "ui-geometry", "ui-graphics", "ui-text", "ui-unit", "ui-util", "ui-tooling-preview"),
    "androidx.compose.foundation" to setOf("foundation", "foundation-layout"),
    "androidx.compose.animation" to setOf("animation", "animation-core"),
    "androidx.compose.material3" to setOf("material3"),
    "androidx.compose.material" to setOf("material-ripple"),
    "com.google.android.material" to setOf("material"),
    "androidx.appcompat" to setOf("appcompat", "appcompat-resources"),
    "androidx.core" to setOf("core", "core-ktx"),
    "androidx.activity" to setOf("activity", "activity-compose", "activity-ktx"),
    "androidx.lifecycle" to setOf(
        "lifecycle-common", "lifecycle-runtime", "lifecycle-runtime-ktx", "lifecycle-runtime-compose",
        "lifecycle-viewmodel", "lifecycle-viewmodel-ktx", "lifecycle-viewmodel-compose", "lifecycle-viewmodel-savedstate",
        "lifecycle-process", "lifecycle-livedata", "lifecycle-livedata-core", "lifecycle-livedata-ktx"
    ),
    "androidx.drawerlayout" to setOf("drawerlayout"),
    "androidx.cardview" to setOf("cardview"),
    "com.android.tools.build" to setOf("apksig")
)

fun uiKitClassesJar(): File? {
    val preferred = File(rootDir, "modules/ui-kit/build/intermediates/compile_library_classes_jar/release/bundleLibCompileToJarRelease/classes.jar")
    if (preferred.isFile) return preferred
    return File(rootDir, "modules/ui-kit/build/intermediates").walkTopDown()
        .filter { it.isFile && it.name == "classes.jar" && it.path.contains("/release/") }
        .firstOrNull()
}


fun isHostModule(group: String, name: String): Boolean {
    val base = name.removeSuffix("-android").removeSuffix("-jvm")
    return hostModuleNames[group]?.contains(base) == true
}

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

fun pluginApiClassesJar(configName: String = "releaseCompileClasspath"): File? {
    val preferred = File(rootDir, "modules/plugin-api/build/intermediates/compile_library_classes_jar/release/bundleLibCompileToJarRelease/classes.jar")
    if (preferred.isFile) return preferred
    return File(rootDir, "modules/plugin-api/build/intermediates").walkTopDown()
        .filter { it.isFile && it.name == "classes.jar" && it.path.contains("/release/") }
        .firstOrNull()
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
    when (val id = json.opt("id")) {
        "builtin" -> errors.add("id 不能是「builtin」:这是宿主内置贡献的保留名")
        is String -> if (!Regex("^[a-zA-Z][a-zA-Z0-9_-]*(\\.[a-zA-Z][a-zA-Z0-9_-]*)+$").matches(id)) {
            errors.add("id「$id」不符合格式:点分、至少两段,每段字母开头、后面跟字母/数字/下划线/连字符(推荐全小写),如 com.example.demo")
        }
    }
    val idOwners = mutableMapOf<String, String>()
    for (arrayKey in listOf("commands", "views", "tools", "projectTemplates", "projectKinds", "languages", "toolchains", "settingsPages")) {
        json.optJSONArray(arrayKey)?.let { array ->
            for (i in 0 until array.length()) {
                val id = array.optJSONObject(i)?.optString("id", "").orEmpty()
                if (id.isEmpty()) continue
                val firstOwner = idOwners[id]
                if (firstOwner != null) {
                    errors.add("id「$id」同时用在 $firstOwner 与 $arrayKey 里:同一插件内各类 id 不得重复")
                } else {
                    idOwners[id] = arrayKey
                }
            }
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
    val viewContainers = setOf("sheet", "page", "screen", "editor.panel", "editor.output", "editor.side")
    json.optJSONArray("views")?.let { array ->
        for (i in 0 until array.length()) {
            val view = array.optJSONObject(i) ?: continue
            val id = view.optString("id", "")
            if (id.isNotEmpty()) viewIds.add(id)
            val container = view.optString("container", "")
            if (container.isNotEmpty() && container !in viewContainers) {
                errors.add("views[$i] 的 container「$container」不在允许范围(sheet / page / screen / editor.panel / editor.output / editor.side)")
            }
        }
    }
    val menuLocations = setOf("editor.more", "editor.toolbar", "fileTree.context", "project.actions", "tools.page", "settings.main")
    json.optJSONArray("menus")?.let { array ->
        for (i in 0 until array.length()) {
            val menu = array.optJSONObject(i) ?: continue
            val location = menu.optString("location", "")
            if (location.isNotEmpty() && location !in menuLocations) {
                errors.add("menus[$i] 的 location「$location」不在允许范围(editor.more / editor.toolbar / fileTree.context / project.actions / tools.page / settings.main)")
            }
            val command = menu.optString("command", "")
            if (command.isNotEmpty() && command !in commandIds) {
                errors.add("menus[$i] 的 command「$command」在本插件 commands 里找不到")
            }
        }
    }
    val actionKeys = setOf("run", "build", "preview", "pack", "design")
    json.optJSONArray("projectKinds")?.let { array ->
        for (i in 0 until array.length()) {
            val actions = array.optJSONObject(i)?.optJSONObject("actions") ?: continue
            val keys = actions.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key !in actionKeys) {
                    errors.add("projectKinds[$i].actions 的键「$key」不在允许范围(run / build / preview / pack / design)")
                }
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
    fun checkFormFields(fields: JSONArray, where: String, allowImage: Boolean = false) {
        val fieldTypes = setOf("text", "select", "boolean", "image")
        val siblingIds = (0 until fields.length()).map { fields.optJSONObject(it)?.optString("id", "").orEmpty() }.toSet()
        for (i in 0 until fields.length()) {
            val field = fields.optJSONObject(i) ?: continue
            val fieldId = field.optString("id", "?")
            val pattern = field.optString("pattern", "")
            if (pattern.isNotEmpty()) {
                runCatching { Regex(pattern) }.onFailure {
                    errors.add("$where 字段「$fieldId」的 pattern 不是合法正则:${it.message}")
                }
            }
            val type = field.optString("type", "text")
            if (type.isNotEmpty() && type !in fieldTypes) {
                errors.add("$where 字段「$fieldId」的 type「$type」不在允许范围(text / select / boolean / image)")
            }
            if (type == "image" && !allowImage) {
                errors.add("$where 字段「$fieldId」的 type「image」只能用在 projectTemplates 里")
            }
            val auto = field.optString("auto", "")
            if (auto.isNotBlank()) {
                val placeholders = Regex("\\{\\{(slug:)?([A-Za-z0-9_]+)\\}\\}").findAll(auto).count()
                if (type != "text") errors.add("$where 字段「$fieldId」的 auto 只支持 text 类型")
                if (auto.split("{{").size - 1 != placeholders || auto.split("}}").size - 1 != placeholders) {
                    errors.add("$where 字段「$fieldId」的 auto「$auto」不是合法的规则(应写成 {{<字段id>}} 或 {{slug:<字段id>}})")
                } else for (match in Regex("\\{\\{(slug:)?([A-Za-z0-9_]+)\\}\\}").findAll(auto)) {
                    if (match.groupValues[2] !in siblingIds) {
                        errors.add("$where 字段「$fieldId」的 auto 引用了不存在的字段「${match.groupValues[2]}」")
                    }
                }
            }
        }
    }
    json.optJSONArray("tools")?.let { array ->
        for (i in 0 until array.length()) {
            val tool = array.optJSONObject(i) ?: continue
            tool.optJSONArray("fields")?.let { checkFormFields(it, "tools[$i]") }
            val timeout = tool.opt("timeoutMs")
            if (timeout != null && (timeout !is Number || timeout.toLong() <= 0)) {
                errors.add("tools[$i] 的 timeoutMs 必须是大于 0 的数字")
            }
        }
    }
    json.optJSONArray("projectTemplates")?.let { array ->
        for (i in 0 until array.length()) {
            val template = array.optJSONObject(i) ?: continue
            template.optJSONArray("fields")?.let { checkFormFields(it, "projectTemplates[$i]", allowImage = true) }
            val nameField = template.optString("projectNameField", "")
            if (nameField.isNotEmpty()) {
                val fieldIds = template.optJSONArray("fields")?.let { fields ->
                    (0 until fields.length()).map { fields.optJSONObject(it)?.optString("id", "").orEmpty() }.toSet()
                }.orEmpty()
                if (nameField !in fieldIds) errors.add("projectTemplates[$i] 的 projectNameField「$nameField」在 fields 里找不到")
            }
        }
    }
    val scopes = setOf("plugin", "editor", "project")
    val settingTypes = setOf("boolean", "string", "number", "select")
    json.optJSONArray("configuration")?.let { array ->
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val scope = item.optString("scope", "plugin")
            if (scope !in scopes) {
                errors.add("configuration[$i] 的 scope「$scope」不在允许范围(plugin / editor / project)")
            }
            val type = item.optString("type", "string")
            if (type !in settingTypes) {
                errors.add("configuration[$i] 的 type「$type」不在允许范围(boolean / string / number / select)")
            }
        }
    }
    val categories = setOf("core", "languageServer", "development")
    json.optJSONArray("toolchains")?.let { array ->
        for (i in 0 until array.length()) {
            val category = array.optJSONObject(i)?.optString("category", "development") ?: "development"
            if (category !in categories) {
                errors.add("toolchains[$i] 的 category「$category」不在允许范围(core / languageServer / development)")
            }
        }
    }
    if (json.optString("entry", "").isNotEmpty()) {
        val api = json.opt("api")
        if (api !is Number || api.toInt() <= 0) {
            errors.add("声明了 entry(代码插件)就必须声明大于 0 的整数 api")
        }
    }
    json.optJSONArray("toolchains")?.let { array ->
        for (i in 0 until array.length()) {
            val toolchain = array.optJSONObject(i) ?: continue
            val install = toolchain.optJSONObject("install") ?: continue
            val asset = install.optString("asset", "")
            if (asset.isBlank()) continue
            val declared = install.optString("sha256", "").trim().lowercase()
            val file = File(assetsSource, asset.removePrefix("assets/"))
            if (!file.isFile) {
                errors.add("toolchains[${toolchain.optString("id")}] 的 asset「$asset」在 plugin-assets 里找不到")
                continue
            }
            if (declared.isEmpty()) {
                errors.add("toolchains[${toolchain.optString("id")}] 的 asset 安装缺少 sha256")
                continue
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                .joinToString("") { "%02x".format(it) }
            if (digest != declared) {
                errors.add(
                    "toolchains[${toolchain.optString("id")}] 的 sha256 与文件不符:清单 $declared,实际 $digest"
                )
            }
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

    val packedBy = HashMap<String, String>()
    val conflicts = mutableListOf<String>()
    val warnings = mutableListOf<String>()

    fun extractClasses(zip: ZipFile, targetDir: File, source: String): Int {
        var count = 0
        var dropped = 0
        for (entry in zip.entries().asSequence()) {
            if (entry.isDirectory) continue
            val name = entry.name
            if (name.startsWith("META-INF/")) {
                dropped++
                continue
            }
            if (name == "module-info.class") {
                dropped++
                continue
            }
            if (!name.endsWith(".class")) {
                dropped++
                continue
            }
            if (isRClass(name) || name.startsWith("_COROUTINE/")) continue
            val target = File(targetDir, name)
            if (target.exists()) {
                conflicts.add("$name:已由「${packedBy[name]}」提供,又被「$source」提供")
                continue
            }
            target.parentFile?.mkdirs()
            zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            packedBy[name] = source
            count++
        }
        if (dropped > 0) warnings.add("依赖 $source 含 $dropped 个资源 / META-INF 条目,未随包")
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
            packedBy[zipEntry.name] = "本模块"
        }
        entries.size
    }

    val moduleReserved = classesDir.walkTopDown()
        .filter { it.isFile && it.name.endsWith(".class") }
        .map { descriptorOf(it.relativeTo(classesDir).path.replace(File.separatorChar, '/')) }
        .filter { descriptor -> hostPrefixes.any { descriptor.startsWith(it) } }
        .sorted()
        .toList()
    if (moduleReserved.isNotEmpty()) {
        fail(
            "你的代码写进了宿主保留包名,真机会与宿主冲突,请改成自己的包名:\n" +
                moduleReserved.take(10).joinToString("\n") { "  - $it" }
        )
    }

    val ownBuildPath = File(projectDir, "build").canonicalPath
    val nonModuleArtifacts = configurations.getByName("releaseRuntimeClasspath").incoming.artifacts
        .filter { it.id.componentIdentifier !is ModuleComponentIdentifier && it.file.isFile }
    if (nonModuleArtifacts.isNotEmpty()) {
        println(
            "警告:${nonModuleArtifacts.size} 个依赖不是 Maven 坐标(files() 或 project() 形式),不会随插件包分发,用到它们的类会缺失:" +
                nonModuleArtifacts.joinToString { it.file.name } +
                "。请改用 Maven 坐标依赖,或把 jar 改成先发布到本地 Maven 仓库"
        )
    }
    val runtimeResolved = configurations.getByName("releaseRuntimeClasspath").incoming
        .artifactView { componentFilter { it is ModuleComponentIdentifier } }.artifacts
        .filter { it.file.isFile && !it.file.canonicalPath.startsWith(ownBuildPath) }
    var depClassCount = 0
    for (artifact in runtimeResolved.sortedBy { it.file.name }) {
        val component = artifact.id.componentIdentifier as ModuleComponentIdentifier
        if (isHostModule(component.group, component.module)) continue
        val coord = "${component.group}:${component.module}:${component.version}"
        val file = artifact.file
        when (file.extension.lowercase()) {
            "jar" -> ZipFile(file).use { zip ->
                depClassCount += extractClasses(zip, depsDir, coord)
            }
            "aar" -> {
                val innerJar = File(projectDir, "build/aar-classes/${artifact.file.name}")
                innerJar.parentFile?.mkdirs()
                var aarDropped = 0
                ZipFile(file).use { outer ->
                    for (entry in outer.entries().asSequence()) {
                        if (entry.isDirectory || entry.name == "classes.jar") continue
                        aarDropped++
                    }
                    val classesEntry = outer.getEntry("classes.jar")
                        ?: fail("依赖 $coord 是 .aar 但里面没有 classes.jar")
                    outer.getInputStream(classesEntry).use { input -> innerJar.outputStream().use { input.copyTo(it) } }
                }
                ZipFile(innerJar).use { zip ->
                    depClassCount += extractClasses(zip, depsDir, coord)
                }
                innerJar.delete()
                if (aarDropped > 0) warnings.add("依赖 $coord 是 .aar,含 $aarDropped 个资源 / 内嵌 jar / 原生库条目,未随包")
            }
            else -> warnings.add("依赖 $coord 是不支持的构件类型(.${file.extension}),未随包")
        }
    }
    warnings.forEach { println("警告:$it") }

    if (conflicts.isNotEmpty()) {
        fail(
            "不同依赖(或依赖与本模块)带同名类,无法同时打进插件包,请去掉多余的依赖:\n" +
                conflicts.take(10).joinToString("\n") { "  - $it" }
        )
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
    configurations.getByName("releaseCompileClasspath").incoming
        .artifactView { componentFilter { it is ModuleComponentIdentifier } }.files
        .filter { it.isFile && it.extension == "jar" }.forEach {
            d8Command.addAll(listOf("--classpath", it.absolutePath))
        }
    pluginApiClassesJar()?.let {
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
        val pluginInterface = "Lcom/jmwl/gostudio/pluginapi/GostudioPlugin;"
        val blocks = dumpText.split(Regex("Class #\\d+\\s*-")).drop(1)
        val entryDescriptor = "L" + entry.replace('.', '/') + ";"
        var currentBlock: String? = blocks.firstOrNull {
            it.contains(Regex("Class descriptor\\s*:\\s*'${Regex.escape(entryDescriptor)}'"))
        } ?: fail("入口类检查失败:dex 里没有 $entry。请确认 manifest.json 的 entry 与代码里的类全名一致")
        var implemented = false
        var hops = 0
        while (currentBlock != null && hops < 20) {
            val interfacesSection = currentBlock.substringAfter("Interfaces", "").substringBefore("Static fields")
            if (interfacesSection.contains("'$pluginInterface'")) {
                implemented = true
                break
            }
            val superDescriptor = Regex("Superclass\\s*:\\s*'([^']+)'").find(currentBlock)?.groupValues?.get(1)
            if (superDescriptor == null || superDescriptor == "Ljava/lang/Object;") break
            currentBlock = blocks.firstOrNull {
                it.contains(Regex("Class descriptor\\s*:\\s*'${Regex.escape(superDescriptor)}'"))
            }
            hops += 1
        }
        if (!implemented) {
            fail("入口类检查失败:$entry 及其父类都没有实现 com.jmwl.gostudio.pluginapi.GostudioPlugin")
        }
    }

    if (dumpText.contains("Landroidx/compose/material/icons/")) {
        val sources = dumpText.split(Regex("Class #\\d+\\s*-")).drop(1)
            .filter { it.contains("Landroidx/compose/material/icons/") }
            .mapNotNull { block ->
                val descriptor = Regex("Class descriptor\\s*:\\s*'([^']+)'").find(block)?.groupValues?.get(1)
                    ?: return@mapNotNull null
                packedBy[descriptor.removeSurrounding("L", ";") + ".class"]
            }
            .filterNotNull()
            .toSet()
        val fromDeps = sources.filter { it != "本模块" }
        fail(
            if (fromDeps.isEmpty()) {
                "code.jar 里引用了图标库 androidx.compose.material.icons:它不在宿主正式版的保留清单里,插件会闪退。" +
                    "请改用 ui.icon(\"图标名\") 取图标,或用 ImageVector.Builder 把图标写成代码"
            } else {
                "code.jar 里引用了图标库 androidx.compose.material.icons:它不在宿主正式版的保留清单里,插件会闪退。" +
                    "引用来自这些第三方依赖(用了图标库的 Compose 库在插件里用不了,请换掉或自己实现这部分界面):${fromDeps.joinToString()};" +
                    "自己代码里的引用请改用 ui.icon(\"图标名\") 或用 ImageVector.Builder 把图标写成代码"
            }
        )
    }

    fun addHostClasses(file: File, into: MutableSet<String>) {
        if (!file.isFile) return
        when (file.extension.lowercase()) {
            "jar" -> ZipFile(file).use { zip ->
                for (entry in zip.entries().asSequence()) {
                    if (!entry.isDirectory && entry.name.endsWith(".class") && !entry.name.startsWith("META-INF/")) {
                        into.add(descriptorOf(entry.name))
                    }
                }
            }
            "aar" -> {
                val innerJar = File(projectDir, "build/aar-classes/host-${file.name}")
                innerJar.parentFile?.mkdirs()
                ZipFile(file).use { outer ->
                    val classesEntry = outer.getEntry("classes.jar") ?: return
                    outer.getInputStream(classesEntry).use { input -> innerJar.outputStream().use { input.copyTo(it) } }
                }
                ZipFile(innerJar).use { zip ->
                    for (entry in zip.entries().asSequence()) {
                        if (!entry.isDirectory && entry.name.endsWith(".class") && !entry.name.startsWith("META-INF/")) {
                            into.add(descriptorOf(entry.name))
                        }
                    }
                }
                innerJar.delete()
            }
        }
    }

    val hostProvidedTypes = mutableSetOf<String>()
    ZipFile(resolveAndroidJar(sdk)).use { zip ->
        for (entry in zip.entries().asSequence()) {
            if (!entry.isDirectory && entry.name.endsWith(".class")) hostProvidedTypes.add(descriptorOf(entry.name))
        }
    }
    for (configName in listOf("releaseCompileClasspath", "releaseRuntimeClasspath")) {
        for (artifact in configurations.getByName(configName).incoming
            .artifactView { componentFilter { it is ModuleComponentIdentifier } }.artifacts) {
            val component = artifact.id.componentIdentifier
            if (component is ModuleComponentIdentifier && isHostModule(component.group, component.module)) {
                addHostClasses(artifact.file, hostProvidedTypes)
            }
        }
        pluginApiClassesJar(configName)?.let { addHostClasses(it, hostProvidedTypes) }
    }
    addHostClasses(File(rootDir, "modules/plugin-api/build/intermediates/aar_main_jar/release/classes.jar"), hostProvidedTypes)
    uiKitClassesJar()?.let { addHostClasses(it, hostProvidedTypes) }
    val moduleDescriptors = packedBy.filterValues { it == "本模块" }.map { descriptorOf(it.key) }.toSet()
    val host_r_prefixes = listOf(
        "Lcom/google/android/material/R",
        "Landroidx/appcompat/R",
        "Landroidx/core/R",
        "Landroidx/activity/R",
        "Landroidx/lifecycle/R",
        "Landroidx/drawerlayout/R",
        "Landroidx/cardview/R"
    )
    fun is_host_r_class(descriptor: String): Boolean =
        descriptor.endsWith(";") && host_r_prefixes.any { prefix ->
            descriptor.startsWith(prefix) &&
                (descriptor.length == prefix.length + 1 || descriptor[prefix.length] == '$')
        }
    val moduleMissing = sortedSetOf<String>()
    val depMissing = mutableListOf<Pair<String, String>>()
    for (block in dumpText.split(Regex("Class #\\d+\\s*-")).drop(1)) {
        val descriptor = Regex("Class descriptor\\s*:\\s*'([^']+)'").find(block)?.groupValues[1] ?: continue
        val missing = Regex("L[\\w$/]+;").findAll(block).map { it.value }
            .filter { it !in definedClasses && it !in hostProvidedTypes && !is_host_r_class(it) }
            .toSortedSet()
        if (missing.isEmpty()) continue
        if (descriptor in moduleDescriptors) moduleMissing.addAll(missing)
        else missing.forEach { depMissing.add(descriptor to it) }
    }
    if (moduleMissing.isNotEmpty()) {
        fail(
            "code.jar 引用了 dex 里没有定义、宿主也不会提供的类,真机运行会 NoClassDefFoundError。" +
                "常见原因:把宿主没有的库写成了 compileOnly,或依赖没有被正确打包。未定义的类型:\n" +
                moduleMissing.take(20).joinToString("\n") { "  - $it" }
        )
    }
    if (depMissing.isNotEmpty()) {
        println("警告:${depMissing.size} 处依赖内部引用了谁也不提供的类型,可能是库在探测可选依赖,请自行确认:")
        depMissing.take(10).forEach { (from, type) -> println("  - $from 引用 $type") }
    }

    println("本模块类 $moduleClassCount 个,依赖类 $depClassCount 个(宿主自带构件与 R 类已排除)")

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
    distDir.listFiles()?.filter { it.isFile && it.name.endsWith(".zip") }?.forEach { it.delete() }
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
    tasks.register("buildPluginZip") {
        group = "build"
        description = "编译插件、做打包校验并打出 build/plugin-dist/<id>-<版本>.zip"
        dependsOn(bundleJar)
        inputs.files(bundleJar.map { it.outputs.files })
        inputs.files(configurations.getByName("releaseRuntimeClasspath"))
        inputs.property("pluginBuildToolsDir", provider { resolveBuildTools(resolveSdk()).absolutePath })
        inputs.property("pluginAndroidJar", provider { resolveAndroidJar(resolveSdk()).absolutePath })
        inputs.file(manifestFile)
        if (assetsSource.isDirectory) inputs.dir(assetsSource)
        outputs.dir(distDir)
        doLast {
            packagePlugin(bundleJar)
        }
    }
}
