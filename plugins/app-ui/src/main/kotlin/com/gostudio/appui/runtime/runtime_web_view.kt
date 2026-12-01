package com.gostudio.appui.runtime

import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

internal fun setup_web_view(view: WebView) {
    view.settings.javaScriptEnabled = true
    view.settings.domStorageEnabled = true
    view.webViewClient = runtime_web_view_client()
}

internal fun browser_fallback_url(intent_url: String): String? {
    val key = "S.browser_fallback_url="
    val start = intent_url.indexOf(key)
    if (start < 0) return null
    val value = percent_decode(intent_url.substring(start + key.length).substringBefore(';'))
    return value.takeIf { it.startsWith("https://") || it.startsWith("http://") }
}

internal fun stays_in_web_view(scheme: String?): Boolean =
    scheme == null || scheme.lowercase() in web_view_schemes

private val web_view_schemes = setOf("http", "https", "about", "data", "blob", "javascript")

private class runtime_web_view_client : WebViewClient() {

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val scheme = request.url.scheme
        if (!request.isForMainFrame || stays_in_web_view(scheme)) return false
        if (scheme.equals("intent", ignoreCase = true)) {
            browser_fallback_url(request.url.toString())?.let(view::loadUrl)
        }
        return true
    }
}

private fun percent_decode(value: String): String {
    if ('%' !in value) return value
    val bytes = ArrayList<Byte>(value.length)
    var index = 0
    while (index < value.length) {
        val char = value[index]
        if (char == '%' && index + 2 < value.length) {
            val high = Character.digit(value[index + 1], 16)
            val low = Character.digit(value[index + 2], 16)
            if (high >= 0 && low >= 0) {
                bytes += ((high shl 4) or low).toByte()
                index += 3
                continue
            }
        }
        bytes += char.toString().toByteArray(Charsets.UTF_8).toList()
        index++
    }
    return String(bytes.toByteArray(), Charsets.UTF_8)
}
