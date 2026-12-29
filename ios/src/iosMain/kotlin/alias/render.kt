@file:Suppress("PackageDirectoryMismatch", "unused")
package app.celaje.render

import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

// En Android esto no se importa: viene de java.lang y de kotlin.jvm.
internal typealias System = app.celaje.base.System
internal typealias Math = app.celaje.base.Math
internal typealias Runtime = app.celaje.base.Runtime

internal fun String.format(vararg args: Any?) = app.celaje.base.format(this, app.celaje.Texts.locale, args)
internal fun String.format(locale: Locale, vararg args: Any?) = app.celaje.base.format(this, locale, args)
internal fun ByteArray.inputStream() = java.io.ByteArrayInputStream(this)
internal val Dispatchers.IO: CoroutineDispatcher get() = background
private val background = Dispatchers.IO
