package com.jmwl.gostudio.pluginapi

/** 编辑器服务:读取当前光标快照与文件诊断,需要清单 `"api": 2`。 */
interface Editor {
    /** 当前打开文件的光标快照;没有正在使用的编辑器时返回 null。 */
    suspend fun snapshot(): EditorSnapshot?
    /** 查询文件诊断;[relativePath] 为 null 表示当前文件,文件不在项目内或没有语言服务时返回空列表。 */
    suspend fun diagnostics(project: ProjectHandle, relativePath: String? = null): List<Diagnostic>
}

/** 编辑器当前光标快照:所在项目、文件、行列(从 1 开始)与选中的文本。 */
data class EditorSnapshot(
    val project: ProjectHandle,
    val file: String,
    val line: Int,
    val column: Int,
    val selection: String
)

enum class DiagnosticSeverity { ERROR, WARNING, INFO }

/** 一条诊断信息:行列从 1 开始(未知为 0),severity 为 ERROR / WARNING / INFO,source 目前固定是 "gopls"。 */
data class Diagnostic(
    val file: String,
    val line: Int,
    val column: Int,
    val severity: DiagnosticSeverity,
    val message: String,
    val source: String?
)
