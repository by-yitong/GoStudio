package com.jmwl.gostudio.toolchain.runtime

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class guest_command_spec_test {

    @Test
    fun `空工作目录回落到 home`() {
        assertThat(guest_working_dir(null)).isEqualTo("/home")
        assertThat(guest_working_dir("")).isEqualTo("/home")
        assertThat(guest_working_dir("   ")).isEqualTo("/home")
    }

    @Test
    fun `指定的工作目录原样保留`() {
        assertThat(guest_working_dir("/home/gostudio/projects/demo"))
            .isEqualTo("/home/gostudio/projects/demo")
    }

    @Test
    fun `命令以 exec 加 shell 包裹避免中间 shell 残留`() {
        assertThat(guest_shell_command("node --version", "/bin/bash"))
            .isEqualTo("exec /bin/bash -c 'node --version'")
        assertThat(guest_shell_command("node --version", "/bin/sh"))
            .isEqualTo("exec /bin/sh -c 'node --version'")
    }

    @Test
    fun `命令文本里的单引号被正确转义`() {
        assertThat(guest_shell_command("echo 'hi'", "/bin/sh"))
            .isEqualTo("exec /bin/sh -c 'echo '\\''hi'\\'''")
    }

    @Test
    fun `额外环境变量覆盖快照同名键且保持顺序`() {
        val snapshot = toolchain_environment_snapshot(
            path = "/a/bin:/b/bin",
            env = linkedMapOf(
                "PATH" to "/a/bin:/b/bin",
                "GOROOT" to "/usr/local/go"
            )
        )
        val spec = guest_command_spec(
            command = "x",
            env = linkedMapOf(
                "GOROOT" to "/opt/go",
                "NPM_CONFIG_REGISTRY" to "https://registry.npmmirror.com"
            )
        )
        val merged = guest_command_environment(snapshot, spec)
        assertThat(merged)
            .containsExactly(
                "PATH", "/a/bin:/b/bin",
                "GOROOT", "/opt/go",
                "NPM_CONFIG_REGISTRY", "https://registry.npmmirror.com"
            )
            .inOrder()
    }

    @Test
    fun `快照环境缺少 PATH 时回落到快照 path`() {
        val snapshot = toolchain_environment_snapshot(path = "/a/bin", env = mapOf("A" to "1"))
        val merged = guest_command_environment(snapshot, guest_command_spec("x"))
        assertThat(merged).containsExactly("A", "1", "PATH", "/a/bin")
    }

    @Test
    fun `调用方指定的 PATH 覆盖快照 path`() {
        val snapshot = toolchain_environment_snapshot(path = "/a/bin", env = linkedMapOf("PATH" to "/a/bin"))
        val merged = guest_command_environment(snapshot, guest_command_spec("x", env = mapOf("PATH" to "/my/bin")))
        assertThat(merged).containsEntry("PATH", "/my/bin")
    }

    @Test
    fun `完整启动计划组合命令 工作目录与环境`() {
        val snapshot = toolchain_environment_snapshot(
            path = "/a/bin",
            env = linkedMapOf(
                "PATH" to "/a/bin",
                "GOFLAGS" to "-mod=mod"
            )
        )
        val spec = guest_command_spec(
            command = "npm run dev",
            working_dir = "  ",
            env = mapOf("PORT" to "3000")
        )
        val plan = guest_launch_plan(snapshot, spec, shell = "/bin/bash")
        assertThat(plan.shell_command).isEqualTo("exec /bin/bash -c 'npm run dev'")
        assertThat(plan.working_dir).isEqualTo("/home")
        assertThat(plan.environment)
            .containsExactly("PATH", "/a/bin", "GOFLAGS", "-mod=mod", "PORT", "3000")
            .inOrder()
    }
}
