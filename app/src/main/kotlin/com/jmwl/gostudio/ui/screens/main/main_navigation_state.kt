package com.jmwl.gostudio.ui.screens.main

data class toolchain_trigger(
    val title: String,
    val id: String,
    val uninstall: Boolean = false
)

data class toolchain_custom_install_request(
    val title: String,
    val on_install: (String) -> Unit
)
