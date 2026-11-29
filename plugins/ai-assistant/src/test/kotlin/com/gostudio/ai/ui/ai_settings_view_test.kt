package com.gostudio.ai.ui

import com.google.common.truth.Truth.assertThat
import com.gostudio.ai.mcp.ai_mcp_manager
import com.gostudio.ai.mcp.mcp_framing
import org.junit.Test

class ai_settings_view_test {

    @Test
    fun `表单转 server 配置_参数与环境变量按旧规则解析`() {
        val cfg = mcp_config_from_form(
            name = "  filesystem  ",
            command = " npx ",
            args_text = "-y  @modelcontextprotocol/server-fs /tmp",
            env_text = "FOO=bar,noequals,BAZ=qux qux",
            framing = mcp_framing.NEWLINE
        )!!

        assertThat(cfg.name).isEqualTo("filesystem")
        assertThat(cfg.command).isEqualTo("npx")
        assertThat(cfg.args).containsExactly("-y", "@modelcontextprotocol/server-fs", "/tmp").inOrder()
        assertThat(cfg.env).containsExactlyEntriesIn(mapOf("FOO" to "bar", "BAZ" to "qux qux"))
        assertThat(cfg.framing).isEqualTo(mcp_framing.NEWLINE)
    }

    @Test
    fun `表单名称或命令为空时无效`() {
        assertThat(mcp_config_from_form("", "npx", "", "", mcp_framing.CONTENT_LENGTH)).isNull()
        assertThat(mcp_config_from_form("  ", "npx", "", "", mcp_framing.CONTENT_LENGTH)).isNull()
        assertThat(mcp_config_from_form("fs", "", "", "", mcp_framing.CONTENT_LENGTH)).isNull()
        assertThat(mcp_config_from_form("fs", "   ", "", "", mcp_framing.CONTENT_LENGTH)).isNull()
    }

    @Test
    fun `分帧缺省值是带长度头_按行需要显式配置`() {
        assertThat(mcp_framing.from_json(null)).isEqualTo(mcp_framing.CONTENT_LENGTH)
        assertThat(mcp_framing.from_json("contentLength")).isEqualTo(mcp_framing.CONTENT_LENGTH)
        assertThat(mcp_framing.from_json("newline")).isEqualTo(mcp_framing.NEWLINE)
        assertThat(mcp_framing.from_json("weird")).isEqualTo(mcp_framing.CONTENT_LENGTH)
        assertThat(mcp_framing.CONTENT_LENGTH.json_value).isEqualTo("contentLength")
        assertThat(mcp_framing.NEWLINE.json_value).isEqualTo("newline")
    }

    @Test
    fun `配置落盘再读回_分帧与各字段一致`() {
        val dir = java.nio.file.Files.createTempDirectory("mcp-test").toFile()
        try {
            val manager = ai_mcp_manager(
                project_dir = null,
                home_dir = dir,
                scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
                start_server_process = { _, _ -> throw IllegalStateException("单测不启动进程") }
            )
            val cfg = mcp_config_from_form(
                name = "srv",
                command = "node",
                args_text = "server.js --port 9",
                env_text = "A=1",
                framing = mcp_framing.NEWLINE
            )!!
            manager.save_configs(manager.global_config_file(), listOf(cfg))

            val loaded = manager.list_global_configs()

            assertThat(loaded).hasSize(1)
            assertThat(loaded.first().name).isEqualTo("srv")
            assertThat(loaded.first().command).isEqualTo("node")
            assertThat(loaded.first().args).containsExactly("server.js", "--port", "9").inOrder()
            assertThat(loaded.first().env).containsExactlyEntriesIn(mapOf("A" to "1"))
            assertThat(loaded.first().framing).isEqualTo(mcp_framing.NEWLINE)
        } finally {
            dir.deleteRecursively()
        }
    }
}
