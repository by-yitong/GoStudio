package com.gostudio.learn

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.ProcessHandle
import com.jmwl.gostudio.pluginapi.ProcessResult
import com.jmwl.gostudio.pluginapi.ProcessSpec
import com.jmwl.gostudio.pluginapi.Processes
import com.jmwl.gostudio.pluginapi.ToolchainState
import com.jmwl.gostudio.pluginapi.ToolchainStatus
import com.jmwl.gostudio.pluginapi.Toolchains
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.nio.file.Files

class learn_runner_test {

    private val data_dir: File = Files.createTempDirectory("learn-runner-test").toFile()

    private class recording_processes(
        private val result: ProcessResult,
        private val delay_millis: Long = 0
    ) : Processes {

        var last_spec: ProcessSpec? = null
        var run_count = 0
        var concurrent_runs = false
        private var running = false

        override fun guestPath(hostPath: String): String? = null

        override suspend fun run(spec: ProcessSpec): ProcessResult {
            if (running) concurrent_runs = true
            running = true
            if (delay_millis > 0) delay(delay_millis)
            last_spec = spec
            run_count++
            running = false
            return result
        }

        override suspend fun start(spec: ProcessSpec): ProcessHandle = error("not used in tests")
    }

    private class fake_toolchains(status: ToolchainStatus) : Toolchains {

        override val states = MutableStateFlow(
            listOf(ToolchainState(id = "go", name = "Go", installedVersion = null, status = status))
        )

        override suspend fun ensureInstalled(id: String): Boolean = false
    }

    private fun make_runner(
        status: ToolchainStatus,
        result: ProcessResult
    ): Pair<learn_runner, recording_processes> {
        val processes = recording_processes(result)
        val runner = learn_runner(data_dir, processes, fake_toolchains(status))
        return runner to processes
    }

    // ---- missing_constructs ----

    @Test
    fun missing_constructs_ignores_constructs_in_comments_and_strings() {
        val code = """
            package main

            import "fmt"

            func main() {
                // for loop goes here
                fmt.Println("for")
            }
        """.trimIndent()

        assertThat(missing_constructs(code, listOf("for"))).containsExactly("for")
        assertThat(missing_constructs(code, listOf("fmt.Println"))).isEmpty()
    }

    @Test
    fun missing_constructs_accepts_real_construct() {
        val code = "func main() {\nfor i := 0; i < 3; i++ {\n_ = i\n}\n}"

        assertThat(missing_constructs(code, listOf("for"))).isEmpty()
    }

    @Test
    fun missing_constructs_with_empty_requirement_is_empty() {
        assertThat(missing_constructs("anything", emptyList())).isEmpty()
    }

    @Test
    fun missing_constructs_reports_every_missing_piece() {
        val code = "package main"

        assertThat(missing_constructs(code, listOf("wg.Add", "wg.Wait"))).containsExactly("wg.Add", "wg.Wait").inOrder()
    }

    // ---- strip_comments_and_strings ----

    @Test
    fun strip_removes_line_comments() {
        val stripped = strip_comments_and_strings("keep // drop me\nkeep2")

        assertThat(stripped).doesNotContain("drop")
        assertThat(stripped).doesNotContain("//")
        assertThat(stripped).contains("keep")
        assertThat(stripped).contains("keep2")
    }

    @Test
    fun strip_removes_block_comments_across_lines() {
        val stripped = strip_comments_and_strings("a /* hidden\nstill hidden */ b")

        assertThat(stripped).doesNotContain("hidden")
        assertThat(stripped).doesNotContain("/*")
        assertThat(stripped).contains("a")
        assertThat(stripped).contains("b")
    }

    @Test
    fun strip_keeps_string_delimiters_but_drops_contents() {
        val stripped = strip_comments_and_strings("x := \"secret\" + `rawsecret` + 'c'")

        assertThat(stripped).doesNotContain("secret")
        assertThat(stripped).doesNotContain("rawsecret")
        assertThat(stripped).contains("x :=")
        assertThat(stripped).contains("\"\"")
        assertThat(stripped).contains("` `".replace(" ", ""))
    }

    @Test
    fun strip_handles_escaped_quotes() {
        val stripped = strip_comments_and_strings("say(\"a\\\"b\")")

        assertThat(stripped).doesNotContain("a\\")
        assertThat(stripped).doesNotContain("b\"x")
    }

    // ---- extract_program_output ----

    @Test
    fun extract_program_output_keeps_program_lines() {
        val runner = make_runner(ToolchainStatus.INSTALLED, ProcessResult(0, "", "", false)).first

        assertThat(runner.extract_program_output("Hello, Go!")).isEqualTo("Hello, Go!")
        assertThat(runner.extract_program_output("  1  2")).isEqualTo("  1  2")
        assertThat(runner.extract_program_output("")).isEqualTo("")
    }

    @Test
    fun extract_program_output_filters_shell_welcome() {
        val runner = make_runner(ToolchainStatus.INSTALLED, ProcessResult(0, "", "", false)).first

        assertThat(runner.extract_program_output("Welcome To GoStudio Terminal")).isNull()
        assertThat(runner.extract_program_output("welcome to gostudio terminal")).isNull()
    }

    // ---- check ----

    @Test
    fun check_requires_installed_go_toolchain() = runBlocking {
        val (runner, processes) = make_runner(
            ToolchainStatus.NOT_INSTALLED,
            ProcessResult(0, "5\n", "", false)
        )

        val result = runner.check("package main", exercise_check(expected_output = "5"))

        assertThat(result.passed).isFalse()
        assertThat(result.compiled).isFalse()
        assertThat(result.message).contains("Go 工具链未安装")
        assertThat(processes.last_spec).isNull()
    }

    @Test
    fun check_passes_when_output_and_source_match() = runBlocking {
        val (runner, processes) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(0, "15\n", "", false)
        )
        val code = """
            package main

            func main() {
                sum := 0
                for _, v := range []int{1, 2, 3} {
                    sum += v
                }
                println(sum)
            }
        """.trimIndent()

        val result = runner.check(code, exercise_check(expected_output = "15", require_source = listOf("range", "sum")))

        assertThat(result.passed).isTrue()
        assertThat(result.compiled).isTrue()
        assertThat(result.output).isEqualTo("15")
        assertThat(result.message).contains("回答正确")

        val spec = processes.last_spec!!
        assertThat(spec.command).isEqualTo("go run main.go")
        assertThat(spec.workingDir).isEqualTo(runner.scratch_dir.absolutePath)
        assertThat(spec.timeoutMillis).isEqualTo(60_000L)
        assertThat(File(runner.scratch_dir, "main.go").readText()).isEqualTo(code)
    }

    @Test
    fun check_fails_on_wrong_output() = runBlocking {
        val (runner, _) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(0, "14\n", "", false)
        )

        val result = runner.check("sum := 15\nprintln(sum)", exercise_check(expected_output = "15", require_source = listOf("sum")))

        assertThat(result.passed).isFalse()
        assertThat(result.compiled).isTrue()
        assertThat(result.message).contains("还差一点")
        assertThat(result.message).contains("15")
    }

    @Test
    fun check_fails_when_must_contain_missing() = runBlocking {
        val (runner, _) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(0, "task done\nall done\n", "", false)
        )

        val result = runner.check(
            "wg.Add(1)\nprintln(\"task done\")\nprintln(\"all done\")",
            exercise_check(must_contain = listOf("task done", "all done", "extra line"))
        )

        assertThat(result.passed).isFalse()
        assertThat(result.compiled).isTrue()
        assertThat(result.message).contains("输出里应该包含")
        assertThat(result.message).contains("extra line")
    }

    @Test
    fun check_passes_with_must_contain_all_matched() = runBlocking {
        val (runner, _) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(0, "task done\ntask done\ntask done\nall done\n", "", false)
        )

        val result = runner.check(
            "wg.Add(1)\nwg.Done()\nwg.Wait()\nprintln(\"task done\")\nprintln(\"all done\")",
            exercise_check(must_contain = listOf("task done", "all done"), require_source = listOf("wg.Add", "wg.Done", "wg.Wait"))
        )

        assertThat(result.passed).isTrue()
        assertThat(result.compiled).isTrue()
    }

    @Test
    fun check_reports_compile_failure() = runBlocking {
        val (runner, _) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(
                exitCode = 1,
                stdout = "# command-line-arguments\n",
                stderr = "./main.go:6:2: syntax error: unexpected newline, expected expression\n",
                timedOut = false
            )
        )

        val result = runner.check("this is not go", exercise_check(expected_output = "5"))

        assertThat(result.passed).isFalse()
        assertThat(result.compiled).isFalse()
        assertThat(result.message).contains("代码没有通过编译")
        assertThat(result.message).contains("syntax error")
        assertThat(result.output).contains("command-line-arguments")
        assertThat(result.output).contains("syntax error")
    }

    @Test
    fun check_blocks_hardcoded_answer() = runBlocking {
        val (runner, _) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(0, "5\n", "", false)
        )

        val result = runner.check(
            "package main\n\nfunc main() {\nprintln(\"5\")\n}",
            exercise_check(expected_output = "5", require_source = listOf("sum"))
        )

        assertThat(result.passed).isFalse()
        assertThat(result.compiled).isTrue()
        assertThat(result.message).contains("不能只把答案打印出来")
        assertThat(result.message).contains("`sum`")
    }

    @Test
    fun check_treats_timeout_as_failure() = runBlocking {
        val (runner, _) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(exitCode = 0, stdout = "", stderr = "", timedOut = true)
        )

        val result = runner.check("for {}", exercise_check())

        assertThat(result.passed).isFalse()
        assertThat(result.compiled).isFalse()
        assertThat(result.output).contains("运行超时")
    }

    @Test
    fun check_is_case_insensitive_when_configured() = runBlocking {
        val (runner, _) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(0, "HELLO\n", "", false)
        )

        val result = runner.check("println(\"hello\")", exercise_check(expected_output = "hello", case_sensitive = false))

        assertThat(result.passed).isTrue()
    }

    // ---- warm_up ----

    @Test
    fun warm_up_runs_in_dedicated_warmup_directory() = runBlocking {
        val (runner, processes) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(0, "", "", false)
        )

        assertThat(runner.warm_up()).isTrue()

        val warmup_dir = File(runner.scratch_dir, "warmup")
        assertThat(processes.last_spec!!.workingDir).isEqualTo(warmup_dir.absolutePath)
        assertThat(File(warmup_dir, "main.go").readText()).contains("func main() {}")
        assertThat(File(runner.scratch_dir, "main.go").exists()).isFalse()
    }

    @Test
    fun warm_up_once_runs_only_the_first_time() = runBlocking {
        val (runner, processes) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(0, "", "", false)
        )

        assertThat(runner.warm_up_once()).isTrue()
        assertThat(runner.warm_up_once()).isTrue()

        assertThat(processes.run_count).isEqualTo(1)
    }

    @Test
    fun concurrent_check_and_warm_up_write_separate_files_and_run_serially() = runBlocking {
        val processes = recording_processes(ProcessResult(0, "5\n", "", false), delay_millis = 80)
        val runner = learn_runner(data_dir, processes, fake_toolchains(ToolchainStatus.INSTALLED))
        val code = "sum := 5"

        val check_job = launch { runner.check(code, exercise_check(expected_output = "5", require_source = listOf("sum"))) }
        val warm_job = launch { runner.warm_up() }
        check_job.join()
        warm_job.join()

        assertThat(processes.concurrent_runs).isFalse()
        assertThat(File(runner.scratch_dir, "main.go").readText()).isEqualTo(code)
        assertThat(File(runner.scratch_dir, "warmup/main.go").readText()).contains("func main() {}")
    }

    @Test
    fun warm_up_reports_exit_code() = runBlocking {
        val (ok_runner, ok_processes) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(0, "", "", false)
        )
        assertThat(ok_runner.warm_up()).isTrue()
        assertThat(ok_processes.last_spec!!.command).isEqualTo("go run main.go")

        val (bad_runner, _) = make_runner(
            ToolchainStatus.INSTALLED,
            ProcessResult(1, "", "boom", false)
        )
        assertThat(bad_runner.warm_up()).isFalse()
    }

    @Test
    fun scratch_dir_lives_under_plugin_data_dir() {
        val (runner, _) = make_runner(ToolchainStatus.INSTALLED, ProcessResult(0, "", "", false))

        assertThat(runner.scratch_dir.absolutePath)
            .isEqualTo(File(data_dir, "learn-scratch").absolutePath)
    }
}
