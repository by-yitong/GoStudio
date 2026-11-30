package com.jmwl.gostudio.plugins.host

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropDownCircle
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Crop169
import androidx.compose.material.icons.filled.CropDin
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Input
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.ModelTraining
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Rocket
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShortText
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarHalf
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.ui.graphics.vector.ImageVector

object host_icon_registry {

    @Suppress("DEPRECATION")
    fun icon(name: String): ImageVector? = when (name.lowercase()) {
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
        "arrowupward" -> Icons.Default.ArrowUpward
        "article" -> Icons.Default.Article
        "autoawesome" -> Icons.Default.AutoAwesome
        "bolt" -> Icons.Default.Bolt
        "bugreport" -> Icons.Default.BugReport
        "callsplit" -> Icons.Default.CallSplit
        "cancel" -> Icons.Default.Cancel
        "check" -> Icons.Default.Check
        "checkcircle" -> Icons.Default.CheckCircle
        "chevronleft" -> Icons.Default.ChevronLeft
        "chevronright" -> Icons.Default.ChevronRight
        "clear" -> Icons.Default.Clear
        "close" -> Icons.Default.Close
        "cloud" -> Icons.Default.Cloud
        "clouddownload" -> Icons.Default.CloudDownload
        "contentcopy" -> Icons.Default.ContentCopy
        "contentcut" -> Icons.Default.ContentCut
        "contentpaste" -> Icons.Default.ContentPaste
        "compress" -> Icons.Default.Compress
        "create" -> Icons.Default.Create
        "darkmode" -> Icons.Default.DarkMode
        "dashboard" -> Icons.Default.Dashboard
        "dataobject" -> Icons.Default.DataObject
        "daterange" -> Icons.Default.DateRange
        "datausage" -> Icons.Default.DataUsage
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
        "hourglassempty" -> Icons.Default.HourglassEmpty
        "history" -> Icons.Default.History
        "hub" -> Icons.Default.Hub
        "image" -> Icons.Default.Image
        "info" -> Icons.Default.Info
        "insertdrivefile" -> Icons.Default.InsertDriveFile
        "keyboardarrowdown" -> Icons.Default.KeyboardArrowDown
        "keyboardarrowleft" -> Icons.Default.KeyboardArrowLeft
        "keyboardarrowright" -> Icons.Default.KeyboardArrowRight
        "keyboardarrowup" -> Icons.Default.KeyboardArrowUp
        "key" -> Icons.Default.Key
        "label" -> Icons.Default.Label
        "list" -> Icons.Default.List
        "lock" -> Icons.Default.Lock
        "menu" -> Icons.Default.Menu
        "modeltraining" -> Icons.Default.ModelTraining
        "morevert" -> Icons.Default.MoreVert
        "morehoriz" -> Icons.Default.MoreHoriz
        "openinnew" -> Icons.Default.OpenInNew
        "pause" -> Icons.Default.Pause
        "pausecircle" -> Icons.Default.PauseCircle
        "playarrow" -> Icons.Default.PlayArrow
        "playcircle" -> Icons.Default.PlayCircle
        "psychology" -> Icons.Default.Psychology
        "public" -> Icons.Default.Public
        "refresh" -> Icons.Default.Refresh
        "recordvoiceover" -> Icons.Default.RecordVoiceOver
        "removeredeye" -> Icons.Default.RemoveRedEye
        "save" -> Icons.Default.Save
        "search" -> Icons.Default.Search
        "security" -> Icons.Default.Security
        "send" -> Icons.Default.Send
        "settings" -> Icons.Default.Settings
        "share" -> Icons.Default.Share
        "smarttoy" -> Icons.Default.SmartToy
        "sort" -> Icons.Default.Sort
        "star" -> Icons.Default.Star
        "stop" -> Icons.Default.Stop
        "storage" -> Icons.Default.Storage
        "swaphoriz" -> Icons.Default.SwapHoriz
        "sync" -> Icons.Default.Sync
        "terminal" -> Icons.Default.Terminal
        "touchapp" -> Icons.Default.TouchApp
        "undo" -> Icons.Default.Undo
        "unfoldmore" -> Icons.Default.UnfoldMore
        "redo" -> Icons.Default.Redo
        "upload" -> Icons.Default.Upload
        "visibility" -> Icons.Default.Visibility
        "visibilityoff" -> Icons.Default.VisibilityOff
        "waves" -> Icons.Default.Waves
        "warning" -> Icons.Default.Warning
        "tune" -> Icons.Default.Tune
        "flag" -> Icons.Default.Flag
        "layers" -> Icons.Default.Layers
        "link" -> Icons.Default.Link
        "palette" -> Icons.Default.Palette
        "pushpin" -> Icons.Default.PushPin
        "rocket" -> Icons.Default.Rocket
        "schedule" -> Icons.Default.Schedule
        "school" -> Icons.Default.School
        "selectall" -> Icons.Default.SelectAll
        "smartphone" -> Icons.Default.Smartphone
        "tablechart" -> Icons.Default.TableChart
        "textfields" -> Icons.Default.TextFields
        "viewlist" -> Icons.Default.ViewList
        "widgets" -> Icons.Default.Widgets
        "accesstime" -> Icons.Default.AccessTime
        "addcircle" -> Icons.Default.AddCircle
        "adjust" -> Icons.Default.Adjust
        "apps" -> Icons.Default.Apps
        "arrowdownward" -> Icons.Default.ArrowDownward
        "arrowdropdowncircle" -> Icons.Default.ArrowDropDownCircle
        "aspectratio" -> Icons.Default.AspectRatio
        "bookmarks" -> Icons.Default.Bookmarks
        "calendartoday" -> Icons.Default.CalendarToday
        "checkbox" -> Icons.Default.CheckBox
        "creditcard" -> Icons.Default.CreditCard
        "crop" -> Icons.Default.Crop
        "crop169" -> Icons.Default.Crop169
        "cropdin" -> Icons.Default.CropDin
        "cropsquare" -> Icons.Default.CropSquare
        "donutlarge" -> Icons.Default.DonutLarge
        "event" -> Icons.Default.Event
        "exposure" -> Icons.Default.Exposure
        "fliptofront" -> Icons.Default.FlipToFront
        "gridview" -> Icons.Default.GridView
        "horizontalrule" -> Icons.Default.HorizontalRule
        "imagesearch" -> Icons.Default.ImageSearch
        "input" -> Icons.Default.Input
        "linearscale" -> Icons.Default.LinearScale
        "movie" -> Icons.Default.Movie
        "notes" -> Icons.Default.Notes
        "radiobuttonchecked" -> Icons.Default.RadioButtonChecked
        "remove" -> Icons.Default.Remove
        "shorttext" -> Icons.Default.ShortText
        "spacebar" -> Icons.Default.SpaceBar
        "starhalf" -> Icons.Default.StarHalf
        "swapvert" -> Icons.Default.SwapVert
        "tablerows" -> Icons.Default.TableRows
        "timer" -> Icons.Default.Timer
        "toggleon" -> Icons.Default.ToggleOn
        "verticalsplit" -> Icons.Default.VerticalSplit
        "viewagenda" -> Icons.Default.ViewAgenda
        "viewstream" -> Icons.Default.ViewStream
        "verticalaligntop" -> Icons.Default.VerticalAlignTop
        "verticalalignbottom" -> Icons.Default.VerticalAlignBottom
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
        "PushPin", "Rocket", "Schedule", "School", "SelectAll", "Smartphone", "TableChart", "TextFields", "ViewList", "Widgets",
        "ArrowUpward", "Article", "AutoAwesome", "Bolt", "CallSplit", "Cancel", "Cloud",
        "CloudDownload", "Compress", "DarkMode", "DataUsage", "HourglassEmpty", "Hub", "Image",
        "InsertDriveFile", "Key", "Label", "ModelTraining", "PauseCircle", "PlayCircle",
        "Psychology", "Public", "RecordVoiceOver", "Security", "SmartToy", "SwapHoriz",
        "UnfoldMore", "Waves",
        "AccessTime", "AddCircle", "Adjust", "Apps", "ArrowDownward", "ArrowDropDownCircle",
        "AspectRatio", "Bookmarks", "CalendarToday", "CheckBox", "CreditCard", "Crop",
        "Crop169", "CropDin", "CropSquare", "DonutLarge", "Event", "Exposure", "FlipToFront",
        "GridView", "HorizontalRule", "ImageSearch", "Input", "LinearScale", "Movie",
        "Notes", "RadioButtonChecked", "Remove", "ShortText", "SpaceBar", "StarHalf",
        "SwapVert", "TableRows", "Timer", "ToggleOn", "VerticalSplit", "ViewAgenda",
        "ViewStream", "VerticalAlignBottom", "VerticalAlignTop"
    )
}
