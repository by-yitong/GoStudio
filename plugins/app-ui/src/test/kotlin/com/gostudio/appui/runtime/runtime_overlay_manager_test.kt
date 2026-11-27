package com.gostudio.appui.runtime

import android.view.Gravity
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * runtime_overlay_manager 纯逻辑部分的 JVM 单测：drawer gravity 解析、
 * 文件选择结果的文件名清洗与去重（这些函数不依赖 Android 框架）。
 *
 * 无法纯测的部分：BottomSheetDialog / AlertDialog 的展示与主题套色依赖
 * 窗口和视图系统（需要 Robolectric 或真机），MediaStore 保存相册依赖
 * 设备内容提供者，本模块现有测试均为纯 JVM，故不在此覆盖。
 */
class runtime_overlay_manager_test {

    @Test
    fun `drawer gravity 关键字解析`() {
        assertThat(parse_drawer_gravity("start")).isEqualTo(Gravity.START)
        assertThat(parse_drawer_gravity("end")).isEqualTo(Gravity.END)
        // 空白视为缺省 start
        assertThat(parse_drawer_gravity("")).isEqualTo(Gravity.START)
        assertThat(parse_drawer_gravity("  ")).isEqualTo(Gravity.START)
        // 非法输入返回 null（调用方据此报错）
        assertThat(parse_drawer_gravity("left")).isNull()
        assertThat(parse_drawer_gravity("START")).isNull()
        assertThat(parse_drawer_gravity("bottom")).isNull()
    }

    @Test
    fun `drawer gravity 侧别文案`() {
        assertThat(drawer_gravity_side(Gravity.END)).isEqualTo("end")
        assertThat(drawer_gravity_side(Gravity.RIGHT)).isEqualTo("end")
        assertThat(drawer_gravity_side(Gravity.START)).isEqualTo("start")
        assertThat(drawer_gravity_side(Gravity.LEFT)).isEqualTo("start")
        // start|end 同用时以 end 侧为准（drawer 只认 start/end）
        assertThat(drawer_gravity_side(Gravity.START or Gravity.END)).isEqualTo("end")
    }

    @Test
    fun `文件名清洗去路径与非法字符`() {
        assertThat(sanitize_file_name("photo.jpg")).isEqualTo("photo.jpg")
        assertThat(sanitize_file_name("primary:My Photos/pic.png")).isEqualTo("pic.png")
        // 含 '/' 先取路径尾段，再剔非法字符
        assertThat(sanitize_file_name("path/to/j.png")).isEqualTo("j.png")
        assertThat(sanitize_file_name("a<b>c:d*e?f\"g|h\\i.png")).isEqualTo("abcdefghi.png")
        assertThat(sanitize_file_name("  spaced.png  ")).isEqualTo("spaced.png")
        // 全非法 / 空输入回退默认名
        assertThat(sanitize_file_name(null)).isEqualTo("picked")
        assertThat(sanitize_file_name("")).isEqualTo("picked")
        assertThat(sanitize_file_name("///")).isEqualTo("picked")
        // 超长名截断到 120 字符
        assertThat(sanitize_file_name("x".repeat(200))).hasLength(120)
    }

    @Test
    fun `文件名去重保留扩展名`() {
        val existing = setOf("a.png", "note.txt", ".gitignore")
        // 无冲突原样返回
        assertThat(unique_file_name(existing, "b.png")).isEqualTo("b.png")
        // 冲突追加序号，扩展名保持
        assertThat(unique_file_name(existing, "a.png")).isEqualTo("a-1.png")
        assertThat(unique_file_name(existing, "note.txt")).isEqualTo("note-1.txt")
        // 已有 a-1.png 时顺延到 a-2.png
        val more = existing + "a-1.png"
        assertThat(unique_file_name(more, "a.png")).isEqualTo("a-2.png")
        // 无扩展名与隐藏文件
        assertThat(unique_file_name(setOf("README"), "README")).isEqualTo("README-1")
        assertThat(unique_file_name(existing, ".gitignore")).isEqualTo(".gitignore-1")
    }
}
