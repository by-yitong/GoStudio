plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.jmwl.gostudio.shell"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jmwl.gostudio.shell"
        minSdk = 26
        // 28 以下允许执行应用私有目录中的文件（W^X 限制）
        targetSdk = 28
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters.add("arm64-v8a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            lint { checkReleaseBuilds = false }
        }
    }
    lint { abortOnError = false }

    // 模板 manifest 写入 android:extractNativeLibs="true"：打包器注入的
    // libgobin.so 走「安装器解压到 nativeLibraryDir」，无需对齐压缩约束
    packaging {
        jniLibs {
            useLegacyPackaging = true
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
    // 打包视觉与预览端 Material 3 对齐（预览宿主是 AppCompatActivity +
    // Theme.Material3.DayNight.NoActionBar，loader 用 MaterialButton/MaterialTextView）。
    // 代价：每个打包出的 APK 体积增加约 1.5~2.5MB，用户已接受该取舍。
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
}
