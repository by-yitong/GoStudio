package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.pluginapi.CommandArgs
import com.jmwl.gostudio.pluginapi.PluginEvent
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class plugin_runtime_test {

    @Test
    fun `sync 后没有任何类被加载`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))

            assertThat(harness.runtime.is_loaded(DEMO_ID)).isFalse()
            assertThat(harness.factory.logs).isEmpty()
            val state = harness.runtime.states.value.single()
            assertThat(state.status).isEqualTo(plugin_status.READY)
            assertThat(state.error).isNull()
            assertThat(harness.runtime.registry.commands.value.map { it.id }).containsExactly("hello")
        }
    }

    @Test
    fun `invoke 触发激活且再次调用不重复激活`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))

            val first = harness.runtime.invoke(DEMO_ID, "hello", command_args("word" to "go"))
            assertThat(first.isSuccess).isTrue()
            assertThat(harness.runtime.is_loaded(DEMO_ID)).isTrue()
            assertThat(on_load_count(harness)).isEqualTo(1)
            assertThat(harness.factory.logs).contains("i:hello:go")

            harness.runtime.invoke(DEMO_ID, "hello", command_args())
            assertThat(on_load_count(harness)).isEqualTo(1)
        }
    }

    @Test
    fun `并发调用 activate 只激活一次`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))

            val loaded = coroutineScope {
                (1..2).map { async { harness.runtime.activate(DEMO_ID) } }.awaitAll()
            }

            assertThat(loaded.map { it.id }).containsExactly(DEMO_ID, DEMO_ID)
            assertThat(on_load_count(harness)).isEqualTo(1)
        }
    }

    @Test
    fun `onLoad 抛异常后状态为 BROKEN、on_broken 被调用、贡献被撤下`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(broken_source()))
            assertThat(harness.runtime.registry.commands.value).isNotEmpty()

            val result = harness.runtime.invoke(BROKEN_ID, "hello", command_args())

            assertThat(result.isFailure).isTrue()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.runtime.states.value.single().error).contains("onLoad")
            assertThat(harness.sink.broken).hasSize(1)
            assertThat(harness.sink.broken.single().first).isEqualTo(BROKEN_ID)
            assertThat(harness.runtime.registry.commands.value).isEmpty()
        }
    }

    @Test
    fun `unload 后贡献消失、onUnload 被调用、再 invoke 返回失败`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            harness.runtime.unload(DEMO_ID)

            assertThat(harness.runtime.registry.commands.value).isEmpty()
            assertThat(harness.factory.logs).contains("i:onUnload")
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.DISABLED)
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isFailure).isTrue()
        }
    }

    @Test
    fun `withdraw 只撤下贡献不卸载实例、unload 后正常`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            harness.runtime.withdraw(DEMO_ID)

            assertThat(harness.runtime.registry.commands.value).isEmpty()
            assertThat(harness.runtime.is_loaded(DEMO_ID)).isTrue()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.ACTIVE)

            harness.runtime.unload(DEMO_ID)

            assertThat(harness.runtime.is_loaded(DEMO_ID)).isFalse()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.DISABLED)
            assertThat(harness.factory.logs).contains("i:onUnload")
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isFailure).isTrue()
        }
    }

    @Test
    fun `unload 后再 sync 同版本会重新登记贡献并回到 READY`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            harness.runtime.unload(DEMO_ID)
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.DISABLED)
            assertThat(harness.runtime.registry.commands.value).isEmpty()

            harness.runtime.sync(listOf(demo_source()))

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
            assertThat(harness.runtime.registry.commands.value.map { it.id }).containsExactly("hello")
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()
        }
    }

    @Test
    fun `unload 后 sync 换了版本的条目走更新流程`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source(version = "1.0.0")))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            harness.runtime.unload(DEMO_ID)
            harness.runtime.sync(listOf(demo_source(version = "2.0.0", command_title = "问候2")))

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
            assertThat(harness.runtime.states.value.single().version).isEqualTo("2.0.0")
            assertThat(harness.runtime.registry.commands.value.single().title).isEqualTo("问候2")
        }
    }

    @Test
    fun `unload 对 BROKEN 条目保留出错状态、sync 不复活`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(broken_source()))
            assertThat(harness.runtime.invoke(BROKEN_ID, "hello", command_args()).isFailure).isTrue()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)

            harness.runtime.unload(BROKEN_ID)

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.runtime.states.value.single().error).isNotNull()
            assertThat(harness.runtime.registry.commands.value).isEmpty()
            assertThat(harness.runtime.is_loaded(BROKEN_ID)).isFalse()

            harness.runtime.sync(listOf(broken_source()))

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.runtime.registry.commands.value).isEmpty()
            assertThat(harness.sink.broken).hasSize(1)
        }
    }

    @Test
    fun `onUnload 抛异常时卸载仍然完成`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(unload_boom_source()))
            assertThat(harness.runtime.invoke(UNLOAD_BOOM_ID, "hi", command_args()).isSuccess).isTrue()

            harness.runtime.unload(UNLOAD_BOOM_ID)

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.DISABLED)
            assertThat(harness.runtime.is_loaded(UNLOAD_BOOM_ID)).isFalse()
            assertThat(harness.runtime.registry.commands.value).isEmpty()
            assertThat(harness.runtime.invoke(UNLOAD_BOOM_ID, "hi", command_args()).isFailure).isTrue()
        }
    }

    @Test
    fun `onUnload 在插件自己的线程上执行`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            harness.runtime.unload(DEMO_ID)

            assertThat(harness.factory.logs.any { it.startsWith("i:unload-thread:plugin-$DEMO_ID") }).isTrue()
        }
    }

    @Test
    fun `同一插件的回调串行执行且都在插件线程上`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(serial_source()))

            val results = coroutineScope {
                listOf(
                    async { harness.runtime.invoke(SERIAL_ID, "work", command_args("word" to "a")) },
                    async { harness.runtime.invoke(SERIAL_ID, "work", command_args("word" to "b")) },
                ).awaitAll()
            }

            assertThat(results).hasSize(2)
            assertThat(results.all { it.isSuccess }).isTrue()
            val work_logs = harness.factory.logs.filter { it.startsWith("i:work:") }
            val first_is_a = work_logs[0].startsWith("i:work:start:a")
            assertThat(work_logs.size).isEqualTo(4)
            if (first_is_a) {
                assertThat(work_logs[0]).startsWith("i:work:start:a:plugin-$SERIAL_ID")
                assertThat(work_logs[1]).isEqualTo("i:work:end:a")
                assertThat(work_logs[2]).startsWith("i:work:start:b:plugin-$SERIAL_ID")
                assertThat(work_logs[3]).isEqualTo("i:work:end:b")
            } else {
                assertThat(work_logs[0]).startsWith("i:work:start:b:plugin-$SERIAL_ID")
                assertThat(work_logs[1]).isEqualTo("i:work:end:b")
                assertThat(work_logs[2]).startsWith("i:work:start:a:plugin-$SERIAL_ID")
                assertThat(work_logs[3]).isEqualTo("i:work:end:a")
            }
        }
    }

    @Test
    fun `loadAtStartup 的插件在 sync 后就是已激活`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(startup_source(load_at_startup = true)))

            await_until { harness.runtime.is_loaded(STARTUP_ID) }
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.ACTIVE)
            assertThat(on_load_count(harness)).isEqualTo(1)
        }
    }

    @Test
    fun `普通插件 sync 后不自动激活`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(startup_source(load_at_startup = false)))

            await_scope_turns(harness)

            assertThat(harness.runtime.is_loaded(STARTUP_ID)).isFalse()
            assertThat(harness.factory.logs).isEmpty()
        }
    }

    @Test
    fun `activationEvents 声明的事件先激活再派发`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(event_source(activation_events = listOf("project.opened"))))
            assertThat(harness.runtime.is_loaded(EVENT_ID)).isFalse()

            harness.runtime.dispatch(PluginEvent("project.opened", null, emptyMap()))

            assertThat(harness.runtime.is_loaded(EVENT_ID)).isTrue()
            assertThat(on_load_count(harness)).isEqualTo(1)
            assertThat(harness.factory.logs).contains("i:event:project.opened")
        }
    }

    @Test
    fun `无关事件不会激活插件`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(event_source(activation_events = listOf("project.opened"))))

            harness.runtime.dispatch(PluginEvent("file.saved", null, emptyMap()))

            assertThat(harness.runtime.is_loaded(EVENT_ID)).isFalse()
            assertThat(harness.factory.logs).isEmpty()
        }
    }

    @Test
    fun `sync 传入同 id 的新版本后旧实现被卸载、新贡献生效`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source(version = "1.0.0")))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            harness.runtime.sync(listOf(demo_source(version = "2.0.0", command_title = "问候2")))

            assertThat(harness.runtime.registry.commands.value.single().title).isEqualTo("问候2")
            assertThat(harness.runtime.states.value.single().version).isEqualTo("2.0.0")
            assertThat(harness.runtime.is_loaded(DEMO_ID)).isFalse()
            await_until { harness.factory.logs.contains("i:onUnload") }

            val reactivated = harness.runtime.invoke(DEMO_ID, "hello", command_args())
            assertThat(reactivated.isSuccess).isTrue()
            assertThat(on_load_count(harness)).isEqualTo(2)
        }
    }

    @Test
    fun `重复 sync 相同清单不会卸载已激活插件`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            harness.runtime.sync(listOf(demo_source()))

            assertThat(harness.runtime.is_loaded(DEMO_ID)).isTrue()
            assertThat(harness.factory.logs).doesNotContain("i:onUnload")
        }
    }

    @Test
    fun `sync 移除不在列表里的插件并撤下贡献`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source(), startup_source(load_at_startup = false)))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            harness.runtime.sync(listOf(startup_source(load_at_startup = false)))

            assertThat(harness.runtime.registry.commands.value.map { it.owner }).containsExactly(STARTUP_ID)
            assertThat(harness.runtime.states.value.map { it.id }).containsExactly(STARTUP_ID)
            await_until { harness.factory.logs.contains("i:onUnload") }
            assertThat(harness.runtime.is_loaded(DEMO_ID)).isFalse()
        }
    }

    @Test
    fun `api 过高的插件状态为 INCOMPATIBLE 且注册表里没有它的贡献`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source(api = 99)))

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.INCOMPATIBLE)
            assertThat(harness.runtime.registry.commands.value).isEmpty()
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isFailure).isTrue()
        }
    }

    @Test
    fun `插件里抛出的异常能归属到插件`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(crash_source()))
            val error = harness.runtime.invoke(CRASH_ID, "boom", command_args()).exceptionOrNull()!!
            assertThat(harness.runtime.is_loaded(CRASH_ID)).isTrue()

            val owner = harness.runtime.on_uncaught(error)

            assertThat(owner).isEqualTo(CRASH_ID)
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)
            assertThat(harness.runtime.is_loaded(CRASH_ID)).isFalse()
            assertThat(harness.runtime.registry.commands.value).isEmpty()
        }
    }

    @Test
    fun `多个插件时异常归属到正确的插件`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source(), crash_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()
            val error = harness.runtime.invoke(CRASH_ID, "boom", command_args()).exceptionOrNull()!!

            val owner = harness.runtime.on_uncaught(error)

            assertThat(owner).isEqualTo(CRASH_ID)
            assertThat(harness.runtime.states.value.first { it.id == CRASH_ID }.status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.runtime.states.value.first { it.id == DEMO_ID }.status).isEqualTo(plugin_status.ACTIVE)
        }
    }

    @Test
    fun `藏在 cause 链里的异常也能归属`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(crash_source()))
            val error = harness.runtime.invoke(CRASH_ID, "wrapped", command_args()).exceptionOrNull()!!
            assertThat(error).isNotInstanceOf(com.jmwl.gostudio.pluginruntime.fixtures.fixture_exception::class.java)

            val owner = harness.runtime.on_uncaught(error)

            assertThat(owner).isEqualTo(CRASH_ID)
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
        }
    }

    @Test
    fun `cause 链成环时返回 null`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()
            val first = IllegalStateException("a")
            val second = IllegalStateException("b", first)
            first.initCause(second)

            assertThat(harness.runtime.on_uncaught(second)).isNull()
        }
    }

    @Test
    fun `宿主类抛出的异常返回 null`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            val owner = harness.runtime.on_uncaught(IllegalStateException("宿主内部错误"))

            assertThat(owner).isNull()
            assertThat(harness.runtime.is_loaded(DEMO_ID)).isTrue()
            assertThat(harness.sink.broken).isEmpty()
        }
    }

    @Test
    fun `没有已加载插件时 on_uncaught 返回 null`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))

            assertThat(harness.runtime.on_uncaught(IllegalStateException("x"))).isNull()
        }
    }

    @Test
    fun `命令处理函数抛异常时记日志提示但不停用插件`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(crash_source()))

            val result = harness.runtime.invoke(CRASH_ID, "boom", command_args())

            assertThat(result.isFailure).isTrue()
            assertThat(harness.sink.user_errors).isNotEmpty()
            assertThat(harness.sink.user_errors.single().first).isEqualTo(CRASH_ID)
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.ACTIVE)
        }
    }

    @Test
    fun `卸载导致的取消不调用 on_user_error`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(serial_source()))
            assertThat(harness.runtime.is_loaded(SERIAL_ID)).isFalse()

            val result = coroutineScope {
                val pending = async { harness.runtime.invoke(SERIAL_ID, "slow", command_args("word" to "a")) }
                await_until { harness.factory.logs.any { it.startsWith("i:slow:start:a") } }
                harness.runtime.unload(SERIAL_ID)
                pending.await()
            }

            assertThat(result.isFailure).isTrue()
            assertThat(harness.sink.user_errors).isEmpty()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.DISABLED)
        }
    }

    @Test
    fun `排队中的处理函数在插件被卸载后以失败结束且不提示`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(serial_source()))
            assertThat(harness.runtime.invoke(SERIAL_ID, "work", command_args("word" to "warm")).isSuccess).isTrue()
            harness.factory.logs.clear()

            val results = coroutineScope {
                val holding = async { harness.runtime.invoke(SERIAL_ID, "slow", command_args("word" to "h")) }
                await_until { harness.factory.logs.any { it.startsWith("i:slow:start:h") } }
                val queued = async { harness.runtime.invoke(SERIAL_ID, "work", command_args("word" to "q")) }
                harness.runtime.unload(SERIAL_ID)
                holding.await() to queued.await()
            }

            assertThat(results.first.isFailure).isTrue()
            assertThat(results.second.isFailure).isTrue()
            assertThat(harness.sink.user_errors).isEmpty()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.DISABLED)
        }
    }

    @Test
    fun `invoke 不存在的命令返回失败且不停用`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            val result = harness.runtime.invoke(DEMO_ID, "nope", command_args())

            assertThat(result.isFailure).isTrue()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.ACTIVE)
            assertThat(harness.sink.user_errors).isEmpty()
        }
    }

    @Test
    fun `invoke_tool 超时以普通失败返回且不停用插件`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(slow_tool_source()))

            val result = harness.runtime.invoke_tool(SLOW_ID, "slow", "输入", emptyMap())

            assertThat(result.isFailure).isTrue()
            assertThat(result.exceptionOrNull()).isNotInstanceOf(kotlinx.coroutines.CancellationException::class.java)
            assertThat(harness.sink.user_errors).isNotEmpty()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.ACTIVE)
        }
    }

    @Test
    fun `invoke_tool 正常返回工具输出`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))

            val result = harness.runtime.invoke_tool(DEMO_ID, "echo", "回声内容", emptyMap())

            assertThat(result.getOrNull()).isEqualTo("回声内容")
            assertThat(on_load_count(harness)).isEqualTo(1)
        }
    }

    @Test
    fun `resolve_view 返回插件登记的视图内容`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))

            assertThat(harness.runtime.resolve_view(DEMO_ID, "panel")).isNotNull()
        }
    }

    @Test
    fun `清单外的视图 id 可以登记并解析`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))

            assertThat(harness.runtime.resolve_view(DEMO_ID, "private-view")).isNotNull()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.ACTIVE)
        }
    }

    @Test
    fun `resolve_view 未声明的视图返回 null 且不停用`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.resolve_view(DEMO_ID, "panel")).isNotNull()

            assertThat(harness.runtime.resolve_view(DEMO_ID, "ghost")).isNull()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.ACTIVE)
        }
    }

    @Test
    fun `声明了但没有实现的命令按加载失败处理`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(unimplemented_source()))
            assertThat(harness.runtime.registry.commands.value).isNotEmpty()

            val result = harness.runtime.invoke(UNIMPLEMENTED_ID, "ghost", command_args())

            assertThat(result.isFailure).isTrue()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)
            assertThat(harness.runtime.registry.commands.value).isEmpty()
        }
    }

    @Test
    fun `声明了但没有实现的视图按加载失败处理`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(unimplemented_source()))
            assertThat(harness.runtime.registry.views.value).isNotEmpty()

            val content = harness.runtime.resolve_view(UNIMPLEMENTED_ID, "ghost-view")

            assertThat(content).isNull()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)
        }
    }

    @Test
    fun `登记清单里没有的命令视为插件错误`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(extra_registration_source()))

            val result = harness.runtime.invoke(EXTRA_ID, "hello", command_args())

            assertThat(result.isFailure).isTrue()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)
            assertThat(harness.sink.broken.single().third).contains("ghost")
        }
    }

    @Test
    fun `内置命令经 invoke 执行且内置异常只提示不停用`() {
        runtime_test { harness ->
            val handled = CopyOnWriteArrayList<String>()
            harness.runtime.registry.add_builtin(builtin_owner) {
                command("go.fmt", "格式化", "Build") { _ -> handled += "fmt" }
                command("go.bad", "出错", "Build") { _ -> throw IllegalStateException("内置命令出错") }
            }

            assertThat(harness.runtime.invoke(builtin_owner, "go.fmt", command_args()).isSuccess).isTrue()
            assertThat(handled).containsExactly("fmt")

            assertThat(harness.runtime.invoke(builtin_owner, "go.bad", command_args()).isFailure).isTrue()
            assertThat(harness.sink.user_errors).isNotEmpty()
            assertThat(harness.runtime.invoke(builtin_owner, "nope", command_args()).isFailure).isTrue()
        }
    }

    @Test
    fun `内置视图与工具经运行时解析`() {
        runtime_test { harness ->
            harness.runtime.registry.add_builtin(builtin_owner) {
                view("go.output", "Go 输出", "Terminal", "editor.output") { }
                tool("go.clean", "清理", "Delete", "清理") { _, _ -> "cleaned" }
            }

            assertThat(harness.runtime.resolve_view(builtin_owner, "go.output")).isNotNull()
            assertThat(harness.runtime.invoke_tool(builtin_owner, "go.clean", "", emptyMap()).getOrNull())
                .isEqualTo("cleaned")
            assertThat(harness.runtime.resolve_view(builtin_owner, "ghost")).isNull()
        }
    }

    @Test
    fun `dispatch 单个插件处理失败不影响其他插件`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(crash_source(), demo_source()))
            assertThat(harness.runtime.invoke(CRASH_ID, "boom", command_args()).isFailure).isTrue()
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()
            harness.factory.logs.clear()

            harness.runtime.dispatch(PluginEvent("project.opened", null, emptyMap()))

            assertThat(harness.factory.logs).contains("i:event:project.opened")
            assertThat(harness.sink.user_errors).isNotEmpty()
            assertThat(harness.runtime.states.value.map { it.status })
                .containsExactly(plugin_status.ACTIVE, plugin_status.ACTIVE)
        }
    }

    @Test
    fun `一个事件处理卡住时其他插件仍收到事件且调用不被拖住`() {
        runtime_test { harness ->
            harness.runtime.dispatch_timeout_millis = 200
            activation_gate.reopen("load")
            activation_gate.reopen("event")
            harness.runtime.sync(listOf(gated_source(), demo_source()))
            activation_gate.open("load")
            assertThat(harness.runtime.invoke(GATE_ID, "hi", command_args()).isSuccess).isTrue()
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()
            harness.factory.logs.clear()

            harness.runtime.dispatch(PluginEvent("project.opened", null, emptyMap()))

            assertThat(harness.factory.logs).contains("i:event:project.opened")
            assertThat(harness.sink.user_errors.any { it.first == GATE_ID && it.third.contains("事件处理超时") }).isTrue()
            assertThat(harness.runtime.states.value.all { it.status == plugin_status.ACTIVE }).isTrue()
        }
    }

    @Test
    fun `onLoad 期间调用方被取消时状态保持 READY 且不上报`() {
        runtime_test { harness ->
            activation_gate.reopen("load")
            harness.runtime.sync(listOf(gated_source()))

            coroutineScope {
                val job = launch {
                    try {
                        harness.runtime.activate(GATE_ID)
                    } catch (error: Throwable) {
                    }
                }
                await_until { harness.factory.logs.contains("i:onLoad:start") }
                job.cancel()
                job.join()
            }
            activation_gate.open("load")

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
            assertThat(harness.sink.broken).isEmpty()
            assertThat(harness.runtime.is_loaded(GATE_ID)).isFalse()

            assertThat(harness.runtime.activate(GATE_ID).id).isEqualTo(GATE_ID)
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.ACTIVE)
        }
    }

    @Test
    fun `onLoad 超时按加载失败处理`() {
        runtime_test { harness ->
            activation_gate.reopen("load")
            harness.runtime.on_load_timeout_millis = 200
            harness.runtime.sync(listOf(gated_source()))

            val error = runCatching { harness.runtime.activate(GATE_ID) }.exceptionOrNull()
            activation_gate.open("load")

            assertThat(error).isNotNull()
            assertThat(error!!.message).contains("onLoad 超时")
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)
            assertThat(harness.sink.broken.single().third).contains("超时")
        }
    }

    @Test
    fun `一个插件的 onLoad 卡住时另一个插件仍能激活`() {
        runtime_test { harness ->
            activation_gate.reopen("load")
            harness.runtime.sync(listOf(gated_source(), demo_source()))

            coroutineScope {
                launch {
                    try {
                        harness.runtime.activate(GATE_ID)
                    } catch (error: Throwable) {
                    }
                }
                await_until { harness.factory.logs.contains("i:onLoad:start") }

                assertThat(harness.runtime.activate(DEMO_ID).id).isEqualTo(DEMO_ID)
                assertThat(harness.runtime.is_loaded(DEMO_ID)).isTrue()

                activation_gate.open("load")
            }
            await_until { harness.runtime.is_loaded(GATE_ID) }
            assertThat(harness.runtime.states.value.all { it.status == plugin_status.ACTIVE }).isTrue()
        }
    }

    @Test
    fun `激活过程中被 sync 移除会丢弃加载结果`() {
        runtime_test { harness ->
            activation_gate.reopen("load")
            harness.runtime.sync(listOf(gated_source()))

            coroutineScope {
                val job = launch {
                    try {
                        harness.runtime.activate(GATE_ID)
                    } catch (error: Throwable) {
                    }
                }
                await_until { harness.factory.logs.contains("i:onLoad:start") }
                harness.runtime.sync(emptyList())
                activation_gate.open("load")
                job.join()
            }

            assertThat(harness.runtime.states.value).isEmpty()
            assertThat(harness.runtime.is_loaded(GATE_ID)).isFalse()
            assertThat(harness.sink.broken).isEmpty()
            assertThat(harness.runtime.invoke(GATE_ID, "hi", command_args()).isFailure).isTrue()
        }
    }

    @Test
    fun `激活过程中被 unload 会丢弃加载结果`() {
        runtime_test { harness ->
            activation_gate.reopen("load")
            harness.runtime.sync(listOf(gated_source()))

            coroutineScope {
                val job = launch {
                    try {
                        harness.runtime.activate(GATE_ID)
                    } catch (error: Throwable) {
                    }
                }
                await_until { harness.factory.logs.contains("i:onLoad:start") }
                harness.runtime.unload(GATE_ID)
                activation_gate.open("load")
                job.join()
            }

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.DISABLED)
            assertThat(harness.runtime.is_loaded(GATE_ID)).isFalse()
            assertThat(harness.sink.broken).isEmpty()
            assertThat(harness.runtime.invoke(GATE_ID, "hi", command_args()).isFailure).isTrue()
        }
    }

    @Test
    fun `激活过程中清单被换掉会丢弃加载结果`() {
        runtime_test { harness ->
            activation_gate.reopen("load")
            harness.runtime.sync(listOf(gated_source(version = "1.0.0")))

            coroutineScope {
                val job = launch {
                    try {
                        harness.runtime.activate(GATE_ID)
                    } catch (error: Throwable) {
                    }
                }
                await_until { harness.factory.logs.contains("i:onLoad:start") }
                harness.runtime.sync(listOf(gated_source(version = "2.0.0")))
                activation_gate.open("load")
                job.join()
            }

            val state = harness.runtime.states.value.single()
            assertThat(state.version).isEqualTo("2.0.0")
            assertThat(state.status).isEqualTo(plugin_status.READY)
            assertThat(harness.runtime.is_loaded(GATE_ID)).isFalse()
            assertThat(harness.sink.broken).isEmpty()

            assertThat(harness.runtime.invoke(GATE_ID, "hi", command_args()).isSuccess).isTrue()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.ACTIVE)
        }
    }

    @Test
    fun `sync 解析失败标记 BROKEN 且不重复上报、clear_broken 后恢复`() {
        runtime_test { harness ->
            val bad_source = plugin_source("com.example.bad", "坏清单", "1.0.0", File("/tmp/plugins/bad"), "{ 这不是 JSON")
            harness.runtime.sync(listOf(bad_source))

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)
            assertThat(harness.sink.broken.single().third).contains("清单解析失败")

            harness.runtime.sync(listOf(bad_source))
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)

            harness.runtime.clear_broken("com.example.bad")
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
            assertThat(harness.sink.broken).hasSize(1)
        }
    }

    @Test
    fun `BROKEN 的插件 sync 不重新登记不重复上报、clear_broken 后恢复登记`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(broken_source()))
            assertThat(harness.runtime.invoke(BROKEN_ID, "hello", command_args()).isFailure).isTrue()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)

            harness.runtime.sync(listOf(broken_source()))

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)
            assertThat(harness.runtime.registry.commands.value).isEmpty()
            assertThat(harness.runtime.invoke(BROKEN_ID, "hello", command_args()).isFailure).isTrue()
            assertThat(harness.sink.broken).hasSize(1)

            harness.runtime.clear_broken(BROKEN_ID)

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
            assertThat(harness.runtime.registry.commands.value.map { it.id }).containsExactly("hello")

            assertThat(harness.runtime.invoke(BROKEN_ID, "hello", command_args()).isFailure).isTrue()
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(2)
        }
    }

    @Test
    fun `校验不过的插件标记 BROKEN 且只上报一次、clear_broken 后恢复`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(invalid_ref_source()))

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)
            assertThat(harness.sink.broken.single().third).contains("清单校验失败")
            assertThat(harness.sink.broken.single().third).contains("菜单")
            assertThat(harness.runtime.registry.commands.value).isEmpty()

            harness.runtime.sync(listOf(invalid_ref_source()))
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)

            harness.runtime.clear_broken(INVALID_ID)
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
            assertThat(harness.sink.broken).hasSize(1)
        }
    }

    @Test
    fun `模板可引用同一批 sync 里其他插件声明的模板`() {
        runtime_test { harness ->
            val template_source = source(
                plugin_json(
                    id = TEMPLATE_ID,
                    name = "模板插件",
                    entry = "com.jmwl.gostudio.pluginruntime.fixtures.startup_plugin",
                    commands = "[]",
                    views = "[]",
                    tools = "[]",
                    templates = """[{"id":"shared","title":"共享模板","icon":"Web"}]""",
                )
            )
            val kind_source = source(
                plugin_json(
                    id = KIND_ID,
                    name = "类型插件",
                    entry = "com.jmwl.gostudio.pluginruntime.fixtures.startup_plugin",
                    commands = "[]",
                    views = "[]",
                    tools = "[]",
                    kinds = """[{"id":"k","title":"K","template":"shared"}]""",
                )
            )

            harness.runtime.sync(listOf(kind_source, template_source))

            assertThat(harness.sink.broken).isEmpty()
            assertThat(harness.runtime.states.value.map { it.status })
                .containsExactly(plugin_status.READY, plugin_status.READY)
            assertThat(harness.runtime.registry.project_templates.value.map { it.id }).containsExactly("shared")
            assertThat(harness.runtime.registry.project_kinds.value.map { it.id }).containsExactly("k")
        }
    }

    @Test
    fun `懒激活卡住的插件不拖住其他插件的事件派发`() {
        runtime_test { harness ->
            harness.runtime.on_load_timeout_millis = 200
            activation_gate.reopen("load")
            harness.runtime.sync(listOf(gated_source(), demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()
            harness.factory.logs.clear()

            harness.runtime.dispatch(PluginEvent("project.opened", null, emptyMap()))

            assertThat(harness.factory.logs).contains("i:event:project.opened")
            assertThat(harness.runtime.states.value.first { it.id == DEMO_ID }.status).isEqualTo(plugin_status.ACTIVE)
            assertThat(harness.runtime.states.value.first { it.id == GATE_ID }.status).isEqualTo(plugin_status.BROKEN)
        }
    }

    @Test
    fun `is_loaded 反映激活状态`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.is_loaded(DEMO_ID)).isFalse()

            harness.runtime.activate(DEMO_ID)
            assertThat(harness.runtime.is_loaded(DEMO_ID)).isTrue()

            harness.runtime.unload(DEMO_ID)
            assertThat(harness.runtime.is_loaded(DEMO_ID)).isFalse()
        }
    }

    @Test
    fun `code 加载不占用调用方线程`() {
        runtime_test { _ ->
            var load_thread: String? = null
            val sink = recording_sink()
            val factory = recording_factory()
            val loading_runtime = plugin_runtime(
                dirs = plugin_dirs(
                    plugins_dir = File("/tmp/plugin-runtime-test/plugins"),
                    data_dir = File("/tmp/plugin-runtime-test/data"),
                    cache_dir = File("/tmp/plugin-runtime-test/cache"),
                ),
                factory = factory,
                sink = sink,
                scope = CoroutineScope(Dispatchers.IO),
                code_loader = object : plugin_code_loader {
                    override fun load(code_file: File, cache_dir: File): ClassLoader {
                        load_thread = Thread.currentThread().name
                        return fixture_loader("demo_plugin")
                    }
                },
            )
            factory.runtime = loading_runtime
            loading_runtime.sync(listOf(demo_source()))

            val caller_thread = Thread.currentThread().name
            assertThat(loading_runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            assertThat(load_thread).isNotNull()
            assertThat(load_thread).isNotEqualTo(caller_thread)
        }
    }

    @Test
    fun `onLoad 里自己的超时异常按加载失败处理`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(timeout_on_load_source()))

            val error = runCatching { harness.runtime.activate(TIMEOUT_ON_LOAD_ID) }.exceptionOrNull()

            assertThat(error).isNotNull()
            assertThat(error!!.message).contains("onLoad")
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken).hasSize(1)
        }
    }

    @Test
    fun `onUnload 无挂起点的死循环不会拖住卸载`() {
        runtime_test { harness ->
            harness.runtime.unload_timeout_millis = 300
            harness.runtime.sync(listOf(blocking_unload_source()))
            assertThat(harness.runtime.invoke(BLOCKING_UNLOAD_ID, "hi", command_args()).isSuccess).isTrue()

            withTimeout(8_000) { harness.runtime.unload(BLOCKING_UNLOAD_ID) }

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.DISABLED)
            assertThat(harness.runtime.is_loaded(BLOCKING_UNLOAD_ID)).isFalse()
            val unload_errors = harness.sink.user_errors.filter { it.first == BLOCKING_UNLOAD_ID }
            assertThat(unload_errors).hasSize(1)
            assertThat(unload_errors.single().third).contains("已放弃等待")
        }
    }

    @Test
    fun `调用方取消时补调的 onUnload 不会因插件线程池提前关闭被跳过`() {
        val scope_dispatcher = Executors.newSingleThreadExecutor { task -> Thread(task, "runtime-scope-blocked") }
            .asCoroutineDispatcher()
        val blocker_started = java.util.concurrent.CountDownLatch(1)
        val release_blocker = java.util.concurrent.CountDownLatch(1)
        scope_dispatcher.executor.execute {
            blocker_started.countDown()
            release_blocker.await(10, java.util.concurrent.TimeUnit.SECONDS)
        }
        assertThat(blocker_started.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
        val test_harness = harness(CoroutineScope(scope_dispatcher))
        try {
            runBlocking {
                try {
                    test_harness.runtime.sync(listOf(cancelling_source()))
                    coroutineScope {
                        val job = launch {
                            try {
                                test_harness.runtime.activate(CANCELLING_ID)
                            } catch (error: Throwable) {
                            }
                        }
                        await_until { test_harness.factory.logs.contains("i:onLoad:start") }
                        job.cancel()
                        job.join()
                    }
                    assertThat(test_harness.factory.logs).doesNotContain("i:onUnload")

                    release_blocker.countDown()

                    await_until { test_harness.factory.logs.contains("i:onUnload") }
                    assertThat(test_harness.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
                    assertThat(test_harness.sink.broken).isEmpty()
                } finally {
                    release_blocker.countDown()
                    unload_all(test_harness.runtime)
                }
            }
        } finally {
            scope_dispatcher.close()
        }
    }

    @Test
    fun `卸载发生在代码加载期间时 onLoad 不会运行且不留半加载状态`() {
        val loader_started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val release_loader = kotlinx.coroutines.CompletableDeferred<Unit>()
        runtime_test_with_loader(object : plugin_code_loader {
            override fun load(code_file: File, cache_dir: File): ClassLoader {
                loader_started.complete(Unit)
                return kotlinx.coroutines.runBlocking { release_loader.await(); fixture_loader("demo_plugin") }
            }
        }) { harness ->
            harness.runtime.sync(listOf(demo_source()))

            coroutineScope {
                val job = launch {
                    try {
                        harness.runtime.activate(DEMO_ID)
                    } catch (error: Throwable) {
                    }
                }
                loader_started.await()
                harness.runtime.unload(DEMO_ID)
                release_loader.complete(Unit)
                job.join()
            }

            assertThat(harness.factory.logs).doesNotContain("i:onLoad")
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.DISABLED)
            assertThat(harness.runtime.is_loaded(DEMO_ID)).isFalse()
            assertThat(harness.sink.broken).isEmpty()

            val result = harness.runtime.invoke(DEMO_ID, "hello", command_args())
            assertThat(result.isFailure).isTrue()
            assertThat(harness.sink.broken).isEmpty()
        }
    }

    @Test
    fun `升级后新实例的 onLoad 在旧实例 onUnload 结束后才开始`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(startup_unload_source("1.0.0", load_at_startup = true)))
            await_until { harness.runtime.is_loaded(STARTUP_UNLOAD_ID) }
            harness.factory.logs.clear()

            harness.runtime.sync(listOf(startup_unload_source("2.0.0", load_at_startup = true)))

            await_until { harness.factory.logs.contains("i:onLoad") }
            val unload_end = harness.factory.logs.indexOf("i:onUnload:end")
            val second_load = harness.factory.logs.lastIndexOf("i:onLoad")
            assertThat(unload_end).isAtLeast(0)
            assertThat(second_load).isGreaterThan(unload_end)
        }
    }

    @Test
    fun `懒激活插件升级后立刻调用时新 onLoad 也等旧 onUnload 结束`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(startup_unload_source("1.0.0", load_at_startup = false)))
            assertThat(harness.runtime.invoke(STARTUP_UNLOAD_ID, "hi", command_args()).isSuccess).isTrue()
            harness.factory.logs.clear()

            harness.runtime.sync(listOf(startup_unload_source("2.0.0", load_at_startup = false)))
            assertThat(harness.runtime.invoke(STARTUP_UNLOAD_ID, "hi", command_args()).isSuccess).isTrue()

            await_until { harness.factory.logs.contains("i:onUnload:end") }
            val unload_end = harness.factory.logs.indexOf("i:onUnload:end")
            val second_load = harness.factory.logs.indexOf("i:onLoad")
            assertThat(second_load).isGreaterThan(unload_end)
        }
    }

    @Test
    fun `插件改名后状态里的名字跟着更新`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            harness.runtime.sync(listOf(demo_source(name = "改名插件")))

            assertThat(harness.runtime.states.value.single().name).isEqualTo("改名插件")
        }
    }

    @Test
    fun `INCOMPATIBLE 条目卸载后保持原状态`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source(api = 99)))
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.INCOMPATIBLE)

            harness.runtime.unload(DEMO_ID)

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.INCOMPATIBLE)
        }
    }

    @Test
    fun `内置命令出错提示用内置功能而不是 builtin`() {
        runtime_test { harness ->
            harness.runtime.registry.add_builtin(builtin_owner) {
                command("go.bad", "出错", "Build") { _ -> throw IllegalStateException("内置命令出错") }
            }

            assertThat(harness.runtime.invoke(builtin_owner, "go.bad", command_args()).isFailure).isTrue()

            assertThat(harness.sink.user_errors.single().second).isEqualTo("内置功能")
        }
    }

    @Test
    fun `两个调用同时发现缺实现时只上报一次`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(unimplemented_source()))
            val both_arrived = java.util.concurrent.CyclicBarrier(2)
            harness.runtime.invoke_pause_hook = { both_arrived.await(5, java.util.concurrent.TimeUnit.SECONDS) }

            val results = try {
                coroutineScope {
                    listOf(
                        async(Dispatchers.IO) { harness.runtime.invoke(UNIMPLEMENTED_ID, "ghost", command_args()) },
                        async(Dispatchers.IO) { harness.runtime.invoke(UNIMPLEMENTED_ID, "ghost", command_args()) },
                    ).awaitAll()
                }
            } finally {
                harness.runtime.invoke_pause_hook = null
            }

            assertThat(results.all { it.isFailure }).isTrue()
            assertThat(harness.sink.broken).hasSize(1)
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
        }
    }

    @Test
    fun `并发 sync 串行执行不交错`() {
        val blocker = plugin_source("com.example.blocker", "阻塞插件", "1.0.0", File("/tmp/plugins/blocker"), "{ 这不是 JSON")
        val sync_paused = java.util.concurrent.CountDownLatch(1)
        val release_sync = java.util.concurrent.CountDownLatch(1)
        val armed = java.util.concurrent.atomic.AtomicBoolean(true)
        val sink = object : recording_sink() {
            override fun on_broken(plugin_id: String, plugin_name: String, reason: String) {
                if (plugin_id == "com.example.blocker" && armed.compareAndSet(true, false)) {
                    sync_paused.countDown()
                    release_sync.await(10, java.util.concurrent.TimeUnit.SECONDS)
                }
                super.on_broken(plugin_id, plugin_name, reason)
            }
        }
        runtime_test(sink) { harness ->
            val adding = Thread { harness.runtime.sync(listOf(demo_source(), startup_source(load_at_startup = false), blocker)) }
            adding.start()
            assertThat(sync_paused.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
            val removing = Thread { harness.runtime.sync(listOf(demo_source())) }
            removing.start()
            await_until { removing.state == Thread.State.BLOCKED }
            release_sync.countDown()
            adding.join(5_000)
            removing.join(5_000)
            assertThat(adding.isAlive).isFalse()
            assertThat(removing.isAlive).isFalse()

            assertThat(harness.runtime.states.value.map { it.id }).containsExactly(DEMO_ID)
        }
    }

    @Test
    fun `多个插件都能解析共享类时归属到唯一能解析的插件`() {
        runtime_test_with_loader(ambiguous_shared_code_loader()) { harness ->
            harness.runtime.sync(listOf(amb_source(AMB_B_ID), amb_source(AMB_A_ID)))
            assertThat(harness.runtime.invoke(AMB_A_ID, "boom", command_args()).isFailure).isTrue()
            assertThat(harness.runtime.invoke(AMB_B_ID, "boom", command_args()).isFailure).isTrue()

            val error = harness.runtime.invoke(AMB_A_ID, "boom", command_args()).exceptionOrNull()!!
            val owner = harness.runtime.on_uncaught(error)

            assertThat(owner).isEqualTo(AMB_A_ID)
            assertThat(harness.runtime.states.value.first { it.id == AMB_A_ID }.status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.runtime.states.value.first { it.id == AMB_B_ID }.status).isEqualTo(plugin_status.ACTIVE)
        }
    }

    @Test
    fun `藏在 suppressed 里的异常也能归属`() {
        runtime_test_with_loader(ambiguous_shared_code_loader()) { harness ->
            harness.runtime.sync(listOf(amb_source(AMB_B_ID), amb_source(AMB_A_ID)))
            val inner = harness.runtime.invoke(AMB_A_ID, "boom", command_args()).exceptionOrNull()!!
            val outer = IllegalStateException("宿主失败")
            outer.addSuppressed(inner)

            val owner = harness.runtime.on_uncaught(outer)

            assertThat(owner).isEqualTo(AMB_A_ID)
            assertThat(harness.runtime.states.value.first { it.id == AMB_A_ID }.status).isEqualTo(plugin_status.BROKEN)
        }
    }

    @Test
    fun `已有条目遇到坏清单时改用占位清单 clear_broken 后不再恢复旧贡献`() {
        runtime_test { harness ->
            harness.runtime.sync(listOf(demo_source()))
            assertThat(harness.runtime.invoke(DEMO_ID, "hello", command_args()).isSuccess).isTrue()

            val bad = plugin_source(DEMO_ID, "坏清单插件", "1.0.0", File("/tmp/plugins/demo"), "{ 这不是 JSON")
            harness.runtime.sync(listOf(bad))
            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)

            harness.runtime.clear_broken(DEMO_ID)

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.READY)
            assertThat(harness.runtime.registry.commands.value).isEmpty()
            assertThat(harness.runtime.states.value.single().name).isEqualTo("坏清单插件")
        }
    }

    @Test
    fun `sync 里清单 id 与插件 id 不一致按无效处理`() {
        runtime_test { harness ->
            val mismatched = plugin_json(id = DEMO_ID, name = "不一致插件").let { json ->
                val obj = JSONObject(json)
                obj.put("id", "com.example.other")
                obj.toString()
            }
            val source = plugin_source(DEMO_ID, "不一致插件", "1.0.0", File("/tmp/plugins/demo"), mismatched)

            harness.runtime.sync(listOf(source))

            assertThat(harness.runtime.states.value.single().status).isEqualTo(plugin_status.BROKEN)
            assertThat(harness.sink.broken.single().third).contains("不一致")
            assertThat(harness.runtime.registry.commands.value).isEmpty()
        }
    }

    private fun runtime_test_with_loader(code_loader: plugin_code_loader, block: suspend (harness) -> Unit) {
        val dispatcher = Executors.newSingleThreadExecutor { task -> Thread(task, "plugin-runtime-test-scope") }
            .asCoroutineDispatcher()
        val test_harness = harness(CoroutineScope(dispatcher), code_loader)
        try {
            runBlocking {
                try {
                    block(test_harness)
                } finally {
                    unload_all(test_harness.runtime)
                }
            }
        } finally {
            dispatcher.close()
        }
    }

    private class ambiguous_shared_code_loader : plugin_code_loader {

        override fun load(code_file: File, cache_dir: File): ClassLoader {
            val plugin_id = requireNotNull(code_file.parentFile?.name)
            val own = if (plugin_id == AMB_A_ID) "a" else "b"
            val allowed_prefixes = listOf(
                "$AMBSHARED_PACKAGE.common.",
                "$AMBSHARED_PACKAGE.$own.",
            )
            val probe = com.jmwl.gostudio.pluginruntime.fixtures.demo_plugin::class.java
            val location = probe.protectionDomain?.codeSource?.location
                ?: throw AssertionError("无法定位测试类目录")
            return object : java.net.URLClassLoader(arrayOf(location), probe.classLoader) {
                override fun loadClass(name: String, resolve: Boolean): Class<*> {
                    if (allowed_prefixes.any { name.startsWith(it) }) {
                        findLoadedClass(name)?.let { loaded ->
                            if (resolve) resolveClass(loaded)
                            return loaded
                        }
                        val resolved = try {
                            findClass(name)
                        } catch (not_found: ClassNotFoundException) {
                            null
                        } ?: throw ClassNotFoundException(name)
                        if (resolve) resolveClass(resolved)
                        return resolved
                    }
                    return super.loadClass(name, resolve)
                }
            }
        }
    }

    private fun timeout_on_load_source(): plugin_source = source(
        plugin_json(
            id = TIMEOUT_ON_LOAD_ID,
            name = "onLoad 超时插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.timeout_on_load_plugin",
            commands = """[{"id":"hi","title":"问好","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun blocking_unload_source(): plugin_source = source(
        plugin_json(
            id = BLOCKING_UNLOAD_ID,
            name = "阻塞卸载插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.blocking_unload_plugin",
            commands = """[{"id":"hi","title":"问好","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun cancelling_source(): plugin_source = source(
        plugin_json(
            id = CANCELLING_ID,
            name = "取消加载插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.cancelling_plugin",
            commands = """[{"id":"hi","title":"问好","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun startup_unload_source(version: String, load_at_startup: Boolean): plugin_source = source(
        plugin_json(
            id = STARTUP_UNLOAD_ID,
            name = "启动卸载插件",
            version = version,
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.startup_unload_plugin",
            load_at_startup = load_at_startup,
            commands = """[{"id":"hi","title":"问好","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun amb_source(id: String): plugin_source = source(
        plugin_json(
            id = id,
            name = "共享类插件",
            entry = "$AMBSHARED_PACKAGE.${if (id == AMB_A_ID) "a" else "b"}.${if (id == AMB_A_ID) "amb_plugin_a" else "amb_plugin_b"}",
            commands = """[{"id":"boom","title":"爆炸","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private class harness(
        runtime_scope: CoroutineScope,
        code_loader: plugin_code_loader = test_fixture_code_loader { id -> ENTRY_CLASSES.getValue(id) },
        recording_sink: recording_sink = recording_sink(),
    ) {
        val scope = runtime_scope
        val sink = recording_sink
        val factory = recording_factory()
        val runtime = plugin_runtime(
            dirs = plugin_dirs(
                plugins_dir = File("/tmp/plugin-runtime-test/plugins"),
                data_dir = File("/tmp/plugin-runtime-test/data"),
                cache_dir = File("/tmp/plugin-runtime-test/cache"),
            ),
            factory = factory,
            sink = sink,
            scope = runtime_scope,
            code_loader = code_loader,
        )

        init {
            factory.runtime = runtime
        }
    }

    private fun runtime_test(sink: recording_sink = recording_sink(), block: suspend (harness) -> Unit) {
        val dispatcher = Executors.newSingleThreadExecutor { task -> Thread(task, "plugin-runtime-test-scope") }
            .asCoroutineDispatcher()
        val test_harness = harness(CoroutineScope(dispatcher), recording_sink = sink)
        try {
            runBlocking {
                try {
                    block(test_harness)
                } finally {
                    unload_all(test_harness.runtime)
                }
            }
        } finally {
            dispatcher.close()
        }
    }

    private suspend fun unload_all(runtime: plugin_runtime) {
        for (state in runtime.states.value) {
            runtime.unload(state.id)
        }
    }

    private suspend fun await_scope_turns(test_harness: harness, turns: Int = 8) {
        repeat(turns) {
            test_harness.scope.launch { }.join()
        }
    }

    private fun on_load_count(harness: harness): Int =
        harness.factory.logs.count { it == "i:onLoad" || it == "i:onLoad:start" }

    private suspend fun await_until(label: String? = null, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MILLIS
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("等待插件状态超时: $label")
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
    }

    private fun command_args(vararg params: Pair<String, String>): CommandArgs =
        CommandArgs(project = null, file = null, params = mapOf(*params))

    private fun demo_source(
        version: String = "1.0.0",
        api: Int? = 1,
        name: String = "示例插件",
        command_title: String = "问候",
    ): plugin_source = source(
        plugin_json(name = name, version = version, api = api, commands = """[{"id":"hello","title":"$command_title","icon":"Build"}]""")
    )

    private fun broken_source(): plugin_source = source(
        plugin_json(
            id = BROKEN_ID,
            name = "坏插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.broken_plugin",
            commands = """[{"id":"hello","title":"问候","icon":"Build"}]""",
        )
    )

    private fun startup_source(load_at_startup: Boolean): plugin_source = source(
        plugin_json(
            id = STARTUP_ID,
            name = "启动插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.startup_plugin",
            load_at_startup = load_at_startup,
            commands = """[{"id":"hi","title":"问好","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun unload_boom_source(): plugin_source = source(
        plugin_json(
            id = UNLOAD_BOOM_ID,
            name = "卸载爆炸插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.unload_boom_plugin",
            commands = """[{"id":"hi","title":"问好","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun serial_source(): plugin_source = source(
        plugin_json(
            id = SERIAL_ID,
            name = "串行插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.serial_plugin",
            commands = """[{"id":"work","title":"干活","icon":"Build"},{"id":"slow","title":"慢活","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun gated_source(version: String = "1.0.0"): plugin_source = source(
        plugin_json(
            id = GATE_ID,
            name = "门控插件",
            version = version,
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.gated_plugin",
            activation_events = listOf("project.opened"),
            commands = """[{"id":"hi","title":"问好","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun crash_source(): plugin_source = source(
        plugin_json(
            id = CRASH_ID,
            name = "崩溃插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.crash_plugin",
            commands = """[{"id":"boom","title":"爆炸","icon":"Build"},{"id":"wrapped","title":"包裹","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun slow_tool_source(): plugin_source = source(
        plugin_json(
            id = SLOW_ID,
            name = "慢工具插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.slow_tool_plugin",
            commands = "[]",
            views = "[]",
            tools = """[{"id":"slow","name":"慢工具","icon":"Notes","description":"很慢","timeoutMs":50}]""",
        )
    )

    private fun event_source(activation_events: List<String>): plugin_source = source(
        plugin_json(
            id = EVENT_ID,
            name = "事件插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.event_plugin",
            activation_events = activation_events,
            commands = """[{"id":"ping","title":"Ping","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun unimplemented_source(): plugin_source = source(
        plugin_json(
            id = UNIMPLEMENTED_ID,
            name = "缺实现插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.unimplemented_plugin",
            commands = """[{"id":"ghost","title":"幽灵","icon":"Build"}]""",
            views = """[{"id":"ghost-view","title":"幽灵视图","icon":"Dashboard","container":"page"}]""",
            tools = "[]",
        )
    )

    private fun extra_registration_source(): plugin_source = source(
        plugin_json(
            id = EXTRA_ID,
            name = "多登记插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.extra_registration_plugin",
            commands = """[{"id":"hello","title":"问候","icon":"Build"}]""",
            views = "[]",
            tools = "[]",
        )
    )

    private fun invalid_ref_source(): plugin_source = source(
        plugin_json(
            id = INVALID_ID,
            name = "坏引用插件",
            entry = "com.jmwl.gostudio.pluginruntime.fixtures.demo_plugin",
            commands = "[]",
            views = "[]",
            tools = "[]",
        ).let { json ->
            val obj = JSONObject(json)
            obj.put("menus", JSONArray("""[{"location":"editor.more","command":"ghost"}]"""))
            obj.toString()
        }
    )

    private fun plugin_json(
        id: String = DEMO_ID,
        name: String = "示例插件",
        version: String = "1.0.0",
        entry: String? = DEMO_ENTRY,
        api: Int? = 1,
        load_at_startup: Boolean = false,
        activation_events: List<String> = emptyList(),
        commands: String = """[{"id":"hello","title":"问候","icon":"Build"}]""",
        views: String = """[{"id":"panel","title":"面板","icon":"Dashboard","container":"editor.panel"}]""",
        tools: String = """[{"id":"echo","name":"回声","icon":"Notes","description":"原样返回"}]""",
        templates: String = "[]",
        kinds: String = "[]",
    ): String {
        val json = JSONObject()
        json.put("id", id)
        json.put("name", name)
        json.put("version", version)
        if (api != null) json.put("api", api)
        if (entry != null) json.put("entry", entry)
        json.put("loadAtStartup", load_at_startup)
        json.put("activationEvents", JSONArray(activation_events))
        json.put("commands", JSONArray(commands))
        json.put("views", JSONArray(views))
        json.put("tools", JSONArray(tools))
        json.put("projectTemplates", JSONArray(templates))
        json.put("projectKinds", JSONArray(kinds))
        return json.toString()
    }

    private fun source(json: String): plugin_source {
        val parsed = JSONObject(json)
        return plugin_source(
            id = parsed.getString("id"),
            name = parsed.getString("name"),
            version = parsed.getString("version"),
            dir = File("/tmp/plugins", parsed.getString("id")),
            manifest = json,
        )
    }

    private companion object {
        const val DEMO_ID = "com.example.demo"
        const val DEMO_ENTRY = "com.jmwl.gostudio.pluginruntime.fixtures.demo_plugin"
        const val BROKEN_ID = "com.example.broken"
        const val STARTUP_ID = "com.example.startup"
        const val UNLOAD_BOOM_ID = "com.example.unload-boom"
        const val SERIAL_ID = "com.example.serial"
        const val GATE_ID = "com.example.gated"
        const val CRASH_ID = "com.example.crash"
        const val SLOW_ID = "com.example.slow"
        const val EVENT_ID = "com.example.event"
        const val UNIMPLEMENTED_ID = "com.example.unimplemented"
        const val EXTRA_ID = "com.example.extra"
        const val INVALID_ID = "com.example.invalid"
        const val TEMPLATE_ID = "com.example.tpl"
        const val KIND_ID = "com.example.kind"
        const val BLOCKING_UNLOAD_ID = "com.example.blocking-unload"
        const val TIMEOUT_ON_LOAD_ID = "com.example.timeout-on-load"
        const val CANCELLING_ID = "com.example.cancelling"
        const val STARTUP_UNLOAD_ID = "com.example.startup-unload"
        const val AMB_A_ID = "com.example.amb-a"
        const val AMB_B_ID = "com.example.amb-b"
        const val AMBSHARED_PACKAGE = "com.jmwl.gostudio.pluginruntime.fixtures.ambshared"
        const val AWAIT_TIMEOUT_MILLIS = 10_000L

        val ENTRY_CLASSES = mapOf(
            DEMO_ID to DEMO_ENTRY,
            BROKEN_ID to "com.jmwl.gostudio.pluginruntime.fixtures.broken_plugin",
            STARTUP_ID to "com.jmwl.gostudio.pluginruntime.fixtures.startup_plugin",
            UNLOAD_BOOM_ID to "com.jmwl.gostudio.pluginruntime.fixtures.unload_boom_plugin",
            SERIAL_ID to "com.jmwl.gostudio.pluginruntime.fixtures.serial_plugin",
            GATE_ID to "com.jmwl.gostudio.pluginruntime.fixtures.gated_plugin",
            CRASH_ID to "com.jmwl.gostudio.pluginruntime.fixtures.crash_plugin",
            SLOW_ID to "com.jmwl.gostudio.pluginruntime.fixtures.slow_tool_plugin",
            EVENT_ID to "com.jmwl.gostudio.pluginruntime.fixtures.event_plugin",
            UNIMPLEMENTED_ID to "com.jmwl.gostudio.pluginruntime.fixtures.unimplemented_plugin",
            EXTRA_ID to "com.jmwl.gostudio.pluginruntime.fixtures.extra_registration_plugin",
            BLOCKING_UNLOAD_ID to "com.jmwl.gostudio.pluginruntime.fixtures.blocking_unload_plugin",
            TIMEOUT_ON_LOAD_ID to "com.jmwl.gostudio.pluginruntime.fixtures.timeout_on_load_plugin",
            CANCELLING_ID to "com.jmwl.gostudio.pluginruntime.fixtures.cancelling_plugin",
            STARTUP_UNLOAD_ID to "com.jmwl.gostudio.pluginruntime.fixtures.startup_unload_plugin",
            AMB_A_ID to "$AMBSHARED_PACKAGE.a.amb_plugin_a",
            AMB_B_ID to "$AMBSHARED_PACKAGE.b.amb_plugin_b",
        )
    }
}
