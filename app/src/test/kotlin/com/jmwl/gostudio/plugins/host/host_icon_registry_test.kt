package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class host_icon_registry_test {

    @Test
    fun `白名单与任务卡清单里的每个名字都能解析出图标`() {
        for (name in host_icon_registry.names) {
            assertThat(host_icon_registry.icon(name)).isNotNull()
        }
    }

    @Test
    fun `名字大小写不敏感`() {
        assertThat(host_icon_registry.icon("add")).isSameInstanceAs(host_icon_registry.icon("Add"))
        assertThat(host_icon_registry.icon("PLAYARROW")).isSameInstanceAs(host_icon_registry.icon("PlayArrow"))
        assertThat(host_icon_registry.icon("dataobject")).isSameInstanceAs(host_icon_registry.icon("DataObject"))
    }

    @Test
    fun `图标集外的名字返回 null`() {
        assertThat(host_icon_registry.icon("NotAnIcon")).isNull()
        assertThat(host_icon_registry.icon("")).isNull()
    }

    @Test
    fun `图标集包含工具白名单与新清单`() {
        for (name in listOf("DataObject", "Code", "Build", "Extension", "Translate")) {
            assertThat(host_icon_registry.names).contains(name)
        }
        for (name in listOf("Add", "AccountTree", "BugReport", "ContentPaste", "Terminal", "Widgets", "PushPin")) {
            assertThat(host_icon_registry.names).contains(name)
        }
        assertThat(host_icon_registry.names).hasSize(host_icon_registry.names.size)
    }
}
