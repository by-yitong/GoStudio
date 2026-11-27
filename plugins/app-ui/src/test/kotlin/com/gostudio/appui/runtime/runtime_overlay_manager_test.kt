package com.gostudio.appui.runtime

import android.view.Gravity
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class runtime_overlay_manager_test {

    @Test
    fun `drawer gravity 关键字解析`() {
        assertThat(parse_drawer_gravity("start")).isEqualTo(Gravity.START)
        assertThat(parse_drawer_gravity("end")).isEqualTo(Gravity.END)
        assertThat(parse_drawer_gravity("")).isEqualTo(Gravity.START)
        assertThat(parse_drawer_gravity("  ")).isEqualTo(Gravity.START)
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
        assertThat(drawer_gravity_side(Gravity.START or Gravity.END)).isEqualTo("end")
    }

    @Test
    fun `文件名清洗去路径与非法字符`() {
        assertThat(sanitize_file_name("photo.jpg")).isEqualTo("photo.jpg")
        assertThat(sanitize_file_name("primary:My Photos/pic.png")).isEqualTo("pic.png")
        assertThat(sanitize_file_name("path/to/j.png")).isEqualTo("j.png")
        assertThat(sanitize_file_name("a<b>c:d*e?f\"g|h\\i.png")).isEqualTo("abcdefghi.png")
        assertThat(sanitize_file_name("  spaced.png  ")).isEqualTo("spaced.png")
        assertThat(sanitize_file_name(null)).isEqualTo("picked")
        assertThat(sanitize_file_name("")).isEqualTo("picked")
        assertThat(sanitize_file_name("///")).isEqualTo("picked")
        assertThat(sanitize_file_name("x".repeat(200))).hasLength(120)
    }

    @Test
    fun `文件名去重保留扩展名`() {
        val existing = setOf("a.png", "note.txt", ".gitignore")
        assertThat(unique_file_name(existing, "b.png")).isEqualTo("b.png")
        assertThat(unique_file_name(existing, "a.png")).isEqualTo("a-1.png")
        assertThat(unique_file_name(existing, "note.txt")).isEqualTo("note-1.txt")
        val more = existing + "a-1.png"
        assertThat(unique_file_name(more, "a.png")).isEqualTo("a-2.png")
        assertThat(unique_file_name(setOf("README"), "README")).isEqualTo("README-1")
        assertThat(unique_file_name(existing, ".gitignore")).isEqualTo(".gitignore-1")
    }
}
