plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.jmwl.gostudio.pluginapi"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget("17"))
            freeCompilerArgs.add("-java-parameters")
        }
    }
}

dependencies {
    compileOnly(platform(libs.androidx.compose.bom))
    compileOnly(libs.androidx.compose.runtime)
    compileOnly(libs.androidx.ui)
    compileOnly(libs.androidx.ui.graphics)
    compileOnly(libs.kotlinx.coroutines.core)
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.google.truth:truth:1.4.5")
    testImplementation(kotlin("reflect"))
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.runtime)
    testImplementation(libs.androidx.ui)
    testImplementation(libs.androidx.ui.graphics)
}

afterEvaluate {
    val bundleApiJar = tasks.named("bundleLibCompileToJarRelease")
    tasks.register<Copy>("exportSdk") {
        group = "build"
        description = "把插件接口 jar 复制为插件开发模板的 libs/plugin-api.jar"
        dependsOn(bundleApiJar)
        from(bundleApiJar)
        into(rootProject.layout.projectDirectory.dir("examples/plugins-kotlin/template/libs"))
        rename { "plugin-api.jar" }
    }
}
