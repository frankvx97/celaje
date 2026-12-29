@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package android.net

import java.io.File

/** Dirección de una foto: `ph://…` en la galería o `file://~/…` dentro de la app. */
class Uri private constructor(private val text: String) {
    val scheme: String? get() = text.substringBefore(':', "").ifEmpty { null }
    val path: String? get() = text.substringAfter("://").substringBefore('#')
    override fun toString() = text
    override fun equals(other: Any?) = other is Uri && text == other.text
    override fun hashCode() = text.hashCode()
    fun buildUpon() = Builder()

    inner class Builder {
        private var end = ""
        fun fragment(s: String): Builder { end = "#$s"; return this }
        fun build() = Uri(text.substringBefore('#') + end)
    }

    companion object {
        fun parse(s: String) = Uri(s)
        fun fromFile(f: File) = Uri("file://" + f.path)
    }
}
