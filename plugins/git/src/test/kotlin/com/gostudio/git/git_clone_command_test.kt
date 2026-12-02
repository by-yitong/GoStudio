package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class git_clone_command_test {

    @Test
    fun `words are split on spaces and quotes group them`() {
        assertThat(split_command_words("git clone -b 'release 1' \"https://a.b/c d\" out")).containsExactly(
            "git", "clone", "-b", "release 1", "https://a.b/c d", "out"
        ).inOrder()
        assertThat(split_command_words("   ")).isEmpty()
        assertThat(split_command_words("repo")).containsExactly("repo")
    }

    @Test
    fun `a pasted clone command is recognised by its first two words`() {
        assertThat(looks_like_git_command("git clone https://github.com/o/repo.git")).isTrue()
        assertThat(looks_like_git_command("  git   clone  x")).isTrue()
        assertThat(looks_like_git_command("https://github.com/o/repo.git")).isFalse()
        assertThat(looks_like_git_command("git push")).isFalse()
        assertThat(looks_like_git_command("")).isFalse()
    }

    @Test
    fun `plain clone command gives repository directory and branch`() {
        assertThat(parse_clone_command("git clone https://github.com/o/repo.git")).isEqualTo(
            clone_command_parts("https://github.com/o/repo.git", "", "")
        )
        assertThat(parse_clone_command("git clone -b dev https://github.com/o/repo my-dir")).isEqualTo(
            clone_command_parts("https://github.com/o/repo", "my-dir", "dev")
        )
        assertThat(parse_clone_command("git clone --branch=dev https://github.com/o/repo")).isEqualTo(
            clone_command_parts("https://github.com/o/repo", "", "dev")
        )
    }

    @Test
    fun `options that take a value are not mistaken for the repository`() {
        val parts = parse_clone_command(
            "git clone --depth 2 --jobs 4 -c core.autocrlf=false -o upstream --reference /tmp/mirror.git " +
                "-u /usr/bin/git-upload-pack --shallow-since 2024-01-01 --filter=blob:none " +
                "--single-branch --no-checkout https://github.com/o/repo dest"
        )

        assertThat(parts).isEqualTo(clone_command_parts("https://github.com/o/repo", "dest", ""))
    }

    @Test
    fun `commands that are not one plain clone command are rejected`() {
        assertThat(parse_clone_command("rm -rf /")).isNull()
        assertThat(parse_clone_command("git push origin main")).isNull()
        assertThat(parse_clone_command("git clone https://a.b/c; rm -rf /")).isNull()
        assertThat(parse_clone_command("git clone https://a.b/c && echo done")).isNull()
        assertThat(parse_clone_command("git clone $(pwd)")).isNull()
        assertThat(parse_clone_command("git clone https://a.b/c dir extra")).isNull()
        assertThat(parse_clone_command("git clone https://a.b/c ../elsewhere")).isNull()
        assertThat(parse_clone_command("git clone https://a.b/c a/b")).isNull()
        assertThat(parse_clone_command("git clone")).isNull()
    }

    @Test
    fun `remote branch listing puts the default branch first and ignores other refs`() {
        val heads = parse_remote_heads(
            "ref: refs/heads/master\tHEAD\n" +
                "abc\tHEAD\n" +
                "abc\trefs/heads/master\n" +
                "def\trefs/heads/Feature-X\n" +
                "ghi\trefs/heads/dev\n" +
                "jkl\trefs/pull/12/head\n" +
                "mno\trefs/tags/v1.0\r\n"
        )

        assertThat(heads).isEqualTo(git_remote_heads("master", listOf("master", "dev", "Feature-X")))
    }

    @Test
    fun `without a default branch the list is only sorted`() {
        assertThat(parse_remote_heads("abc\trefs/heads/b\nabc\trefs/heads/a\nabc\trefs/heads/HEAD\n"))
            .isEqualTo(git_remote_heads("", listOf("a", "b")))
        assertThat(parse_remote_heads("")).isEqualTo(git_remote_heads("", emptyList()))
        assertThat(parse_remote_heads("ref: refs/heads/trunk\tHEAD\nabc\trefs/heads/a\n"))
            .isEqualTo(git_remote_heads("", listOf("a")))
    }

    @Test
    fun `command text for the step by step clone`() {
        assertThat(clone_command_text("https://github.com/o/repo", "", "repo")).isEqualTo(
            "git clone --depth=1 --single-branch https://github.com/o/repo repo"
        )
        assertThat(clone_command_text("https://github.com/o/repo", "dev 1", "repo")).isEqualTo(
            "git clone --depth=1 --single-branch --branch 'dev 1' https://github.com/o/repo repo"
        )
    }
}
