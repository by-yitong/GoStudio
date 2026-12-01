package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class app_config_values_test {

    @Test
    fun `包名可以留空 留了就得是每段以字母开头的点分名字`() {
        assertThat(package_name_problem("")).isNull()
        assertThat(package_name_problem("   ")).isNull()
        assertThat(package_name_problem("com.example.app")).isNull()
        assertThat(package_name_problem(" Com.Example.App_1 ")).isNull()
        assertThat(package_name_problem("app")).isNotNull()
        assertThat(package_name_problem("com.1app")).isNotNull()
        assertThat(package_name_problem("com..app")).isNotNull()
        assertThat(package_name_problem("com.example.")).isNotNull()
        assertThat(package_name_problem("com.my-app")).isNotNull()
        assertThat(package_name_problem("com.我的应用")).isNotNull()
    }

    @Test
    fun `版本号要是 1 到 2000000000 的整数`() {
        assertThat(version_code_problem("1")).isNull()
        assertThat(version_code_problem(" 2000000000 ")).isNull()
        assertThat(version_code_problem("0")).isNotNull()
        assertThat(version_code_problem("-3")).isNotNull()
        assertThat(version_code_problem("2000000001")).isNotNull()
        assertThat(version_code_problem("1.5")).isNotNull()
        assertThat(version_code_problem("abc")).isNotNull()
        assertThat(version_code_problem("")).isNotNull()
        assertThat(version_code_problem("99999999999999999999")).isNotNull()
    }

    @Test
    fun `应用名称和版本名不能是空白`() {
        assertThat(app_name_problem("我的应用")).isNull()
        assertThat(app_name_problem("  ")).isNotNull()
        assertThat(version_name_problem("1.0.0")).isNull()
        assertThat(version_name_problem(" ")).isNotNull()
    }
}
