package com.jmwl.gostudio.project

data class app_permission_option(
    val name: String,
    val label: String,
    val detail: String = "",
    val max_sdk: Int? = null,
    val built_in: Boolean = false
)

object app_permissions {

    val options: List<app_permission_option> = listOf(
        app_permission_option("android.permission.INTERNET", "访问网络", "WebView 加载网页要用", built_in = true),
        app_permission_option("android.permission.ACCESS_NETWORK_STATE", "查看网络状态", built_in = true),
        app_permission_option("android.permission.VIBRATE", "振动", built_in = true),
        app_permission_option(
            "android.permission.SYSTEM_ALERT_WINDOW", "悬浮窗", "显示在其他应用上层;应用商店对这一项有审核要求",
            built_in = true
        ),
        app_permission_option(
            "android.permission.WRITE_EXTERNAL_STORAGE", "写入存储", "只在 Android 9 及以下生效,保存图片到相册要用",
            max_sdk = 28, built_in = true
        ),
        app_permission_option("android.permission.READ_EXTERNAL_STORAGE", "读取存储", "只在 Android 12 及以下生效", max_sdk = 32),
        app_permission_option("android.permission.READ_MEDIA_IMAGES", "读取相册图片", "Android 13 及以上"),
        app_permission_option("android.permission.READ_MEDIA_VIDEO", "读取相册视频", "Android 13 及以上"),
        app_permission_option("android.permission.READ_MEDIA_AUDIO", "读取相册音乐", "Android 13 及以上"),
        app_permission_option("android.permission.CAMERA", "相机"),
        app_permission_option("android.permission.RECORD_AUDIO", "录音"),
        app_permission_option("android.permission.ACCESS_FINE_LOCATION", "精确定位"),
        app_permission_option("android.permission.ACCESS_COARSE_LOCATION", "粗略定位"),
        app_permission_option("android.permission.POST_NOTIFICATIONS", "发送通知", "Android 13 及以上"),
        app_permission_option("android.permission.FOREGROUND_SERVICE", "前台服务"),
        app_permission_option("android.permission.WAKE_LOCK", "保持唤醒"),
        app_permission_option("android.permission.READ_PHONE_STATE", "读取设备信息"),
        app_permission_option("android.permission.CALL_PHONE", "拨打电话"),
        app_permission_option("android.permission.READ_CONTACTS", "读取联系人"),
        app_permission_option("android.permission.NFC", "NFC"),
        app_permission_option("android.permission.MODIFY_AUDIO_SETTINGS", "调整音量"),
        app_permission_option("android.permission.BLUETOOTH_CONNECT", "连接蓝牙设备", "Android 12 及以上"),
        app_permission_option("android.permission.ACCESS_WIFI_STATE", "查看 Wi-Fi 状态"),
        app_permission_option("android.permission.CHANGE_WIFI_STATE", "开关 Wi-Fi"),
        app_permission_option(
            "android.permission.REQUEST_INSTALL_PACKAGES", "安装应用", "应用商店对这一项有审核要求"
        ),
        app_permission_option("android.permission.USE_BIOMETRIC", "生物识别")
    )

    val default_permissions: List<String> = options.filter { it.built_in }.map { it.name }

    private val permission_name = Regex("^[A-Za-z0-9_.]+$")
    private const val android_prefix = "android.permission."

    fun is_valid_name(name: String): Boolean = permission_name.matches(name)

    fun full_name(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return if ('.' in trimmed) trimmed else android_prefix + trimmed
    }

    fun max_sdk_of(name: String): Int? = options.firstOrNull { it.name == name }?.max_sdk

    fun display_name(name: String): String =
        options.firstOrNull { it.name == name }?.label ?: name.removePrefix(android_prefix)

    fun custom_names(selected: Collection<String>): List<String> =
        selected.filter { name -> options.none { it.name == name } }

    fun ordered(selected: Collection<String>): List<String> =
        options.map { it.name }.filter { it in selected } + custom_names(selected).filter(app_permissions::is_valid_name).distinct()
}
