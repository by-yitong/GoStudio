pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "gostudio-plugin-demo-everything"

val projectLocalProperties = java.io.File(rootDir, "local.properties")
if (!projectLocalProperties.isFile) {
    var dir = rootDir.parentFile
    while (dir != null && !projectLocalProperties.isFile) {
        val candidate = java.io.File(dir, "local.properties")
        if (candidate.isFile) {
            val props = java.util.Properties()
            runCatching { candidate.inputStream().use { props.load(it) } }
            val sdkDir = props.getProperty("sdk.dir")?.trim().orEmpty()
            if (sdkDir.isNotEmpty() && java.io.File(sdkDir).isDirectory) {
                val generated = java.util.Properties()
                generated.setProperty("sdk.dir", sdkDir)
                projectLocalProperties.outputStream().use { generated.store(it, null) }
                println("已按 ${candidate.absolutePath} 生成 ${projectLocalProperties.absolutePath}(sdk.dir=$sdkDir)")
            }
        }
        dir = dir.parentFile
    }
}
if (!projectLocalProperties.isFile && System.getenv("ANDROID_HOME").isNullOrBlank() && System.getenv("ANDROID_SDK_ROOT").isNullOrBlank()) {
    throw GradleException("找不到 Android SDK:请设置环境变量 ANDROID_HOME,或在本工程目录新建 local.properties,写一行 sdk.dir=<Android SDK 的路径>")
}
