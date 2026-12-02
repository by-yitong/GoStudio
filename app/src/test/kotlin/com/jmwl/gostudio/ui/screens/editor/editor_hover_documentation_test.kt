package com.jmwl.gostudio.ui.screens.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class editor_hover_documentation_test {

    @Test
    fun `the rule gopls puts before its pkg go dev link is dropped`() {
        val documentation = "Println formats using the default formats for its operands.\n\n---\n\n" +
            "[`fmt.Println` on pkg.go.dev](https://pkg.go.dev/fmt#Println)"

        val result = hover_documentation_without_rule(documentation)

        assertThat(result).doesNotContain("---")
        assertThat(result).contains("Println formats using the default formats")
        assertThat(result).contains("[`fmt.Println` on pkg.go.dev](https://pkg.go.dev/fmt#Println)")
        assertThat(result).startsWith("Println")
        assertThat(result).endsWith(")")
    }

    @Test
    fun `rules inside a code sample and ordinary dashes are kept`() {
        val documentation = "Example:\n\n```go\n---\n// a line\n```\n\na - b"

        assertThat(hover_documentation_without_rule(documentation)).isEqualTo(documentation)
    }

    @Test
    fun `documentation without any rule is unchanged`() {
        val documentation = "Speaker speaks."

        assertThat(hover_documentation_without_rule(documentation)).isEqualTo(documentation)
        assertThat(hover_documentation_without_rule("")).isEmpty()
    }
}
