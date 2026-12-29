@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package android.util

import platform.Foundation.NSLog

object Log {
    private fun out(level: String, tag: String, text: String, e: Throwable?) =
        // El texto va como formato: Kotlin entrega los demás argumentos de NSLog como cadenas de C, y «%@» cerraría la app.
        NSLog((listOf(level, tag, text).joinToString(" ") + (e?.let { "\n" + it.stackTraceToString() } ?: "")).replace("%", "%%"))
    fun i(tag: String, text: String) = out("I", tag, text, null)
    fun w(tag: String, text: String, e: Throwable? = null) = out("W", tag, text, e)
    fun e(tag: String, text: String, e: Throwable? = null) = out("E", tag, text, e)
}

object Base64 {
    const val DEFAULT = 0
    const val NO_WRAP = 2
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun decode(s: String, flags: Int) = kotlin.io.encoding.Base64.Mime.decode(s)
    fun encodeToString(b: ByteArray, flags: Int) = kotlin.io.encoding.Base64.Default.encode(b)
}

/** Guarda lo usado hace poco, hasta sumar [max]. */
open class LruCache<K : Any, V : Any>(private val max: Int) {
    private val lock = platform.Foundation.NSRecursiveLock()
    private val map = LinkedHashMap<K, V>()
    private var total = 0
    protected open fun sizeOf(key: K, value: V) = 1
    private inline fun <T> hold(f: () -> T): T { lock.lock(); try { return f() } finally { lock.unlock() } }

    operator fun get(key: K): V? = hold { map.remove(key)?.also { map[key] = it } }
    fun put(key: K, value: V): V? = hold {
        val old = map.remove(key)?.also { total -= sizeOf(key, it) }
        map[key] = value
        total += sizeOf(key, value)
        while (total > max && map.isNotEmpty()) map.entries.first().let { (k, v) -> map.remove(k); total -= sizeOf(k, v) }
        old
    }

    fun evictAll() = hold { map.clear(); total = 0 }
}
