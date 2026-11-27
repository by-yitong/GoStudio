package com.jmwl.gostudio.plugins.host

import java.util.UUID
import kotlinx.coroutines.CompletableDeferred

object plugin_view_transfers {

    private val lock = Any()
    private val values = HashMap<String, Any?>()
    private val results = HashMap<String, CompletableDeferred<Any?>>()

    fun put(value: Any?): String {
        val token = UUID.randomUUID().toString()
        synchronized(lock) { values[token] = value }
        return token
    }

    fun take(token: String): Any? = synchronized(lock) { values.remove(token) }

    internal fun peek(token: String): Any? = synchronized(lock) { values[token] }

    fun await_result(token: String): CompletableDeferred<Any?> = synchronized(lock) {
        results.getOrPut(token) { CompletableDeferred() }
    }

    fun complete_result(token: String, result: Any?) {
        val deferred = synchronized(lock) { results[token] } ?: return
        deferred.complete(result)
    }

    internal fun clear(token: String) {
        synchronized(lock) {
            values.remove(token)
            results.remove(token)
        }
    }
}
