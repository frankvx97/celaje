@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package java.util

import kotlin.io.encoding.Base64 as KBase64
import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleDecimalSeparator

/** Idioma y región, para dar formato a los números. */
class Locale(internal val id: String) {
    val language get() = id.substringBefore('_').substringBefore('-')
    private val separator: String by lazy { NSLocale(id).objectForKey(NSLocaleDecimalSeparator) as? String ?: "." }

    fun point() = separator

    companion object {
        val US = Locale("en_US")
        fun forLanguageTag(tag: String) = Locale(tag.replace('-', '_'))
    }
}

class Date(internal val time: Long)

object Base64 {
    class Encoder { fun encodeToString(b: ByteArray) = KBase64.Default.encode(b) }
    class Decoder { fun decode(s: String) = KBase64.Default.decode(s) }
    fun getEncoder() = Encoder()
    fun getDecoder() = Decoder()
}
