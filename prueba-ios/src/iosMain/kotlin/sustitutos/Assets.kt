@file:Suppress("PackageDirectoryMismatch", "unused")
package android.content.res

import kotlinx.cinterop.*
import platform.Foundation.*

class AssetManager {
    class Entry(val text: String) {
        fun bufferedReader() = this
        fun <T> use(f: (Entry) -> T) = f(this)
        fun readText() = text
    }
    fun open(n: String): Entry = Entry(
        NSString.stringWithContentsOfFile(NSBundle.mainBundle.resourcePath + "/" + n, NSUTF8StringEncoding, null)
            ?: error("Falta $n"),
    )
}
