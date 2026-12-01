package com.gostudio.appui.runtime

import com.android.apksig.apk.ApkUtils
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class binary_manifest_editor_test {

    private fun template_manifest(): ByteArray {
        val apk = File("plugin-assets/apkpack/shell-template.apk")
        ZipFile(apk).use { zip ->
            return zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes()
        }
    }

    @Test
    fun `rewritten manifest stays parseable by apksig`() {
        val rewritten = binary_manifest_editor.replace_strings(
            template_manifest(),
            mapOf(
                "App" to "我的应用",
                "com.jmwl.gostudio.shell" to "com.example.packed",
                "1.0" to "2.3"
            )
        )

        val min_sdk = ApkUtils.getMinSdkVersionFromBinaryAndroidManifest(little_endian(rewritten))
        assertThat(min_sdk).isGreaterThan(0)

        assertThat(
            ApkUtils.getPackageNameFromBinaryAndroidManifest(little_endian(rewritten))
        ).isEqualTo("com.example.packed")

        assertThat(
            ApkUtils.getVersionCodeFromBinaryAndroidManifest(little_endian(rewritten))
        ).isGreaterThan(0)
    }

    @Test
    fun `rewritten manifest keeps a consistent chunk structure`() {
        val rewritten = binary_manifest_editor.replace_strings(
            template_manifest(),
            mapOf("App" to "一个很长很长很长很长很长很长的应用名称用于验证池重建")
        )

        val buffer = little_endian(rewritten)
        assertThat(buffer.short.toInt() and 0xFFFF).isEqualTo(0x0003)
        assertThat(buffer.short.toInt() and 0xFFFF).isEqualTo(8)
        assertThat(buffer.int).isEqualTo(rewritten.size)

        buffer.position(8)
        assertThat(buffer.short.toInt() and 0xFFFF).isEqualTo(0x0001)
        val pool_size = buffer.int
        assertThat(pool_size % 4).isEqualTo(0)

        var offset = 8
        while (offset < rewritten.size) {
            buffer.position(offset)
            buffer.short
            buffer.short
            val size = buffer.int
            assertThat(size).isAtLeast(8)
            offset += size
        }
        assertThat(offset).isEqualTo(rewritten.size)
    }

    @Test
    fun `no matching replacements returns original bytes`() {
        val manifest = template_manifest()
        val result = binary_manifest_editor.replace_strings(
            manifest,
            mapOf("不存在的字符串" to "x")
        )
        assertThat(result).isEqualTo(manifest)
    }

    @Test
    fun `package prefix swap rewrites package strings but keeps shell class`() {
        val rewritten = binary_manifest_editor.replace_strings(
            template_manifest(),
            replacements = mapOf("com.jmwl.gostudio.shell" to "com.example.packed"),
            prefix_replacements = mapOf("com.jmwl.gostudio.shell" to "com.example.packed"),
            protected_strings = setOf("com.jmwl.gostudio.shell.shell_activity")
        )

        val strings = pool_strings(rewritten)
        assertThat(strings).contains("com.example.packed")
        assertThat(strings).doesNotContain("com.jmwl.gostudio.shell")
        assertThat(strings).contains("com.jmwl.gostudio.shell.shell_activity")

        assertThat(
            ApkUtils.getPackageNameFromBinaryAndroidManifest(little_endian(rewritten))
        ).isEqualTo("com.example.packed")
    }

    @Test
    fun `set_version_code patches the manifest versionCode in place`() {
        val rewritten = binary_manifest_editor.replace_strings(
            template_manifest(),
            replacements = mapOf("com.jmwl.gostudio.shell" to "com.example.packed"),
            prefix_replacements = mapOf("com.jmwl.gostudio.shell" to "com.example.packed"),
            protected_strings = setOf("com.jmwl.gostudio.shell.shell_activity")
        )
        val patched = binary_manifest_editor.set_version_code(rewritten, 107)

        assertThat(
            ApkUtils.getVersionCodeFromBinaryAndroidManifest(little_endian(patched))
        ).isEqualTo(107)
        assertThat(
            ApkUtils.getPackageNameFromBinaryAndroidManifest(little_endian(patched))
        ).isEqualTo("com.example.packed")

        assertThat(patched.size).isEqualTo(rewritten.size)

        val buffer = little_endian(patched)
        var offset = 8
        while (offset < patched.size) {
            buffer.position(offset)
            buffer.short
            buffer.short
            val size = buffer.int
            assertThat(size).isAtLeast(8)
            offset += size
        }
        assertThat(offset).isEqualTo(patched.size)
    }

    @Test
    fun `template declares the built-in permissions`() {
        assertThat(managed_permissions(template_manifest())).containsExactly(
            "android.permission.INTERNET" to null, "android.permission.ACCESS_NETWORK_STATE" to null,
            "android.permission.SYSTEM_ALERT_WINDOW" to null, "android.permission.VIBRATE" to null,
            "android.permission.WRITE_EXTERNAL_STORAGE" to 28
        ).inOrder()
        assertThat(permission_entries(template_manifest()).map { it.first }).contains(
            "com.jmwl.gostudio.shell.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        )
    }

    @Test
    fun `set_permissions replaces the whole permission list in the given order`() {
        val manifest = binary_manifest_editor.replace_strings(
            template_manifest(),
            replacements = mapOf("com.jmwl.gostudio.shell" to "com.example.packed"),
            prefix_replacements = mapOf("com.jmwl.gostudio.shell" to "com.example.packed"),
            protected_strings = setOf("com.jmwl.gostudio.shell.shell_activity")
        )
        val rewritten = binary_manifest_editor.set_permissions(
            manifest,
            listOf(
                binary_manifest_editor.manifest_permission("android.permission.CAMERA"),
                binary_manifest_editor.manifest_permission("android.permission.INTERNET"),
                binary_manifest_editor.manifest_permission(
                    "android.permission.WRITE_EXTERNAL_STORAGE", max_sdk = 28
                ),
                binary_manifest_editor.manifest_permission("android.permission.POST_NOTIFICATIONS")
            )
        )

        assertThat(managed_permissions(rewritten)).containsExactly(
            "android.permission.CAMERA" to null, "android.permission.INTERNET" to null,
            "android.permission.WRITE_EXTERNAL_STORAGE" to 28, "android.permission.POST_NOTIFICATIONS" to null
        ).inOrder()
        assertThat(permission_entries(rewritten).map { it.first }).contains(
            "com.example.packed.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        )
        assertThat(ApkUtils.getPackageNameFromBinaryAndroidManifest(little_endian(rewritten)))
            .isEqualTo("com.example.packed")
        assertThat(ApkUtils.getVersionCodeFromBinaryAndroidManifest(little_endian(rewritten))).isGreaterThan(0)

        assertThat(chunks_are_consistent(rewritten)).isTrue()
        val again = binary_manifest_editor.set_permissions(
            rewritten,
            listOf(binary_manifest_editor.manifest_permission("android.permission.READ_EXTERNAL_STORAGE", max_sdk = 32))
        )
        assertThat(managed_permissions(again)).containsExactly("android.permission.READ_EXTERNAL_STORAGE" to 32)
        assertThat(permission_entries(again).map { it.first }).contains(
            "com.example.packed.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        )
        assertThat(chunks_are_consistent(again)).isTrue()
    }

    @Test
    fun `set_permissions with an empty list removes every permission and keeps the manifest readable`() {
        val rewritten = binary_manifest_editor.set_permissions(template_manifest(), emptyList())

        assertThat(managed_permissions(rewritten)).isEmpty()
        assertThat(pool_strings(rewritten)).contains("com.jmwl.gostudio.shell.shell_activity")
        assertThat(chunks_are_consistent(rewritten)).isTrue()
        assertThat(
            ApkUtils.getMinSdkVersionFromBinaryAndroidManifest(little_endian(rewritten))
        ).isGreaterThan(0)
    }

    @Test
    fun `set_permissions rejects names that are not permission names`() {
        assertThrows(IllegalStateException::class.java) {
            binary_manifest_editor.set_permissions(
                template_manifest(),
                listOf(binary_manifest_editor.manifest_permission("android.permission.CAMERA\""))
            )
        }
    }

    private fun chunks_are_consistent(manifest: ByteArray): Boolean {
        val buffer = little_endian(manifest)
        if (buffer.short.toInt() != 0x0003) return false
        buffer.short
        if (buffer.int != manifest.size) return false
        var offset = 8
        while (offset < manifest.size) {
            buffer.position(offset)
            buffer.short
            buffer.short
            val size = buffer.int
            if (size < 8) return false
            offset += size
        }
        return offset == manifest.size
    }
}
