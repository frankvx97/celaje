@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package android.content.res

import java.io.File
import java.io.InputStream
import platform.Foundation.NSBundle

class Configuration

/** Los archivos que viajan dentro de la app: shaders, modelos y listas. */
class AssetManager {
    fun open(name: String): InputStream = File(path(name)).inputStream()

    companion object {
        fun path(name: String) = NSBundle.mainBundle.resourcePath + "/assets/" + name
    }
}
