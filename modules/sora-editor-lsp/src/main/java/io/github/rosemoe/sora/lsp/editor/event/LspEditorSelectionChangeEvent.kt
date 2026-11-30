package io.github.rosemoe.sora.lsp.editor.event

import io.github.rosemoe.sora.event.EventReceiver
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.event.Unsubscribe
import io.github.rosemoe.sora.lsp.editor.LspEditor
import io.github.rosemoe.sora.lsp.events.EventType
import io.github.rosemoe.sora.lsp.events.highlight.DocumentHighlightEvent
import io.github.rosemoe.sora.lsp.events.highlight.documentHighlight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class LspEditorSelectionChangeEvent(private val editor: LspEditor) :
    EventReceiver<SelectionChangeEvent> {
    override fun onReceive(event: SelectionChangeEvent, unsubscribe: Unsubscribe) {
        if (!editor.isConnected) {
            return
        }

        editor.showHover(null)

        val typed = event.cause == SelectionChangeEvent.CAUSE_TEXT_MODIFICATION
        val explicitMove = when (event.cause) {
            SelectionChangeEvent.CAUSE_TAP,
            SelectionChangeEvent.CAUSE_MOUSE_INPUT,
            SelectionChangeEvent.CAUSE_KEYBOARD_OR_CODE -> true
            else -> false
        }

        editor.coroutineScope.launch(Dispatchers.IO) {
            if (!typed) {
                if (explicitMove && !event.isSelected) {
                    editor.syncSignatureHelp()
                } else {
                    editor.showSignatureHelp(null)
                }
            }

            editor.eventManager.emitAsync(EventType.documentHighlight) {
                put(
                    DocumentHighlightEvent.DocumentHighlightRequest(
                        event.left.fromThis()
                    )
                )
            }
        }
    }
}
