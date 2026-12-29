@file:Suppress("PackageDirectoryMismatch")
package app.celaje.model

import platform.Foundation.NSString
import platform.Foundation.stringWithFormat

internal fun String.format(v: Float): String = NSString.stringWithFormat(this, v.toDouble())
