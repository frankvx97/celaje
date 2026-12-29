@file:Suppress("PackageDirectoryMismatch")
package app.celaje.base

import kotlin.concurrent.AtomicLong
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi

/**
 * Kotlin no ve la memoria nativa de las imágenes y podría tardar en recoger las que ya nadie usa. Aquí se cuenta lo
 * que se pide y, cada cierta cantidad, se le avisa.
 */
@OptIn(NativeRuntimeApi::class)
internal object Pressure {
    private val since = AtomicLong(0)

    fun took(bytes: Long) {
        val n = since.addAndGet(bytes)
        if (n < 48L shl 20) return
        since.value = 0
        // Con mucha memoria pedida de golpe conviene esperar a que termine de limpiar.
        if (n >= 160L shl 20) GC.collect() else GC.schedule()
    }
}
