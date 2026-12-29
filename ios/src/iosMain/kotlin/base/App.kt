@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package android.app

import android.content.Context
import android.content.res.Configuration

open class Application : Context() {
    open fun onCreate() {}
    open fun onConfigurationChanged(c: Configuration) {}
}
