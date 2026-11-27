package com.jmwl.gostudio.ui.dialogs.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmwl.gostudio.plugins.host.plugin_card_models
import com.jmwl.gostudio.ui.theme.app_theme_provider

/**
 * 插件页顶栏溢出菜单(底部弹层):ZIP 导入、文件夹导入(开发模式)、查看插件日志、重新加载全部插件。
 * 「查看插件日志」先在本弹层里选插件,再回调 on_view_log。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun plugin_more_menu(
    on_dismiss: () -> Unit,
    on_import_zip: () -> Unit,
    on_import_folder: () -> Unit,
    on_view_log: (String) -> Unit,
    on_reload_all: () -> Unit
) {
    val colors = app_theme_provider.colors
    val sheet_state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var picking_plugin by remember { mutableStateOf(false) }
    val plugins by androidx.compose.runtime.produceState(emptyList()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { plugin_card_models.all() }
    }

    ModalBottomSheet(
        onDismissRequest = on_dismiss,
        sheetState = sheet_state,
        containerColor = colors.dialog_bg,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = if (picking_plugin) "查看哪个插件的日志" else "更多操作",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.dialog_text,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
            )
            if (picking_plugin) {
                if (plugins.isEmpty()) {
                    Text(
                        "暂无插件",
                        fontSize = 13.sp,
                        color = colors.dialog_hint,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp)
                    )
                }
                plugins.forEach { plugin ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                on_dismiss()
                                on_view_log(plugin.id)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.dialog_input_bg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Extension,
                                contentDescription = null,
                                tint = colors.dialog_hint,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(plugin.name, fontSize = 14.sp, color = colors.dialog_text)
                            Text(
                                "v${plugin.version}",
                                fontSize = 11.sp,
                                color = colors.dialog_hint
                            )
                        }
                    }
                }
            } else {
                plugin_more_menu_item(
                    icon = Icons.Default.InstallMobile,
                    title = "从 ZIP 导入",
                    subtitle = "安装本地插件压缩包,导入后默认停用"
                ) {
                    on_dismiss()
                    on_import_zip()
                }
                plugin_more_menu_item(
                    icon = Icons.Default.FolderOpen,
                    title = "从文件夹导入(开发模式)",
                    subtitle = "直接安装已解包的插件目录"
                ) {
                    on_dismiss()
                    on_import_folder()
                }
                plugin_more_menu_item(
                    icon = Icons.Default.History,
                    title = "查看插件日志",
                    subtitle = "先选择插件,再看它的运行日志"
                ) {
                    picking_plugin = true
                }
                plugin_more_menu_item(
                    icon = Icons.Default.Sync,
                    title = "重新加载全部插件",
                    subtitle = "重扫插件目录并重新加载已启用的插件"
                ) {
                    on_dismiss()
                    on_reload_all()
                }
            }
        }
    }
}

@Composable
private fun plugin_more_menu_item(
    icon: ImageVector,
    title: String,
    subtitle: String,
    on_click: () -> Unit
) {
    val colors = app_theme_provider.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = on_click)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.dialog_input_bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = colors.dialog_text,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = colors.dialog_text)
            Text(subtitle, fontSize = 11.sp, color = colors.dialog_hint)
        }
    }
}
