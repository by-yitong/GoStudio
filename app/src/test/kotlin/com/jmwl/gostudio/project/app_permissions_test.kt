package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class app_permissions_test {

    @Test
    fun `清单里的权限名不重复 默认权限就是壳自带的那五项`() {
        val names = app_permissions.options.map { it.name }

        assertThat(names.distinct()).isEqualTo(names)
        assertThat(app_permissions.default_permissions).containsExactly(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.VIBRATE",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.WRITE_EXTERNAL_STORAGE"
        ).inOrder()
    }

    @Test
    fun `勾选结果按清单顺序存 其他权限排在后面 重复和写坏的不要`() {
        val ordered = app_permissions.ordered(
            listOf(
                "android.permission.CAMERA",
                "com.example.CUSTOM",
                "android.permission.INTERNET",
                "android.permission.CAMERA",
                "带空格 的权限",
                "android.permission.CAMERA"
            )
        )

        assertThat(ordered).containsExactly(
            "android.permission.INTERNET", "android.permission.CAMERA", "com.example.CUSTOM"
        ).inOrder()
        assertThat(app_permissions.custom_names(ordered)).containsExactly("com.example.CUSTOM")
    }

    @Test
    fun `只写名字时补成 android 前缀 写了全名就原样用`() {
        assertThat(app_permissions.full_name("")).isNull()
        assertThat(app_permissions.full_name("   ")).isNull()
        assertThat(app_permissions.full_name(" CAMERA ")).isEqualTo("android.permission.CAMERA")
        assertThat(app_permissions.full_name("com.example.CUSTOM")).isEqualTo("com.example.CUSTOM")
    }

    @Test
    fun `显示名和版本上限从清单里查 查不到就显示去掉前缀的名字`() {
        assertThat(app_permissions.display_name("android.permission.CAMERA")).isEqualTo("相机")
        assertThat(app_permissions.display_name("android.permission.MINE")).isEqualTo("MINE")
        assertThat(app_permissions.display_name("com.example.CUSTOM")).isEqualTo("com.example.CUSTOM")
        assertThat(app_permissions.max_sdk_of("android.permission.WRITE_EXTERNAL_STORAGE")).isEqualTo(28)
        assertThat(app_permissions.max_sdk_of("android.permission.READ_EXTERNAL_STORAGE")).isEqualTo(32)
        assertThat(app_permissions.max_sdk_of("android.permission.CAMERA")).isNull()
        assertThat(app_permissions.is_valid_name("android.permission.CAMERA")).isTrue()
        assertThat(app_permissions.is_valid_name("android.permission.CAM ERA")).isFalse()
    }
}
