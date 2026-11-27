package com.gostudio.demo.everything

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.jmwl.gostudio.pluginapi.PluginContext
import com.jmwl.gostudio.pluginapi.UiScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HelloSheetView(context: PluginContext, scope: UiScope) {
    var status by remember { mutableStateOf("还没点过按钮") }
    var taps by remember { mutableIntStateOf(0) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("示例:底部弹层(sheet)", style = MaterialTheme.typography.titleMedium)
        Text(
            "这个视图在清单里声明为 container = sheet。弹层高度由宿主限制,内容超出时由插件自己滚动——这段文字外面套了 verticalScroll。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(onClick = { taps += 1; status = "按钮被点了 $taps 次" }) {
            Text("点我")
        }
        Text(status)
        repeat(20) { index ->
            Text("占位内容第 ${index + 1} 行,用来撑出滚动", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = { scope.close("来自弹层的返回值") }) {
            Text("关闭并返回一个值")
        }
    }
}

@Composable
fun MainPageView(context: PluginContext, scope: UiScope) {
    var storage_note by remember { mutableStateOf(context.storage.get("demo.counter") ?: "0") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("示例主页(page)", style = MaterialTheme.typography.titleMedium)
        Text(
            "这个视图在清单里声明为 container = page,也可以用 ui.openPage 打开。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        DemoCard("键值存储") {
            Text("demo.counter 当前值:$storage_note")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val next = ((context.storage.get("demo.counter")?.toIntOrNull() ?: 0) + 1).toString()
                    context.storage.set("demo.counter", next)
                    storage_note = next
                }) {
                    Text("加 1")
                }
                OutlinedButton(onClick = {
                    context.storage.remove("demo.counter")
                    storage_note = "0"
                }) {
                    Text("清零")
                }
            }
        }
        DemoCard("打开其他视图") {
            Text("设置项与事件记录都是本插件登记的视图。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { context.scope.launch { context.ui.openPage("events") } }) {
                    Text("事件记录")
                }
                OutlinedButton(onClick = { context.scope.launch { context.ui.openPage("settings-view") } }) {
                    Text("设置页")
                }
            }
        }
        DemoCard("悬浮窗") {
            Text("把「示例:弹层」视图显示成系统悬浮窗(浮在 App 上方、可拖动、不获取键盘焦点)。")
            Button(onClick = {
                context.ui.showFloating("hello-sheet")
                context.ui.toast("悬浮窗已显示,用它自带的关闭按钮收起")
            }) {
                Text("显示悬浮窗")
            }
        }
        OutlinedButton(onClick = { scope.close("主页返回值") }) {
            Text("关闭主页并返回一个值")
        }
    }
}

@Composable
fun FullscreenPageView(context: PluginContext, scope: UiScope) {
    val activity = scope.activity
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        Text("示例:全屏(screen)", style = MaterialTheme.typography.titleMedium)
        Text(
            "这个视图在清单里声明为 container = screen,独占一个窗口。UiScope.activity = ${activity != null},input = ${scope.input}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(onClick = { context.ui.toast("全屏页里的按钮") }) {
            Text("弹一个 toast")
        }
        OutlinedButton(onClick = { scope.close() }) {
            Text("关闭全屏页")
        }
    }
}

@Composable
fun DemoPanelView(context: PluginContext, scope: UiScope) {
    var count by remember { mutableIntStateOf(0) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("示例面板(editor.panel)", style = MaterialTheme.typography.titleMedium)
        Text(
            "这个视图在清单里声明为 container = editor.panel,出现在编辑器左侧抽屉。当前项目:${scope.project?.name ?: "(无)"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("点了 $count 次")
        Button(onClick = { count += 1 }) {
            Text("加一次")
        }
        DemoCard("验收钩子:未捕获异常") {
            Text(
                "点下面的按钮会在插件界面里抛出未捕获异常:App 应出现崩溃页「可能由插件引起」,重启后本插件已被自动停用。",
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                onClick = { throw IllegalStateException("演示:面板里故意抛出的未捕获异常") }
            ) {
                Text("在面板里抛出未捕获异常")
            }
        }
    }
}

@Composable
fun DemoOutputView(context: PluginContext, scope: UiScope) {
    var written by remember { mutableIntStateOf(0) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("示例输出(editor.output)", style = MaterialTheme.typography.titleMedium)
        Text(
            "这个视图在清单里声明为 container = editor.output,出现在编辑器输出区。插件的输出通道内容也显示在这片输出区里。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("本页已写 $written 行")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                written += 1
                context.output.channel("demo").log("输出页签写入的第 $written 行")
            }) {
                Text("写一行到通道 demo")
            }
            OutlinedButton(onClick = {
                written += 1
                context.output.channel("demo").error("输出页签写入的第 $written 行(错误样式)")
            }) {
                Text("写一行错误")
            }
        }
    }
}

@Composable
fun EventsView(context: PluginContext, scope: UiScope) {
    var events by remember { mutableStateOf(emptyList<String>()) }
    var count by remember { mutableStateOf("0") }
    LaunchedEffect(Unit) {
        while (true) {
            events = (context.storage.get("event_log") ?: "")
                .split("\n")
                .filter { it.isNotBlank() }
                .reversed()
            count = context.storage.get("event_count") ?: "0"
            delay(500)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("事件记录", style = MaterialTheme.typography.titleMedium)
        Text(
            "插件订阅了 app.started、project.opened、project.closed、file.saved、files.changed、editor.file.opened、editor.file.closed 七个事件;收到后写入键值存储并追加到下面。存储计数:$count",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                context.storage.remove("event_log")
                context.storage.remove("event_count")
            }) {
                Text("清空记录")
            }
        }
        if (events.isEmpty()) {
            Text("还没有收到事件。打开 / 关闭一个文件、保存一次,再回来看。")
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(events) { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun SettingsPageView(context: PluginContext, scope: UiScope) {
    val fail_next by context.settings.changes("failNextLoad")
        .collectAsState(initial = context.settings.get("failNextLoad"))
    val greeting by context.settings.changes("editorGreeting")
        .collectAsState(initial = context.settings.get("editorGreeting"))
    var storage_keys by remember { mutableStateOf(context.storage.keys().size) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("示例设置页", style = MaterialTheme.typography.titleMedium)
        Text(
            "本页由清单 settingsPages 声明,从插件详情页「示例设置」进入;展示三种作用域设置项的当前值。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        DemoCard("plugin 作用域") {
            Text("下次加载时故意失败 = $fail_next")
            Text(
                "在插件详情页的设置区改动;打开后停用再启用,onLoad 会抛异常(标志只读一次,读后自动关闭)。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DemoCard("editor 作用域") {
            Text("编辑器问候语 = $greeting")
            Text("在「编辑器设置」页的插件分组里改动。", style = MaterialTheme.typography.bodySmall)
        }
        DemoCard("project 作用域") {
            val project = scope.project
            if (project == null) {
                Text("当前没有打开的项目;打开项目后这里读取「项目令牌」。")
            } else {
                Text("项目令牌 = ${context.settings.forProject(project).get("projectToken")}")
                Text(
                    "按项目保存在项目目录内,代码里经 settings.forProject(project) 读写。",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        DemoCard("键值存储") {
            Text("存储里现有 $storage_keys 个键")
            Button(onClick = {
                context.storage.set("demo.visited", "1")
                storage_keys = context.storage.keys().size
            }) {
                Text("写入 demo.visited")
            }
        }
    }
}

@Composable
private fun DemoCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }
}
