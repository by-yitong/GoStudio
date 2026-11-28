package com.gostudio.appui

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class app_project_config_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `包名合法时原样使用`() {
        assertThat(effective_package_name(" com.example.todo_1 ", "随便")).isEqualTo("com.example.todo_1")
    }

    @Test
    fun `包名为空或不合法时用项目名兜底`() {
        assertThat(effective_package_name("", "Todo List")).isEqualTo("com.gs.todolist")
        assertThat(effective_package_name("", "my_site")).isEqualTo("com.gs.my_site")
        assertThat(effective_package_name("", "_site")).isEqualTo("com.gs.app_site")
        assertThat(effective_package_name("1bad.Name", "Demo")).isEqualTo("com.gs.demo")
        assertThat(effective_package_name("", "我的应用")).isEqualTo("com.gs.app")
        assertThat(effective_package_name("", "2DoThings")).isEqualTo("com.gs.app2dothings")
        for (project_name in listOf("我的应用", "123", "a b", "Todo")) {
            assertThat(valid_android_package_name(effective_package_name("", project_name))).isTrue()
        }
    }

    @Test
    fun `宿主内运行的二进制固定叫 bin 目录下的 app`() {
        val root = tmp.newFolder("我的应用")

        val binary = host_binary_file(root)

        assertThat(binary.relativeTo(root).invariantSeparatorsPath).isEqualTo("bin/app")
        assertThat(HOST_BINARY_NAME).isEqualTo("app")
    }
}
