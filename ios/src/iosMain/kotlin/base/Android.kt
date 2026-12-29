@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package android.content

import android.content.res.AssetManager
import android.content.res.Configuration
import java.io.File
import platform.Foundation.NSUserDefaults

open class Context {
    open val applicationContext: Context get() = this
    val assets = AssetManager()
    val filesDir = File("~/Library/Application Support/contraluz").apply { mkdirs() }
    val noBackupFilesDir get() = cacheDir
    val cacheDir = File("~/Library/Caches/contraluz").apply { mkdirs() }
    fun getSharedPreferences(name: String, mode: Int) = SharedPreferences("app.celaje.$name")

    companion object {
        const val MODE_PRIVATE = 0
    }
}

/** Preferencias guardadas en el sistema, una colección por nombre. */
class SharedPreferences internal constructor(name: String) {
    private val d = NSUserDefaults(suiteName = name)
    val all: Map<String, Any?> get() = d.dictionaryRepresentation().entries.associate { (k, v) -> k.toString() to v }
    fun getString(k: String, or: String?) = d.stringForKey(k) ?: or
    fun getInt(k: String, or: Int) = if (d.objectForKey(k) == null) or else d.integerForKey(k).toInt()
    fun getLong(k: String, or: Long) = if (d.objectForKey(k) == null) or else d.integerForKey(k)
    fun getBoolean(k: String, or: Boolean) = if (d.objectForKey(k) == null) or else d.boolForKey(k)
    fun edit() = Editor()

    inner class Editor {
        private val changes = ArrayList<() -> Unit>()
        private fun later(f: () -> Unit): Editor { changes += f; return this }
        fun putString(k: String, v: String?) = if (v == null) remove(k) else later { d.setObject(v, k) }
        fun putInt(k: String, v: Int) = later { d.setInteger(v.toLong(), k) }
        fun putLong(k: String, v: Long) = later { d.setInteger(v, k) }
        fun putBoolean(k: String, v: Boolean) = later { d.setBool(v, k) }
        fun remove(k: String) = later { d.removeObjectForKey(k) }
        fun apply() { changes.forEach { it() } }
        fun commit(): Boolean {
            apply()
            // Si la app se cierra de golpe, lo que se acaba de anotar tiene que haber llegado al disco.
            return d.synchronize()
        }
    }
}
