@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package java.util.stream

import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.convert
import platform.darwin.dispatch_apply
import platform.darwin.dispatch_get_global_queue
import platform.posix.QOS_CLASS_USER_INITIATED

/** Repartir un trabajo entre los núcleos. */
class IntStream private constructor(private val r: IntRange) {
    fun parallel() = this
    /** iOS guarda [work], con todo lo que usa, hasta que se vacía la reserva: con la suya se suelta al terminar. */
    fun forEach(work: (Int) -> Unit) = autoreleasepool {
        dispatch_apply(r.count().convert(), dispatch_get_global_queue(QOS_CLASS_USER_INITIATED.convert(), 0u)) { work(r.first + it.toInt()) }
    }

    companion object { fun range(a: Int, b: Int) = IntStream(a until b) }
}
