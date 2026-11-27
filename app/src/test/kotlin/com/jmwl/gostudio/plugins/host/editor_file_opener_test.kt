package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class editor_file_opener_test {

    @Test
    fun `fun 声明定位到函数名`() {
        val text = "package main\n\nfun foo(a: Int) {\n}\n"
        assertThat(locate_symbol(text, "foo")).isEqualTo(text.indexOf("foo"))
    }

    @Test
    fun `func 声明定位到函数名`() {
        val text = "package main\n\nfunc foo() {\n}\n"
        assertThat(locate_symbol(text, "foo")).isEqualTo(text.indexOf("foo"))
    }

    @Test
    fun `class 声明定位到类名`() {
        val text = "class Foo {\n}\n"
        assertThat(locate_symbol(text, "Foo")).isEqualTo(text.indexOf("Foo"))
    }

    @Test
    fun `def 声明定位到函数名`() {
        val text = "def foo():\n    pass\n"
        assertThat(locate_symbol(text, "foo")).isEqualTo(text.indexOf("foo"))
    }

    @Test
    fun `赋值为函数字面量时定位到名字`() {
        val text = "val foo = {\n}\n"
        assertThat(locate_symbol(text, "foo")).isEqualTo(text.indexOf("foo"))
    }

    @Test
    fun `赋值为函数时定位到名字`() {
        val text = "foo = fun(x: Int) {\n}\n"
        assertThat(locate_symbol(text, "foo")).isEqualTo(text.indexOf("foo"))
    }

    @Test
    fun `只有注释里出现时定位到注释中的位置`() {
        val text = "// fun foo( 示例\n"
        assertThat(locate_symbol(text, "foo")).isEqualTo(text.indexOf("foo"))
    }

    @Test
    fun `完整单词匹配不命中更长的名字`() {
        val text = "val foobar = 1\nfun foo() {\n}\n"
        val offset = locate_symbol(text, "foo")
        assertThat(offset).isGreaterThan(text.indexOf("foobar"))
    }

    @Test
    fun `只有更长名字时单词匹配不命中`() {
        assertThat(locate_symbol("val foobar = 1\n", "foo")).isEqualTo(-1)
        assertThat(locate_symbol("foobar(1)\n", "foo")).isEqualTo(-1)
    }

    @Test
    fun `找不到返回 -1`() {
        assertThat(locate_symbol("val other = 1\n", "foo")).isEqualTo(-1)
    }

    @Test
    fun `空白 symbol 返回 -1`() {
        assertThat(locate_symbol("fun foo() {}", "")).isEqualTo(-1)
        assertThat(locate_symbol("fun foo() {}", "  ")).isEqualTo(-1)
    }

    @Test
    fun `声明形式优先于先出现的普通引用`() {
        val text = "foo(1)\nfun foo() {\n}\n"
        assertThat(locate_symbol(text, "foo")).isEqualTo(text.lastIndexOf("foo"))
    }

    @Test
    fun `多行文本的行列换算含空行`() {
        val text = "第一行\n\n第三行\n"
        val offset = text.lastIndexOf('第')
        val (line, column) = line_column_of(text, offset)
        assertThat(line).isEqualTo(2)
        assertThat(column).isEqualTo(0)
    }

    @Test
    fun `行列从零开始计数`() {
        val text = "abc\ndef\n"
        val (line, column) = line_column_of(text, text.indexOf('e'))
        assertThat(line).isEqualTo(1)
        assertThat(column).isEqualTo(1)
    }

    @Test
    fun `偏移超出文本长度时收拢到末尾`() {
        val text = "abc"
        val (line, column) = line_column_of(text, 100)
        assertThat(line).isEqualTo(0)
        assertThat(column).isEqualTo(3)
    }

    @Test
    fun `空文本换算为零`() {
        assertThat(line_column_of("", 0)).isEqualTo(0 to 0)
    }
}

class editor_file_opener_queue_test {

    private fun project(root: java.io.File): com.jmwl.gostudio.pluginapi.ProjectHandle =
        com.jmwl.gostudio.pluginapi.ProjectHandle(root, "proj", null)

    private fun with_inline_poster(block: () -> Unit) {
        val default_poster = editor_file_opener.main_poster
        editor_file_opener.main_poster = { it.run() }
        try {
            block()
        } finally {
            editor_file_opener.main_poster = default_poster
        }
    }

    @Test
    fun `编辑器不在前台时 openFile 排队,回前台后派发到现有编辑器`() = with_inline_poster {
        val tmp = org.junit.rules.TemporaryFolder()
        tmp.create()
        try {
            val received = mutableListOf<Pair<String, String?>>()
            val registration = editor_file_opener.register { file, symbol -> received.add(file to symbol) }
            try {
                editor_file_opener.open(project(tmp.root), "src/main.go", "main")

                assertThat(received).isEmpty()

                editor_file_opener.dispatch_pending()

                val expected = java.io.File(tmp.root, "src/main.go").absolutePath
                assertThat(received).containsExactly(expected to "main")
            } finally {
                editor_file_opener.unregister(registration)
            }
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `排队上限为 20 条,超出丢弃最旧`() = with_inline_poster {
        val tmp = org.junit.rules.TemporaryFolder()
        tmp.create()
        try {
            val received = mutableListOf<Pair<String, String?>>()
            val registration = editor_file_opener.register { file, symbol -> received.add(file to symbol) }
            try {
                for (i in 0 until 25) {
                    editor_file_opener.open(project(tmp.root), "f$i.go", null)
                }
                editor_file_opener.dispatch_pending()
                assertThat(received.size).isEqualTo(20)
                assertThat(received.first().first).isEqualTo(java.io.File(tmp.root, "f5.go").absolutePath)
                assertThat(received.last().first).isEqualTo(java.io.File(tmp.root, "f24.go").absolutePath)
            } finally {
                editor_file_opener.unregister(registration)
            }
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `最后一个编辑器销毁时丢弃排队请求`() = with_inline_poster {
        val tmp = org.junit.rules.TemporaryFolder()
        tmp.create()
        try {
            val received = mutableListOf<Pair<String, String?>>()
            val registration = editor_file_opener.register { file, symbol -> received.add(file to symbol) }
            editor_file_opener.open(project(tmp.root), "a.go", null)
            editor_file_opener.unregister(registration)

            editor_file_opener.dispatch_pending()

            assertThat(received).isEmpty()
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `配置重建的 unregister 保留队列与登记交给新实例`() = with_inline_poster {
        val tmp = org.junit.rules.TemporaryFolder()
        tmp.create()
        try {
            val received = mutableListOf<Pair<String, String?>>()
            val registration = editor_file_opener.register { file, symbol -> received.add(file to symbol) }
            editor_file_opener.open(project(tmp.root), "a.go", null)

            editor_file_opener.unregister(registration, keep_for_rebuild = true)
            editor_file_opener.dispatch_pending()

            assertThat(received).hasSize(1)
        } finally {
            tmp.delete()
        }
    }
}
