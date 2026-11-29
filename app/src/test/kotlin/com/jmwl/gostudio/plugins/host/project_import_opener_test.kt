package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class project_import_opener_test {

    @get:Rule
    val tmp = TemporaryFolder()

    @After
    fun restore() {
        project_import_opener.reset()
    }

    @Test
    fun `主界面在前台时直接交给它登记并打开`() = runBlocking<Unit> {
        val dir = tmp.newFolder("proj")
        val asked = mutableListOf<String>()
        project_import_opener.register { path ->
            asked += path
            path == dir.absolutePath
        }

        assertThat(project_import_opener.import_project(dir.absolutePath)).isTrue()
        assertThat(asked).containsExactly(dir.absolutePath)
    }

    @Test
    fun `目录不存在或不是目录时返回 false 且不打扰主界面`() = runBlocking<Unit> {
        val front = AtomicInteger()
        project_import_opener.bring_main_to_front = { front.incrementAndGet() }
        val missing = File(tmp.root, "missing")

        assertThat(project_import_opener.import_project(missing.absolutePath)).isFalse()
        assertThat(project_import_opener.import_project(tmp.newFile("a.txt").absolutePath)).isFalse()
        assertThat(front.get()).isEqualTo(0)
    }

    @Test
    fun `主界面没在前台时先把它拉到前台 等它登记后再交给它`() = runBlocking<Unit> {
        val dir = tmp.newFolder("proj")
        val front = AtomicInteger()
        project_import_opener.bring_main_to_front = { front.incrementAndGet() }
        project_import_opener.poll_interval_millis = 10

        val call = async(Dispatchers.Unconfined) { project_import_opener.import_project(dir.absolutePath) }
        withTimeout(2000) { while (front.get() == 0) delay(10) }
        assertThat(call.isCompleted).isFalse()

        project_import_opener.register { path -> path == dir.absolutePath }

        assertThat(withTimeout(2000) { call.await() }).isTrue()
        assertThat(front.get()).isEqualTo(1)
    }

    @Test
    fun `等不到主界面登记就按失败返回`() = runBlocking<Unit> {
        val dir = tmp.newFolder("proj")
        project_import_opener.bring_main_to_front = {}
        val default_timeout = project_import_opener.bind_timeout_millis
        val default_interval = project_import_opener.poll_interval_millis
        project_import_opener.bind_timeout_millis = 120
        project_import_opener.poll_interval_millis = 10
        try {
            assertThat(project_import_opener.import_project(dir.absolutePath)).isFalse()
        } finally {
            project_import_opener.bind_timeout_millis = default_timeout
            project_import_opener.poll_interval_millis = default_interval
        }
    }

    @Test
    fun `主界面处理时抛错按失败返回 取消则原样抛出`() = runBlocking<Unit> {
        val dir = tmp.newFolder("proj")
        project_import_opener.register { throw IllegalStateException("登记失败") }
        assertThat(project_import_opener.import_project(dir.absolutePath)).isFalse()

        val started = CompletableDeferred<Unit>()
        project_import_opener.register {
            started.complete(Unit)
            awaitForever()
        }
        val caller = launch(Dispatchers.Unconfined) { project_import_opener.import_project(dir.absolutePath) }
        started.await()
        caller.cancel()
        caller.join()
        assertThat(caller.isCancelled).isTrue()
    }

    private suspend fun awaitForever(): Boolean {
        while (true) delay(1000)
    }
}
