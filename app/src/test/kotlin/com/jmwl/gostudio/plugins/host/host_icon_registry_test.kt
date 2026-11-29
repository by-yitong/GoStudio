package com.jmwl.gostudio.plugins.host

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class host_icon_registry_test {

    private val required_names = listOf(
        "DataObject", "Code", "Build", "Extension", "Translate",
        "Add", "AddBox", "AccountTree", "ArrowBack", "ArrowDropDown", "ArrowForward",
        "BugReport", "Check", "CheckCircle", "ChevronLeft", "ChevronRight", "Clear", "Close",
        "ContentCopy", "ContentCut", "ContentPaste", "Create", "Dashboard", "DateRange", "Delete",
        "Done", "Download", "DragHandle", "Edit", "Email", "ErrorOutline", "ExpandLess", "ExpandMore",
        "FileCopy", "Folder", "FolderOpen", "Fullscreen", "FullscreenExit", "Home", "Info",
        "KeyboardArrowDown", "KeyboardArrowLeft", "KeyboardArrowRight", "KeyboardArrowUp", "List",
        "Lock", "Menu", "MoreVert", "MoreHoriz", "OpenInNew", "Pause", "PlayArrow", "Refresh",
        "RemoveRedEye", "Save", "Search", "Send", "Settings", "Share", "Sort", "Star", "Stop",
        "Storage", "Sync", "Terminal", "TouchApp", "Undo", "Redo", "Upload", "Visibility",
        "VisibilityOff", "Warning", "Tune", "Flag", "History", "Layers", "Link", "Palette",
        "PushPin", "Rocket", "Schedule", "SelectAll", "Smartphone", "TableChart", "TextFields", "ViewList", "Widgets"
    )

    @Test
    fun `图标集包含任务卡清单里的全部名字且每个都能解析出图标`() {
        for (name in required_names) {
            assertThat(host_icon_registry.names).contains(name)
            assertThat(host_icon_registry.icon(name)).isNotNull()
        }
    }

    @Test
    fun `名字大小写不敏感`() {
        assertThat(host_icon_registry.icon("add")).isSameInstanceAs(host_icon_registry.icon("Add"))
        assertThat(host_icon_registry.icon("PLAYARROW")).isSameInstanceAs(host_icon_registry.icon("PlayArrow"))
        assertThat(host_icon_registry.icon("dataobject")).isSameInstanceAs(host_icon_registry.icon("DataObject"))
    }

    @Test
    fun `图标集外的名字返回 null`() {
        assertThat(host_icon_registry.icon("NotAnIcon")).isNull()
        assertThat(host_icon_registry.icon("")).isNull()
    }

    private val scanned_required_names = listOf(
        "Add", "ArrowBack", "ArrowDropDown", "ArrowForward", "ArrowUpward",
        "Article", "AutoAwesome", "Bolt", "CallSplit", "Cancel", "Check", "CheckCircle",
        "Close", "Cloud", "CloudDownload", "Code", "Compress", "ContentCopy", "DarkMode",
        "DataUsage", "Delete", "Edit", "ErrorOutline", "ExpandLess", "ExpandMore", "History",
        "HourglassEmpty", "Hub", "Image", "Info", "InsertDriveFile", "Key",
        "KeyboardArrowRight", "Label", "Menu", "ModelTraining", "PauseCircle", "PlayArrow",
        "PlayCircle", "Psychology", "Public", "RecordVoiceOver", "Refresh", "Schedule",
        "Search", "Security", "Settings", "Share", "SmartToy", "Star", "SwapHoriz", "Terminal",
        "Tune", "UnfoldMore", "Visibility", "VisibilityOff", "Waves"
    )

    @Test
    fun `界面扫描出的图标名字全部能解析成非空图标`() {
        for (name in scanned_required_names) {
            assertThat(host_icon_registry.icon(name)).isNotNull()
            assertThat(host_icon_registry.names).contains(name)
        }
    }

    @Test
    fun `图标集去重后共 116 个名字`() {
        assertThat(host_icon_registry.names).hasSize(116)
    }
}
