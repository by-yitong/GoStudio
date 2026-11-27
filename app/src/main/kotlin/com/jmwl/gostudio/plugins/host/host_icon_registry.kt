package com.jmwl.gostudio.plugins.host

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Rocket
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.ui.graphics.vector.ImageVector

object host_icon_registry {

    @Suppress("DEPRECATION")
    fun icon(name: String): ImageVector? = when (name.lowercase()) {
        "dataobject" -> Icons.Default.DataObject
        "code" -> Icons.Default.Code
        "build" -> Icons.Default.Build
        "extension" -> Icons.Default.Extension
        "translate" -> Icons.Default.Translate
        "add" -> Icons.Default.Add
        "addbox" -> Icons.Default.AddBox
        "accounttree" -> Icons.Default.AccountTree
        "arrowback" -> Icons.Default.ArrowBack
        "arrowdropdown" -> Icons.Default.ArrowDropDown
        "arrowforward" -> Icons.Default.ArrowForward
        "bugreport" -> Icons.Default.BugReport
        "check" -> Icons.Default.Check
        "checkcircle" -> Icons.Default.CheckCircle
        "chevronleft" -> Icons.Default.ChevronLeft
        "chevronright" -> Icons.Default.ChevronRight
        "clear" -> Icons.Default.Clear
        "close" -> Icons.Default.Close
        "contentcopy" -> Icons.Default.ContentCopy
        "contentcut" -> Icons.Default.ContentCut
        "contentpaste" -> Icons.Default.ContentPaste
        "create" -> Icons.Default.Create
        "dashboard" -> Icons.Default.Dashboard
        "daterange" -> Icons.Default.DateRange
        "delete" -> Icons.Default.Delete
        "done" -> Icons.Default.Done
        "download" -> Icons.Default.Download
        "draghandle" -> Icons.Default.DragHandle
        "edit" -> Icons.Default.Edit
        "email" -> Icons.Default.Email
        "erroroutline" -> Icons.Default.ErrorOutline
        "expandless" -> Icons.Default.ExpandLess
        "expandmore" -> Icons.Default.ExpandMore
        "filecopy" -> Icons.Default.FileCopy
        "folder" -> Icons.Default.Folder
        "folderopen" -> Icons.Default.FolderOpen
        "fullscreen" -> Icons.Default.Fullscreen
        "fullscreenexit" -> Icons.Default.FullscreenExit
        "home" -> Icons.Default.Home
        "info" -> Icons.Default.Info
        "keyboardarrowdown" -> Icons.Default.KeyboardArrowDown
        "keyboardarrowleft" -> Icons.Default.KeyboardArrowLeft
        "keyboardarrowright" -> Icons.Default.KeyboardArrowRight
        "keyboardarrowup" -> Icons.Default.KeyboardArrowUp
        "list" -> Icons.Default.List
        "lock" -> Icons.Default.Lock
        "menu" -> Icons.Default.Menu
        "morevert" -> Icons.Default.MoreVert
        "morehoriz" -> Icons.Default.MoreHoriz
        "openinnew" -> Icons.Default.OpenInNew
        "pause" -> Icons.Default.Pause
        "playarrow" -> Icons.Default.PlayArrow
        "refresh" -> Icons.Default.Refresh
        "removeredeye" -> Icons.Default.RemoveRedEye
        "save" -> Icons.Default.Save
        "search" -> Icons.Default.Search
        "send" -> Icons.Default.Send
        "settings" -> Icons.Default.Settings
        "share" -> Icons.Default.Share
        "sort" -> Icons.Default.Sort
        "star" -> Icons.Default.Star
        "stop" -> Icons.Default.Stop
        "storage" -> Icons.Default.Storage
        "sync" -> Icons.Default.Sync
        "terminal" -> Icons.Default.Terminal
        "touchapp" -> Icons.Default.TouchApp
        "undo" -> Icons.Default.Undo
        "redo" -> Icons.Default.Redo
        "upload" -> Icons.Default.Upload
        "visibility" -> Icons.Default.Visibility
        "visibilityoff" -> Icons.Default.VisibilityOff
        "warning" -> Icons.Default.Warning
        "tune" -> Icons.Default.Tune
        "flag" -> Icons.Default.Flag
        "history" -> Icons.Default.History
        "layers" -> Icons.Default.Layers
        "link" -> Icons.Default.Link
        "palette" -> Icons.Default.Palette
        "pushpin" -> Icons.Default.PushPin
        "rocket" -> Icons.Default.Rocket
        "schedule" -> Icons.Default.Schedule
        "selectall" -> Icons.Default.SelectAll
        "smartphone" -> Icons.Default.Smartphone
        "tablechart" -> Icons.Default.TableChart
        "textfields" -> Icons.Default.TextFields
        "viewlist" -> Icons.Default.ViewList
        "widgets" -> Icons.Default.Widgets
        else -> null
    }

    val names: Set<String> = setOf(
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
}
