package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginruntime.builtin_owner
import com.jmwl.gostudio.pluginruntime.toolchain_detect_recipe
import com.jmwl.gostudio.pluginruntime.toolchain_recipe
import com.jmwl.gostudio.toolchain.GOPLS_VERSION
import com.jmwl.gostudio.toolchain.install_garble
import com.jmwl.gostudio.toolchain.install_gcc
import com.jmwl.gostudio.toolchain.install_git
import com.jmwl.gostudio.toolchain.install_go
import com.jmwl.gostudio.toolchain.install_gopls

object builtin_toolchain_contributions {

    internal val version_pattern_with_optional_v = "[vV]?([0-9]+\\.[0-9.]+)"

    fun register() {
        plugin_host.runtime.registry.add_builtin(builtin_owner) {
            toolchain(
                id = "go",
                name = "Go",
                category = "core",
                description = "Go 编译器(go build / go run / go install)",
                version = null,
                detect = { null },
                install = { log -> install_go({ log.log(it) }, { log.progress(it) }) },
                uninstall_recipe = toolchain_recipe.apk(listOf("go")),
                detect_recipe = toolchain_detect_recipe.guest_command(listOf("go", "version"), "go([0-9.]+)")
            )
            toolchain(
                id = "git",
                name = "git",
                category = "core",
                description = "版本控制,go get / go mod 拉取依赖所需",
                version = null,
                detect = { null },
                install = { log -> install_git({ log.log(it) }, { log.progress(it) }) },
                uninstall_recipe = toolchain_recipe.apk(listOf("git")),
                detect_recipe = toolchain_detect_recipe.guest_command(listOf("git", "--version"), "([0-9]+\\.[0-9.]+)")
            )
            toolchain(
                id = "gopls",
                name = "gopls",
                category = "languageServer",
                description = "Go 语言服务器:补全、诊断、跳转、悬浮提示、格式化",
                version = GOPLS_VERSION,
                requires = listOf("go"),
                detect = { null },
                install = { log -> install_gopls({ log.log(it) }, { log.progress(it) }) },
                uninstall_recipe = toolchain_recipe.delete("/home/go/bin/gopls"),
                detect_recipe = toolchain_detect_recipe.guest_command(listOf("gopls", "version"), version_pattern_with_optional_v)
            )
            toolchain(
                id = "gcc",
                name = "gcc(cgo 编译器)",
                category = "development",
                description = "C/C++ 编译器 + musl 头文件,编译调用 C 库的项目(cgo)时安装",
                version = null,
                detect = { null },
                install = { log -> install_gcc({ log.log(it) }, { log.progress(it) }) },
                uninstall_recipe = toolchain_recipe.apk(listOf("gcc", "musl-dev", "binutils")),
                detect_recipe = toolchain_detect_recipe.guest_command(listOf("gcc", "--version"), "([0-9]+\\.[0-9.]+)")
            )
            toolchain(
                id = "garble",
                name = "garble",
                category = "development",
                description = "Go 代码混淆工具(go install mvdan.cc/garble)",
                version = null,
                requires = listOf("go"),
                detect = { null },
                install = { log -> install_garble({ log.log(it) }, { log.progress(it) }) },
                uninstall_recipe = toolchain_recipe.delete("/home/go/bin/garble"),
                detect_recipe = toolchain_detect_recipe.guest_command(listOf("garble", "version"), version_pattern_with_optional_v)
            )
        }
    }
}
