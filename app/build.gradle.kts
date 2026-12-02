import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    kotlin("kapt")
}

val builtin_code_plugin_modules = listOf(
    "app-ui" to "com.gostudio.appui",
    "ai-assistant" to "com.gostudio.ai",
    "git" to "com.gostudio.git",
    "learn" to "com.gostudio.learn",
    "json-to-go" to "com.gostudio.jsontogo"
)

fun builtin_zip_version(name: String, plugin_id: String): List<Int> =
    name.removePrefix("$plugin_id-").removeSuffix(".zip").split(".").map { part ->
        part.toIntOrNull() ?: 0
    }

fun builtin_zip_newer(left: List<Int>, right: List<Int>): Boolean {
    for (index in left.indices) {
        val a = left[index]
        val b = right.getOrElse(index) { 0 }
        if (a != b) return a > b
    }
    return left.size > right.size
}

val prepareBuiltinPluginAssets = tasks.register("prepareBuiltinPluginAssets") {
    val outputDir = layout.buildDirectory.dir("generated/pluginsAssets/plugins-code")
    val plugin_dists = builtin_code_plugin_modules.map { (module, plugin_id) ->
        dependsOn(":plugins:$module:buildPluginZip")
        val dist = rootProject.projectDir.resolve("plugins/$module/build/plugin-dist")
        inputs.dir(dist)
        Triple(module, plugin_id, dist)
    }
    outputs.dir(outputDir)
    doLast {
        val target = outputDir.get().asFile
        target.deleteRecursively()
        target.mkdirs()
        for ((module, plugin_id, dist) in plugin_dists) {
            var zip: File? = null
            var zip_version: List<Int> = emptyList()
            for (file in dist.listFiles()?.filter { it.isFile && it.name.startsWith("$plugin_id-") && it.name.endsWith(".zip") } ?: emptyList()) {
                val version = builtin_zip_version(file.name, plugin_id)
                if (zip == null || builtin_zip_newer(version, zip_version)) {
                    zip = file
                    zip_version = version
                }
            }
            val picked = zip ?: throw GradleException(
                "找不到内置插件 $plugin_id 的插件包:先构建 :plugins:$module:buildPluginZip(${dist.absolutePath})"
            )
            picked.copyTo(File(target, "$plugin_id.zip"), overwrite = true)
        }
    }
}

afterEvaluate {
    tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
        dependsOn(prepareBuiltinPluginAssets)
    }
    tasks.matching { it.name == "preBuild" }.configureEach {
        dependsOn(prepareBuiltinPluginAssets)
    }
}

android {
    namespace = "com.jmwl.gostudio"
    compileSdk = 36

    sourceSets {
        getByName("main") {
            assets.srcDir(layout.buildDirectory.dir("generated/pluginsAssets"))
        }
    }

    androidResources {
        noCompress += "zip"
    }


    defaultConfig {
        applicationId = "com.jmwl.gostudio"
        minSdk = 26
        targetSdk = 28
        versionCode = 128
        versionName = "1.0.22"

        ndk {
            abiFilters.add("arm64-v8a")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    
    buildFeatures {
        compose = true
        viewBinding = true
        buildConfig = true
    }
    
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
    
    lint {
        disable.add("ExpiredTargetSdkVersion")
    }
    
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    
    signingConfigs {
        // 从 local.properties 读取签名信息（该文件已被 .gitignore 排除，不会入库）
        // 缺失任何一项时，不创建 release 签名配置 —— release 将降级为 debug 签名
        val props = rootProject.file("local.properties")
        val signProps = if (props.exists()) {
            Properties().apply { props.inputStream().use { load(it) } }
        } else null

        val storePath = signProps?.getProperty("GOSTUDIO_KEYSTORE_PATH")
        val keyAlias = signProps?.getProperty("GOSTUDIO_KEY_ALIAS")
        val keyPassword = signProps?.getProperty("GOSTUDIO_KEY_PASSWORD")
        val storePassword = signProps?.getProperty("GOSTUDIO_STORE_PASSWORD")

        if (storePath != null && keyAlias != null && keyPassword != null && storePassword != null) {
            create("release") {
                this.keyAlias = keyAlias
                this.keyPassword = keyPassword
                this.storePassword = storePassword
                storeFile = rootProject.file(storePath)
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }

        getByName("release") {
            // 仅在 release 签名配置存在时才启用签名，否则使用 debug 签名（降级）
            signingConfig = signingConfigs.findByName("release")
            // R8 裁剪 + 资源收缩：keep 规则见 proguard-rules.pro
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget("17"))
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    // 导入项目：SAF 目录选择结果的遍历读取（DocumentFile）
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.android.tools.build:apksig:8.5.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.google.truth:truth:1.4.5")
    testImplementation(libs.commons.codec)
    // 单元测试里替换 Android 的 org.json 空桩（默认 stub 调用即抛异常）
    testImplementation("org.json:json:20240303")
    // 单元测试里提供 XmlPullParser 真实实现（布局解析相关逻辑的 JVM 测试）
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("org.eclipse.lsp4j:org.eclipse.lsp4j:1.0.0")
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.apache.commons.compress)
    implementation(libs.xz)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.material.icons.extended)
    
    implementation(libs.permissions.dispatcher)
    kapt(libs.permissions.dispatcher.processor)
    
    implementation(project(":modules:terminal-view"))
    implementation(project(":modules:editor-core"))
    implementation(project(":modules:project-file-tree"))
    implementation(project(":modules:toolchain-runtime"))
    implementation(project(":modules:plugin-api"))
    implementation(project(":modules:plugin-runtime"))
    implementation(project(":modules:gopls-lsp"))
    implementation(project(":modules:sora-editor"))
    implementation(project(":modules:sora-language-textmate"))
    implementation(project(":modules:sora-oniguruma-native"))
    implementation(project(":modules:ui-kit"))
    
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // AI 助手:加密存储 API key
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
