package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import java.nio.file.Files

class git_clone_planner_test {

    private fun temp_root(): File = Files.createTempDirectory("git-clone-test").toFile()

    @Test
    fun `https urls derive repository name`() {
        assertThat(clone_base_name("https://github.com/owner/repo")).isEqualTo("repo")
        assertThat(clone_base_name("https://github.com/owner/repo.git")).isEqualTo("repo")
        assertThat(clone_base_name("https://github.com/owner/repo/")).isEqualTo("repo")
        assertThat(clone_base_name("https://github.com/owner/group/repo")).isEqualTo("repo")
        assertThat(clone_base_name("https://gitee.com:8443/owner/My.App")).isEqualTo("My.App")
    }

    @Test
    fun `ssh urls derive repository name`() {
        assertThat(clone_base_name("git@github.com:owner/repo.git")).isEqualTo("repo")
        assertThat(clone_base_name("ssh://git@github.com:22/owner/repo")).isEqualTo("repo")
        assertThat(clone_base_name("git@gitlab.com:group/sub/repo")).isEqualTo("repo")
    }

    @Test
    fun `invalid url returns null`() {
        assertThat(clone_base_name("not a url")).isNull()
        assertThat(clone_base_name("")).isNull()
        assertThat(clone_base_name("https://github.com")).isNull()
    }

    @Test
    fun `base name is sanitized to safe directory name`() {
        assertThat(clone_base_name("https://github.com/owner/...hidden")).isEqualTo("hidden")
        assertThat(clone_base_name("https://github.com/owner/...")).isEqualTo("github-project")
        assertThat(clone_base_name("https://github.com/owner/My Repo")).isNull()
        assertThat(clone_base_name("https://github.com/owner/中 文")).isNull()
    }

    @Test
    fun `directory name override is sanitized with fallback`() {
        assertThat(sanitize_directory_name("my app", "github-project")).isEqualTo("my_app")
        assertThat(sanitize_directory_name("  ", "fallback")).isEqualTo("fallback")
        assertThat(sanitize_directory_name("..", "fallback")).isEqualTo("fallback")
        assertThat(sanitize_directory_name("ok.name-2", "fallback")).isEqualTo("ok.name-2")
    }

    @Test
    fun `clone target avoids existing directories with numeric suffix`() {
        val root = temp_root()
        assertThat(resolve_clone_target(root, "repo").name).isEqualTo("repo")
        File(root, "repo").mkdirs()
        assertThat(resolve_clone_target(root, "repo").name).isEqualTo("repo-1")
        File(root, "repo-1").mkdirs()
        assertThat(resolve_clone_target(root, "repo").name).isEqualTo("repo-2")
        root.deleteRecursively()
    }

    @Test
    fun `go mod check accepts only file at project root`() {
        val dir = temp_root()
        assertThat(has_go_mod(dir)).isFalse()
        File(dir, "sub").mkdirs()
        File(File(dir, "sub"), "go.mod").writeText("module demo")
        assertThat(has_go_mod(dir)).isFalse()
        File(dir, "go.mod").writeText("module demo")
        assertThat(has_go_mod(dir)).isTrue()
        dir.deleteRecursively()
    }

    @Test
    fun `dialog url validator accepts git urls only`() {
        assertThat(is_valid_repository_url("https://github.com/owner/repo")).isTrue()
        assertThat(is_valid_repository_url("https://github.com/owner/repo.git")).isTrue()
        assertThat(is_valid_repository_url("git@github.com:owner/repo.git")).isTrue()
        assertThat(is_valid_repository_url("ssh://git@github.com/owner/repo")).isTrue()
        assertThat(is_valid_repository_url("hello world")).isFalse()
        assertThat(is_valid_repository_url("https://github.com")).isFalse()
        assertThat(is_valid_repository_url("")).isFalse()
    }
}
