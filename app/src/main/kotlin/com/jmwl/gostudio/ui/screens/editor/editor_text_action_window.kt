package com.jmwl.gostudio.ui.screens.editor

import android.view.View
import android.widget.TextView
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow

class editor_text_action_window(
    private val editor: CodeEditor,
    private val current_comment_action: () -> Boolean?,
    private val on_toggle_comment: () -> Unit,
    private val on_ai_action: ((String, String) -> Unit)? = null,
    private val can_show_ai: () -> Boolean = { false },
    private val can_show_details: () -> Boolean = { false },
    private val on_show_details: () -> Unit = {},
    private val can_show_goto: () -> Boolean = { false },
    private val on_goto_definition: () -> Unit = {},
    private val can_show_rename: () -> Boolean = { false },
    private val on_rename: () -> Unit = {},
    private val can_toggle_block_comment: () -> Boolean = { false },
    private val on_toggle_block_comment: () -> Unit = {}
) : EditorTextActionWindow(editor) {

    private var comment_button: TextView? = null
    private var block_comment_button: TextView? = null
    private var ai_button: TextView? = null
    private var details_button: TextView? = null
    private var goto_button: TextView? = null
    private var rename_button: TextView? = null

    init {
        comment_button = addAction("注释") { on_toggle_comment() }
        block_comment_button = addAction("块注释") { on_toggle_block_comment() }
        ai_button = addAction("问 AI") { ask_ai() }
        details_button = addAction("详情") { on_show_details() }
        goto_button = addAction("跳转定义") { on_goto_definition() }
        rename_button = addAction("重命名") { on_rename() }
        moveActionToLast(getSelectAllButton())
    }

    override fun displayWindow() {
        val should_uncomment = current_comment_action()
        comment_button?.apply {
            text = if (should_uncomment == true) "取消注释" else "注释"
            visibility = if (editor.cursor.isSelected && editor.isEditable && should_uncomment != null) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
        block_comment_button?.visibility = if (editor.cursor.isSelected && editor.isEditable && can_toggle_block_comment()) {
            View.VISIBLE
        } else {
            View.GONE
        }
        ai_button?.visibility = if (editor.cursor.isSelected && on_ai_action != null && can_show_ai()) {
            View.VISIBLE
        } else {
            View.GONE
        }
        details_button?.visibility = if (editor.cursor.isSelected && can_show_details()) {
            View.VISIBLE
        } else {
            View.GONE
        }
        goto_button?.visibility = if (editor.cursor.isSelected && can_show_goto()) {
            View.VISIBLE
        } else {
            View.GONE
        }
        rename_button?.visibility = if (editor.cursor.isSelected && editor.isEditable && can_show_rename()) {
            View.VISIBLE
        } else {
            View.GONE
        }
        super.displayWindow()
    }

    private fun ask_ai() {
        val cursor = editor.cursor
        if (!cursor.isSelected) return
        val start = cursor.left().index
        val end = cursor.right().index
        if (end <= start) return
        val selection = editor.text.subSequence(start, end).toString()
        if (selection.isNotEmpty() && on_ai_action != null) {
            on_ai_action("explain", selection)
        }
    }
}
