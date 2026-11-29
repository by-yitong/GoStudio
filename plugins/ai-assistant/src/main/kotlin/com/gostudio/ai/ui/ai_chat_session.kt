package com.gostudio.ai.ui

import com.jmwl.gostudio.pluginapi.Diagnostic
import com.jmwl.gostudio.pluginapi.DiagnosticSeverity

object ai_chat_session_state {
    private val handled_prefill_tokens: MutableSet<String> =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /** 记录一个 prefill token；首次出现返回 true（应处理），重复返回 false（防同一指令触发多次发送） */
    fun mark_prefill_handled(token: String): Boolean = handled_prefill_tokens.add(token)
}

data class ai_chat_prefill(
    val token: String,
    val text: String
)

/** 用选中代码构造「解释代码」指令文本；未选中返回 null（调用方提示） */
fun ai_explain_prompt(selection: String): String? {
    if (selection.isBlank()) return null
    return "请解释这段代码：\n```\n${selection.take(2000)}\n```"
}

/** 诊断级别 → 中文标签（错误/警告/信息） */
fun ai_diagnostic_label(severity: DiagnosticSeverity): String = when (severity) {
    DiagnosticSeverity.ERROR -> "错误"
    DiagnosticSeverity.WARNING -> "警告"
    else -> "信息"
}

/** 用文件名和诊断列表构造「修复诊断」指令文本；无诊断返回 null（调用方提示） */
fun ai_fix_diagnostics_prompt(file_name: String, diagnostics: List<Diagnostic>): String? {
    if (diagnostics.isEmpty()) return null
    val list = diagnostics.joinToString("\n") { d ->
        "- ${ai_diagnostic_label(d.severity)} 行${d.line}: ${d.message.lineSequence().firstOrNull() ?: ""}"
    }
    return "请修复 $file_name 中的所有诊断问题（可直接读写项目文件），逐条修复后说明改动：\n$list"
}
