package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.plugins.host.memory_prefs
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class project_signing_store_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val project = "/home/gostudio/projects/my-app"

    private val store: project_signing_store by lazy {
        project_signing_store(memory_prefs(), tmp.newFolder("store"))
    }

    private fun fixture(name: String): File {
        val file = tmp.newFile(name.replace('.', '_') + "_" + System.nanoTime())
        javaClass.classLoader!!.getResourceAsStream("signing/$name")!!.use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        return file
    }

    private fun signing(
        file_name: String = "my-release.p12",
        alias: String = "app",
        store_password: String = "teststore",
        key_password: String = "testkey"
    ) = project_signing(file_name, alias, store_password, key_password)

    @Test
    fun `没配签名的项目打包参数是空表`() {
        assertThat(store.read(project)).isNull()
        assertThat(store.pack_params(project)).isEmpty()
    }

    @Test
    fun `保存选中的签名文件后 打包参数指向私有目录里的那一份`() {
        val store = this.store
        val picked = fixture("test-signing.p12")

        val failure = store.save(project, signing(), picked)

        assertThat(failure).isNull()
        assertThat(store.read(project)).isEqualTo(signing())
        val keystore = store.keystore_file(project)
        assertThat(keystore.isFile).isTrue()
        assertArrayEquals(picked.readBytes(), keystore.readBytes())
        assertThat(keystore.parentFile!!.list()!!.toList()).containsExactly("keystore")
        assertThat(store.pack_params(project)).containsExactly(
            project_signing_store.PARAM_KEYSTORE, keystore.absolutePath,
            project_signing_store.PARAM_STORE_PASSWORD, "teststore",
            project_signing_store.PARAM_ALIAS, "app",
            project_signing_store.PARAM_KEY_PASSWORD, "testkey"
        )
    }

    @Test
    fun `口令或别名不对时保存被拒 已存的签名和文件都原样不动`() {
        val store = this.store
        val first = fixture("test-signing.p12")
        store.save(project, signing(), first)
        val saved_keystore = store.keystore_file(project).readBytes()

        val wrong_store = store.save(project, signing(store_password = "wrong"), fixture("test-signing-legacy.bin"))
        assertThat(wrong_store).contains("口令不对")
        val wrong_alias = store.save(project, signing(alias = "nobody", store_password = "jkspass", key_password = "jkskey"), fixture("test-signing-legacy.bin"))
        assertThat(wrong_alias).contains("别名")
        val wrong_key = store.save(project, signing(key_password = "nope"), null)
        assertThat(wrong_key).contains("密钥口令不对")

        assertThat(store.read(project)).isEqualTo(signing())
        assertArrayEquals(saved_keystore, store.keystore_file(project).readBytes())
        assertThat(store.keystore_file(project).parentFile!!.list()!!.toList()).containsExactly("keystore")
    }

    @Test
    fun `只改口令和别名时不换文件 别名留空取第一个条目`() {
        val store = this.store
        val first = store.save(
            project,
            signing(file_name = "same.p12", alias = "release", store_password = "samepass", key_password = "samepass"),
            fixture("test-signing-same-pass.p12")
        )

        assertThat(first).isNull()
        val saved_keystore = store.keystore_file(project).readBytes()

        val failure = store.save(project, signing(file_name = "same.p12", alias = "", store_password = "samepass", key_password = ""), null)

        assertThat(failure).isNull()
        assertArrayEquals(saved_keystore, store.keystore_file(project).readBytes())
        assertThat(store.read(project)!!.alias).isEmpty()
        assertThat(store.pack_params(project)[project_signing_store.PARAM_KEY_PASSWORD]).isEmpty()
    }

    @Test
    fun `没填密钥库口令 或没有可选的文件时 直接说明原因`() {
        val store = this.store

        assertThat(store.save(project, signing(store_password = ""), fixture("test-signing.p12")))
            .isEqualTo("请填写密钥库口令")
        assertThat(store.save(project, signing(), null)).isEqualTo("请先选择签名文件")
        assertThat(store.read(project)).isNull()
    }

    @Test
    fun `清除后回到默认签名 文件一并删掉`() {
        val store = this.store
        store.save(project, signing(), fixture("test-signing.p12"))

        store.clear(project)

        assertThat(store.read(project)).isNull()
        assertThat(store.pack_params(project)).isEmpty()
        assertThat(store.keystore_file(project).parentFile!!.exists()).isFalse()
    }

    @Test
    fun `配置文件被删掉后不再把失效的路径交给打包`() {
        val store = this.store
        store.save(project, signing(), fixture("test-signing.p12"))

        store.keystore_file(project).delete()

        assertThat(store.pack_params(project)).isEmpty()
        assertThat(store.save(project, signing(), null)).isEqualTo("请先选择签名文件")
    }

    @Test
    fun `不同项目各存各的 路径写法不同也算同一个`() {
        assertThat(project_signing_store.key_of("/home/gostudio/projects/my-app/"))
            .isEqualTo(project_signing_store.key_of("/home/gostudio/projects/./my-app"))
        assertThat(project_signing_store.key_of("/home/gostudio/projects/my-app"))
            .isNotEqualTo(project_signing_store.key_of("/home/gostudio/projects/other"))

        val store = this.store
        store.save(project, signing(), fixture("test-signing.p12"))

        assertThat(store.read("/home/gostudio/projects/other")).isNull()
        assertThat(store.pack_params("/home/gostudio/projects/other")).isEmpty()
        assertThat(store.read(project)).isEqualTo(signing())
    }

    @Test
    fun `三种签名文件都能认出来 密钥口令留空时用密钥库口令`() {
        assertThat(keystore_problem(fixture("test-signing.p12"), "teststore", "app", "testkey")).isNull()
        assertThat(keystore_problem(fixture("test-signing.p12"), "teststore", "", "testkey")).isNull()
        assertThat(keystore_problem(fixture("test-signing-same-pass.p12"), "samepass", "", "")).isNull()
        assertThat(keystore_problem(fixture("test-signing.p12"), "teststore", "", "")).contains("密钥口令不对")
        assertThat(keystore_problem(fixture("test-signing-legacy.bin"), "jkspass", "legacy", "jkskey")).isNull()
        assertThat(keystore_problem(fixture("test-signing-legacy.bin"), "jkspass", "", "jkskey")).isNull()

        assertThat(keystore_problem(File(tmp.root, "missing.p12"), "x", "app", "key")).contains("不存在")
        assertThat(keystore_problem(fixture("test-signing.p12"), "nope", "app", "testkey")).contains("口令不对")
        assertThat(keystore_problem(fixture("test-signing.p12"), "teststore", "ghost", "testkey")).contains("别名")
        assertThat(keystore_problem(fixture("test-signing.p12"), "teststore", "app", "nope")).contains("密钥口令不对")
        assertThat(keystore_problem(fixture("test-signing-legacy.bin"), "teststore", "legacy", "testkey")).contains("口令不对")
    }
}
