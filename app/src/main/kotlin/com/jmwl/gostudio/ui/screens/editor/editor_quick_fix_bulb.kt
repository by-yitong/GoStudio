package com.jmwl.gostudio.ui.screens.editor

import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import com.jmwl.gostudio.R
import com.jmwl.gostudio.lsp.gopls.gopls_code_action
import com.jmwl.gostudio.lsp.gopls.gopls_diagnostic
import io.github.rosemoe.sora.event.EditorReleaseEvent
import io.github.rosemoe.sora.event.Event
import io.github.rosemoe.sora.event.EventReceiver
import io.github.rosemoe.sora.event.SubscriptionReceipt
import io.github.rosemoe.sora.event.ScrollEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.base.EditorPopupWindow
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.subscribeEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class editor_quick_fix_bulb(editor: CodeEditor, on_click: () -> Unit) : EditorPopupWindow(
    editor,
    FEATURE_HIDE_WHEN_FAST_SCROLL or FEATURE_SCROLL_AS_CONTENT
) {
    private val size = (editor.dpUnit * 30).toInt()

    init {
        val scheme = editor.colorScheme
        val tint = scheme.getColor(EditorColorScheme.DIAGNOSTIC_TOOLTIP_ACTION)
            .takeIf { it != 0 } ?: scheme.getColor(EditorColorScheme.PROBLEM_WARNING)
        val chip_color = scheme.getColor(EditorColorScheme.DIAGNOSTIC_TOOLTIP_BACKGROUND)
            .takeIf { it != 0 } ?: scheme.getColor(EditorColorScheme.WHOLE_BACKGROUND)
        val padding = (editor.dpUnit * 6).toInt()
        val view = ImageView(editor.context).apply {
            setImageResource(R.drawable.ic_editor_quick_fix)
            contentDescription = "快速修复"
            setColorFilter(tint)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(chip_color)
                setStroke(editor.dpUnit.toInt().coerceAtLeast(1), tint)
            }
            setPadding(padding, padding, padding, padding)
            setOnClickListener { on_click() }
        }
        setContentView(view)
        setSize(size, size)
    }

    fun show_at(line: Int): Boolean {
        val row_top = editor.getCharOffsetY(line, 0) - editor.rowHeight
        if (row_top < 0 || row_top + editor.rowHeight > editor.height) {
            dismiss()
            return false
        }
        val margin = (editor.dpUnit * 6).toInt()
        val top = (row_top + (editor.rowHeight - size) / 2f).toInt()
            .coerceIn(0, (editor.height - size).coerceAtLeast(0))
        setLocationAbsolutely((editor.width - size - margin).coerceAtLeast(0), top)
        show()
        return true
    }
}

class editor_quick_fix_controller(
    private val scope: CoroutineScope,
    private val line_diagnostics: (line: Int) -> List<gopls_diagnostic>,
    private val request_actions: suspend (CodeEditor, Int) -> List<gopls_code_action>,
    private val on_ready: (gopls_diagnostic, List<gopls_code_action>) -> Unit
) {
    private var target: CodeEditor? = null
    private var bulb: editor_quick_fix_bulb? = null
    private val receivers = mutableListOf<EventReceiver<out Event>>()
    private val subscriptions = mutableListOf<SubscriptionReceipt<out Event>>()
    private var check_job: Job? = null
    private var restore_job: Job? = null
    private var fixable_line = -1
    private var fixable_diagnostic: gopls_diagnostic? = null
    private var fixable_actions: List<gopls_code_action> = emptyList()

    fun attach(editor: CodeEditor) {
        if (target === editor) {
            recheck()
            return
        }
        detach()
        target = editor
        bulb = editor_quick_fix_bulb(editor) { open_actions() }
        listen<ScrollEvent>(editor) { _, _ -> restore_after_scroll() }
        listen<EditorReleaseEvent>(editor) { _, _ -> detach() }
        recheck()
    }

    fun detach() {
        check_job?.cancel()
        restore_job?.cancel()
        subscriptions.forEach { it.unsubscribe() }
        subscriptions.clear()
        receivers.clear()
        bulb = null
        target = null
        fixable_line = -1
    }

    fun recheck() {
        val editor = target ?: return
        val line = editor.cursor.leftLine
        if (line != fixable_line) clear_fix()
        check_job?.cancel()
        check_job = scope.launch {
            delay(300)
            val diagnostics = line_diagnostics(line)
            val actions = if (diagnostics.isEmpty()) {
                emptyList()
            } else {
                try {
                    request_actions(editor, line)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
            if (target !== editor || editor.cursor.leftLine != line) return@launch
            if (actions.isEmpty() || editor.cursor.isSelected) {
                if (fixable_line == line) clear_fix()
                return@launch
            }
            fixable_line = line
            fixable_diagnostic = diagnostics.first()
            fixable_actions = actions
            show_bulb()
        }
    }

    private inline fun <reified T : Event> listen(editor: CodeEditor, receiver: EventReceiver<T>) {
        receivers += receiver
        subscriptions += editor.subscribeEvent<T>(receiver)
    }

    private fun clear_fix() {
        fixable_line = -1
        fixable_diagnostic = null
        fixable_actions = emptyList()
        bulb?.dismiss()
    }

    private fun show_bulb() {
        if (fixable_line >= 0) bulb?.show_at(fixable_line)
    }

    private fun restore_after_scroll() {
        restore_job?.cancel()
        restore_job = scope.launch {
            delay(250)
            if (target?.cursor?.leftLine == fixable_line) show_bulb()
        }
    }

    private fun open_actions() {
        val diagnostic = fixable_diagnostic ?: return
        bulb?.dismiss()
        on_ready(diagnostic, fixable_actions)
    }
}
