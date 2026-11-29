package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.plugins.plugin_instance
import com.jmwl.gostudio.plugins.plugin_manifest
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class plugin_peers_service_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `只列出已启用且兼容的其他插件 停用 不兼容 自己都不算`() {
        val with_skills = tmp.newFolder("a")
        File(with_skills, "skills").mkdirs()
        val instances = listOf(
            instance("com.zeta.a", "甲", "1.2.0", with_skills, enabled = true, compatible = true),
            instance("com.alpha.b", "乙", "2.0.0", tmp.newFolder("b"), enabled = true, compatible = true),
            instance("com.c", "丙", "1.0.0", tmp.newFolder("c"), enabled = false, compatible = true),
            instance("com.d", "丁", "1.0.0", tmp.newFolder("d"), enabled = true, compatible = false),
            instance("com.self", "自己", "1.0.0", tmp.newFolder("s"), enabled = true, compatible = true),
        )

        val peers = peer_plugins_of(instances, "com.self")

        assertThat(peers.map { it.id }).containsExactly("com.zeta.a", "com.alpha.b").inOrder()
        assertThat(peers[0].name).isEqualTo("甲")
        assertThat(peers[0].version).isEqualTo("1.2.0")
        assertThat(peers[0].dir).isEqualTo(with_skills)
        assertThat(peers[0].skillsDir).isEqualTo(File(with_skills, "skills"))
        assertThat(peers[1].skillsDir).isNull()
    }

    @Test
    fun `没有其他插件时返回空列表`() {
        assertThat(peer_plugins_of(emptyList(), "com.self")).isEmpty()
    }

    private fun instance(
        id: String,
        name: String,
        version: String,
        dir: File,
        enabled: Boolean,
        compatible: Boolean,
    ) = plugin_instance(
        manifest = plugin_manifest(id = id, name = name, version = version),
        dir = dir,
        enabled = enabled,
        compatible = compatible
    )
}
