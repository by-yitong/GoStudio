package com.jmwl.gostudio.plugins.host

import android.content.ClipData
import com.jmwl.gostudio.pluginapi.Clipboard
import android.content.ClipboardManager
import android.content.Context

class plugin_clipboard_service(private val context: Context) : Clipboard {

    private fun manager(): ClipboardManager? =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    override fun read(): String? {
        val manager = manager() ?: return null
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(context)?.toString()
    }

    override fun write(text: String) {
        manager()?.setPrimaryClip(ClipData.newPlainText("gostudio-plugin", text))
    }
}
