package com.gostudio.appui.runtime

object so_build_support {

    const val SYSROOT_GUEST_DIR = "/home/gostudio/.ndk-sysroot"

    const val ZIG_CACHE_HOST_DIR_NAME = ".cache/zig"

    const val ZIG_TOOLCHAIN_ID = "zig"

    const val SYSROOT_TOOLCHAIN_ID = "ndk-sysroot"

    const val SO_OUTPUT_NAME = "libgobin.so"

    fun cgo_build_environment(
        sysroot_guest_dir: String,
        zig_cache_guest_dir: String
    ): Map<String, String> {
        val lib_dir = "$sysroot_guest_dir/usr/lib/aarch64-linux-android"
        return linkedMapOf(
            "CGO_ENABLED" to "1",
            "CC" to "zig cc -target aarch64-linux-android -fno-sanitize=undefined",
            "CGO_CFLAGS" to (
                "-isystem $sysroot_guest_dir/usr/include" +
                    " -isystem $sysroot_guest_dir/usr/include/aarch64-linux-android"
                ),
            "CGO_LDFLAGS" to (
                "-nostdlib -L$lib_dir" +
                    " $lib_dir/libc.so $lib_dir/libdl.so $lib_dir/libm.so $lib_dir/liblog.so"
                ),
            "ZIG_GLOBAL_CACHE_DIR" to zig_cache_guest_dir
        )
    }

    fun append_build_tag(existing: String, tag: String): String {
        val tags = existing.split(',', ' ', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (tag !in tags) tags.add(tag)
        return tags.joinToString(",")
    }
}
